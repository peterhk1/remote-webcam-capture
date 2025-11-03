package peterhk.webcamcapture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.client.WebClient;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import peterhk.webcamcapture.service.SseSession;


@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {"webcam.sse.pingrate=100ms", "server.ssl.enabled=false", "server.port=0"})
public class WebcamCaptureIntegrationTest {
	@LocalServerPort
	int port;
	
	WebTestClient client;
	WebClient wclient;
	
	final static String subscribePath = "/sse-subscribe";
	
	@BeforeEach
	void beforeEach() {
		client = WebTestClient.bindToServer().baseUrl("http://localhost:"+port+"/webcam")
				.responseTimeout(Duration.ofSeconds(60))
				.build();		
	}
	
	@AfterEach
	void afterEach() {
		System.out.println("================");
	}
	
	@Test
	void testConnect() {
		var response = client.get().uri("/").exchange().expectStatus().isOk()
			.expectBody(String.class);
		assertTrue(response.returnResult().getResponseBody().length()>0);
	}
	

	@Test
	void testSubscribeShouldSendPings() throws InterruptedException {		
		final int noOfEvents = 3;
		
		var latch = new CountDownLatch(noOfEvents);		
		var pings = new AtomicInteger(0);
		
		var response = client.get().uri(subscribePath+"?deviceId=webcam1")
				.accept(MediaType.TEXT_EVENT_STREAM)				
				.exchange()				
				.expectStatus().isOk()
				.expectHeader().contentType(MediaType.TEXT_EVENT_STREAM)
				.returnResult(ServerSentEvent.class)
				.getResponseBody()
//				.map(dataBuffer -> {
//			          // Convert the DataBuffer to a UTF‑8 String
//			          byte[] bytes = new byte[dataBuffer.readableByteCount()];
//			          dataBuffer.read(bytes);
//			          DataBufferUtils.release(dataBuffer);
//			          return new String(bytes, StandardCharsets.UTF_8).trim();
//			      })
//				.flatMapIterable(data-> { return Arrays.asList(data.split("\n\n"));})
//				.doOnNext(sse -> System.out.println("Raw SSE: " + sse))
				.take(noOfEvents)
				.subscribe(
			            event -> {			                
			                if ("ping".equals(event.comment())) {
			                	pings.incrementAndGet();
			                }
			                latch.countDown();
			            },
			            error -> {
			                System.err.println("Error: " + error);
			                latch.countDown();
			            },
			            () -> {
			                System.out.println("Stream completed");
			                latch.countDown();
			            }
	            );
		
		latch.await(10, TimeUnit.SECONDS);
		assertEquals(noOfEvents, pings.get());
		
		response.dispose();
	}
	
	@RepeatedTest(10)
	void testCapture() throws InterruptedException, JsonMappingException, JsonProcessingException {
		var eventSentLatch = new CountDownLatch(1);
		var captureResponseLatch = new CountDownLatch(1);
		
		StringBuilder token = new StringBuilder();
		StringBuilder captured = new StringBuilder();
		
		// required for quotes in data()
		ParameterizedTypeReference<ServerSentEvent<String>> typeRef =
		        new ParameterizedTypeReference<ServerSentEvent<String>>() {};


		var uploader = new Thread(()->{
			@SuppressWarnings("unused")
			var response3 = client.post().uri("/upload?deviceId=cam1&token="+token.toString())
					.contentType(MediaType.APPLICATION_OCTET_STREAM)
					.bodyValue("testtest")
					.exchange().expectStatus().isOk();
		}, "upload thread");

		
		
		var response = client.get().uri(subscribePath+"?deviceId=cam1")
				.accept(MediaType.TEXT_EVENT_STREAM)				
				.exchange().expectStatus().isOk()
				.expectHeader().contentType(MediaType.TEXT_EVENT_STREAM)
				.returnResult(typeRef)
				.getResponseBody()
//				.doOnNext(sse -> System.out.println("Raw SSE: " + sse))
				.subscribe(
						event -> {
							if (SseSession.CAPTURE_EVENT.equals(event.event())) {
								System.out.println("Capture event: "+event.data().toString());
								try {
									var m = new ObjectMapper().readValue(event.data(), Map.class);
									token.append(m.get("token"));									
									// invoke upload
									uploader.start();
								} catch (JsonProcessingException e) {								
									e.printStackTrace();
								}
								
								eventSentLatch.countDown();
							}
						}, error -> {
							System.err.println("Error: " + error);
							eventSentLatch.countDown();
						}, () -> {
							System.out.println("Stream completed");
							eventSentLatch.countDown();
						}
	            );
		
		
		System.out.println("Requesting capture");
		
		var capturer = new Thread(()->{
			@SuppressWarnings("unused")
			var response2 = client.get().uri("/capture?deviceId=cam1")
					.accept(MediaType.APPLICATION_OCTET_STREAM)
					.exchange().expectStatus().isOk()
					.returnResult(String.class).getResponseBody()
					.subscribe(
							event -> {
								System.out.println("Received: "+event);
								captured.append(event);
								captureResponseLatch.countDown();
							}, error -> {
								System.err.println("Error: " + error);
								
							}, () -> {
								System.out.println("Stream completed");
								
							}
					);
		}, "capture request thread");
		

		
		capturer.start();
		
		// wait for ticket 
		eventSentLatch.await(60, TimeUnit.SECONDS);
		var ticketId = token.toString();
		
		assertTrue(ticketId.length()>0);
		
		System.out.println("got sse ticket: " + ticketId);
		
		capturer.join();
		uploader.join();		
		captureResponseLatch.await(10L, TimeUnit.SECONDS);
		
		response.dispose();
		
		assertEquals("testtest", captured.toString());
	}
	
	@Test
	void testCaptureShouldFail() {
		@SuppressWarnings("unused")
		var response1 = client.get().uri("/capture?deviceId=cam2")
				.accept(MediaType.APPLICATION_OCTET_STREAM)
				.exchange().expectStatus().is5xxServerError().returnResult(String.class).getResponseBody();
		
	}
	
	@Test
	void testInvalidToken() throws InterruptedException {
		var latch = new CountDownLatch(1);
		
		ParameterizedTypeReference<ServerSentEvent<String>> typeRef =
		        new ParameterizedTypeReference<ServerSentEvent<String>>() {};
		        
		var response = client.get().uri(subscribePath+"?deviceId=cam1")
				.accept(MediaType.TEXT_EVENT_STREAM)				
				.exchange().expectStatus().isOk()
				.expectHeader().contentType(MediaType.TEXT_EVENT_STREAM)
				.returnResult(typeRef)
				.getResponseBody()
				.subscribe(
						event -> {
								//System.out.println("Event: "+event);
								latch.countDown();
							
						}, error -> {
							System.err.println("Error: " + error);
							latch.countDown();
						}, () -> {
							System.out.println("Stream completed");
							latch.countDown();
						}
	            );
		
		latch.await(10, TimeUnit.SECONDS);
		
		client.post().uri("/upload?deviceId=cam1&token=abcd")
			.accept(MediaType.APPLICATION_OCTET_STREAM)
			.exchange().expectStatus().isNotFound();
		
		response.dispose();
	}
}
