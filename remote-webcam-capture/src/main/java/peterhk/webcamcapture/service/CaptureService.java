package peterhk.webcamcapture.service;

import static java.lang.System.Logger.Level.DEBUG;

import java.io.InputStream;
import java.lang.System.Logger;
import java.lang.ref.Reference;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.inject.Provider;
import peterhk.webcamcapture.service.SseSession.TransferState;
import peterhk.webcamcapture.service.TransferException.Code;

@Service
public class CaptureService {
	private final static Logger logger = System.getLogger(CaptureService.class.getCanonicalName());

	private Provider<SseEmitter> emitterFactory;
	private TaskScheduler heartbeatScheduler;
	
	@Value("${webcam.sse.pingrate:10000ms}")
	private Duration pingRate;

//	private Semaphore availListeners = new Semaphore(10, true);

	private ConcurrentHashMap<String, SseSession> sessions = new ConcurrentHashMap<>();

	public class CapacityLimitException extends RuntimeException {
	};

	public CaptureService(TaskScheduler heartbeatScheduler, Provider<SseEmitter> emitterFactory) {
		this.heartbeatScheduler = heartbeatScheduler;
		this.emitterFactory = emitterFactory;
	}

	/**
	 * Callback of SseEvent event handlers.
	 * (note that this is called asynchronously)
	 * 
	 * @param session
	 */
	public void removeListener(SseSession session) {
		logger.log(DEBUG, "Removing session for " + session.getDeviceId());
		
		session.cleanup();
		sessions.remove(session.getDeviceId(), session);
	}

	/**
	 * Adds a new listener. If there is an old one, removes it and calls complete().
	 * 
	 * @return SseSession for the new listener.
	 */
	public SseSession registerListener(String deviceId) {
		if (deviceId == null || "".equals(deviceId)) {
			return null;
		}

// used for some experiments		
//		if (!availListeners.tryAcquire()) {
//			throw new CapacityLimitException();
//		}

		logger.log(DEBUG, "Subscribing " + deviceId);

		SseSession newSession, oldSession;

		// emitter for the current thread/connection
		var emitter = emitterFactory.get();
		newSession = new SseSession(deviceId, emitter);

		emitter.onCompletion(() -> {
			removeListener(newSession);
//				availListeners.release();
		});

		emitter.onError(throwable -> {
			removeListener(newSession);
		});

		emitter.onTimeout(() -> {
			removeListener(newSession);
		});

		synchronized (newSession) {
			var task = heartbeatScheduler.scheduleAtFixedRate(newSession::pingTask, pingRate);
			newSession.setPingTask(task);
		}

		// the last wins..
		// (at this point, we can face races, so everything must be set) 
		oldSession = sessions.put(deviceId, newSession);

		if (oldSession != null) {
			// invoke completion listeners
			logger.log(DEBUG, "Session for " + deviceId + " was present. Replacing.");
			oldSession.getEmitter().complete();
		}

		return newSession;
	}

	public int count() {
		return sessions.size();
	}

	public Duration getPingRate() {
		return pingRate;
	}

	public SseSession getSession(String deviceId) {
		return sessions.get(deviceId);
	}

	
	/**
	 * Waits for the uploader thread to forward the stream.
	 * 
	 * @param deviceId
	 * @return TransferState with stream set or throws.
	 * @throws TransferException
	 */
	public TransferState waitForUpload(String deviceId) {
		logger.log(DEBUG, "Recv transfer request for " + deviceId);

		var session = getSession(deviceId);
		if (session == null) {
			logger.log(DEBUG, "Sse session not found.");
			throw new TransferException(Code.SESSION_NOT_FOUND, "Sse session not found.");
		}

		// acquire lock and init state
		var transfer = session.initAndWaitForStream();
		if (transfer == null) {
			logger.log(DEBUG, "Transfer is null.");
		}

		logger.log(DEBUG, "Session token for " + deviceId + " is " + transfer.getToken());

		return transfer;
	}

	/**
	 * Forwards the stream to thread waiting in /capture and awaits completion.
	 * 
	 * @param session
	 * @param istream
	 * @param contentLength
	 * @return
	 */
	public TransferState forwardStream(SseSession session, InputStream istream, int contentLength) {
		return session.forwardStream(istream, contentLength);
	}
	
	/** 
	 * Ensure graceful shutdowns.
	 * @param event
	 */
	@EventListener
	public void handleShutdown(ContextClosedEvent event) {
		for (var session : sessions.values()) {
			var emitter = session.getEmitter();
			if (emitter != null) {
				emitter.complete();
			}
		}
	}
}
