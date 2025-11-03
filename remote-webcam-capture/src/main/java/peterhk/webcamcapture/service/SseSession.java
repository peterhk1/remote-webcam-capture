package peterhk.webcamcapture.service;

import java.io.IOException;
import java.io.InputStream;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;

import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import lombok.Data;
import peterhk.webcamcapture.dto.TriggerEvent;
import peterhk.webcamcapture.service.TransferException.Code;

@Data
public class SseSession {
	private static final Logger logger = System.getLogger(SseSession.class.getCanonicalName());

	public static final String CAPTURE_EVENT = "capture";

	private final String deviceId;
	private final SseEmitter emitter;
	private ScheduledFuture<?> pingTask;

	private boolean valid = true;

	private final Semaphore txLock = new Semaphore(1);	
	private final SynchronousQueue<TransferState> commChannel = new SynchronousQueue<>();
	
	private TransferState transfer;

	@Data
	public class TransferState {
		private final String token;
		private int contentLength = -1;
		private InputStream stream;
		private boolean completed;
		private boolean closed;

		public void close() {
			synchronized (this) {
				if (closed) {
					return;
				}

				try {
					// signal end of transfer
					//logger.log(Level.DEBUG, "stream EOT enter");
					commChannel.offer(this, 10L, TimeUnit.SECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				} finally {
					logger.log(Level.DEBUG, "stream EOT");
					transfer = null;
					closed = true;
					txLock.release();
				}
			}
		}

	}

	public SseSession(String deviceId, SseEmitter emitter) {
		this.deviceId = deviceId;
		this.emitter = emitter;
	}

	public void cleanup() {
		synchronized (this) {
			valid = false;
			if (pingTask != null) {
				pingTask.cancel(false);
			}
		}
	}

	// using queue to synchronize
	// (note, that we don't really need to exchange the transfer object)
	private TransferState initAndWaitInternal() {
		try {
			transfer = new TransferState(UUID.randomUUID().toString());
			
			// notify webcam
			try {
				sendCaptureEvent(transfer.getToken());
			} catch (IOException e) {
				throw new TransferException(Code.CONNECTION_ERROR, "Failed to send the capture event.", e);
			}

			// send token to upload side
			if (!commChannel.offer(transfer, 10L, TimeUnit.SECONDS)) {
				// upload wasn't called
				throw new TransferException(Code.TIMEOUT, "Upload failed.");
			}
			
			// wait for stream from upload side
			var res = commChannel.poll(10L, TimeUnit.SECONDS);
			if (res==null) {
				throw new TransferException(Code.TIMEOUT, "Timed out while waiting for upload stream.");
			}
			return res;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		}
	}

	/**
	 * The main trigger action. Locks session, sends capture event with a new token
	 * and starts waiting for image upload from the camera.
	 * 
	 * @return
	 */
	public TransferState initAndWaitForStream() {
		TransferState res = null;
		boolean haveLock = false;
		try {
			// max one at time
			if (!txLock.tryAcquire(30L, TimeUnit.SECONDS)) {
				throw new TransferException(Code.TOO_MANY_REQUESTS, "Too many requests.");
			}
			haveLock = true;
			res = initAndWaitInternal();
			if (res==null) {
				transfer = null;
			}
			return res;
		} catch (InterruptedException e) {
			// from tryAcquire
			return null;
		} finally {			
			if (res == null && haveLock) {
				txLock.release();
			}
		}
	}

	/**
	 * Set stream to forward and waits for downloader.
	 * @param istream
	 * @param contentLength
	 * @return transfer or null if timeout or other error occurs
	 */
	public TransferState forwardStream(InputStream istream, int contentLength) {
		try {
			// wait for downloader
			var tx = commChannel.poll(10L, TimeUnit.SECONDS);
			if (tx == null) {
				return null;
			}
			tx.setStream(istream);
			tx.setContentLength(contentLength);
			
			// notify downloader
			if (!commChannel.offer(tx, 10L, TimeUnit.SECONDS)) {
				return null;
			}
			
			// wait for transfer to complete
			// TODO: it would be better to do more sophisticated waiting mechanism
			return commChannel.poll(120L, TimeUnit.SECONDS);
		} catch (InterruptedException e) {			
			Thread.currentThread().interrupt();
		}
		return null;
	}

	/**
	 * Send ping comment. Used by heartbeat task.
	 */
	public void pingTask() {
		try {
			if (valid) {
				emitter.send(SseEmitter.event().comment("ping"));
			}
		} catch (Exception e) {
			valid = false;
		}
	}

	public void sendCaptureEvent(String token) throws IOException {
		logger.log(Level.DEBUG, "Req capture with token " + token);

		var data = new TriggerEvent(token);		

		emitter.send(SseEmitter.event().name(CAPTURE_EVENT).data(data, MediaType.APPLICATION_JSON).build());
	}

	/**
	 * 
	 * @return Current token or empty string.
	 */
	public String getCurrentToken() {
		if (transfer == null) {
			return "";
		}
		return transfer.getToken();
	}

}
