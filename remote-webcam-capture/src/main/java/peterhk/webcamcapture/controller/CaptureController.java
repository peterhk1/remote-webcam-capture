package peterhk.webcamcapture.controller;

import java.io.IOException;
import java.io.InputStream;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.concurrent.TimeoutException;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import peterhk.webcamcapture.service.CaptureService;
import peterhk.webcamcapture.service.TransferException;
import peterhk.webcamcapture.service.CaptureService.CapacityLimitException;
import peterhk.webcamcapture.service.SseSession.TransferState;

@Controller
@RequestMapping("/webcam")
public class CaptureController {
	private static final Logger logger = System.getLogger(CaptureController.class.getCanonicalName());

	private CaptureService captureService;

	public CaptureController(CaptureService cameraService) {
		this.captureService = cameraService;
	}

	@GetMapping("/")
	public String index() {
		return "capture.html";
	}

	/**
	 * After capture call, the device will upload the file using this endpoint. We
	 * use application/octet-stream to be able to stream the request.
	 * 
	 * @param deviceId Id string sent to subsribe endpoint.
	 * @param token    The webcam will receive this with trigger call.
	 * @param request
	 * @return
	 * @throws IOException
	 * @throws InterruptedException
	 */
	@PostMapping(path = "/upload", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
	public ResponseEntity<?> uploadFile(@RequestParam(required = true) String deviceId,
			@RequestParam(required = true) String token, HttpServletRequest request)
			throws IOException, InterruptedException {

		var session = captureService.getSession(deviceId);

		if (session == null || !session.getCurrentToken().equals(token)) {
			return ResponseEntity.notFound().build();
		}

		TransferState transfer = null;
		InputStream istream = request.getInputStream();
		try {
			transfer = captureService.forwardStream(session, istream, request.getContentLength());
		} finally {
			istream.close();

			if (transfer == null || (transfer != null && !transfer.isCompleted())) {
				return ResponseEntity.internalServerError().build();
			}
		}

		return ResponseEntity.ok().build();
	}

	/**
	 * Endpoint to trigger the capture and download image data.
	 * 
	 * @param deviceId
	 * @return
	 * @throws IOException
	 * @throws InterruptedException
	 */
	@GetMapping("/capture")
	@ResponseBody
	public ResponseEntity<StreamingResponseBody> capture(@RequestParam(defaultValue = "camera") String deviceId)
			throws IOException, InterruptedException {

		TransferState transfer = null;
		try {
			transfer = captureService.waitForUpload(deviceId);
			if (transfer == null || transfer.getStream() == null) {
				return ResponseEntity.notFound().build();
			}

			var _transfer = transfer;
			StreamingResponseBody response = ostream -> {
				try {
					// copy the stream
					int n = 0;
					byte[] buff = new byte[8 * 1024];
					var istream = _transfer.getStream();
					// note that once we start sending, we can't modify the response,
					// so it's up to the client to verify the file size
					while ((n = istream.read(buff)) != -1) {
						ostream.write(buff, 0, n);
						ostream.flush();
					}
					_transfer.setCompleted(true);
				} catch (Exception e) {
					logger.log(Level.WARNING, "IO error in capture.");
				} finally {
					_transfer.close();
					ostream.close();
				}
			};

			var builder = ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM);

			if (transfer.getContentLength() > -1) {
				builder = builder.contentLength(transfer.getContentLength());
			}

			return builder
					.header(HttpHeaders.CONTENT_DISPOSITION,
							ContentDisposition.builder("attachment").filename(deviceId + ".png").build().toString())
					.body(response);

		} catch (TransferException e) {
			if (transfer != null) {
				transfer.close();
			}
			// TODO: more specific error codes
			return ResponseEntity.internalServerError().build();
		}

	}

	/**
	 * Subscription endpoint. In js, use this with EvenSource.
	 * 
	 * @param deviceId
	 * @return
	 */
	@GetMapping(path = "/sse-subscribe", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	@ResponseBody
	public ResponseEntity<SseEmitter> eventSource(@RequestParam(defaultValue = "camera") @NotBlank String deviceId) {

		var session = captureService.registerListener(deviceId);

		return ResponseEntity.ok(session.getEmitter());
	}

	@ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
	@ExceptionHandler(CapacityLimitException.class)
	public void allowedLimitReached() {
	}

	@ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
	@ExceptionHandler(value = { InterruptedException.class, IOException.class })
	public void handleExceptions(Exception e) {
		logger.log(Level.WARNING, e.toString());
	}
}
