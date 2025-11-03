package peterhk.webcamcapture.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.concurrent.ScheduledFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter.SseEventBuilder;

import peterhk.webcamcapture.service.CaptureService;

@ExtendWith(MockitoExtension.class)
class CaptureServiceTest {
	CaptureService service;	
	@Mock
	TaskScheduler scheduler;
	SseEmitter emitter;
	@Mock
	ScheduledFuture schFuture;
	@Captor
	ArgumentCaptor<Runnable> task1;
	
	@BeforeEach
	public void beforeEach() {
		emitter = mock(SseEmitter.class);
		service = new CaptureService(scheduler, ()-> emitter);
		when(scheduler.scheduleAtFixedRate(any(), any())).thenReturn(schFuture);
	}
	
	@Test
	void testRegisterListener() {
		
		var session = service.registerListener("test");		
		
		verify(scheduler).scheduleAtFixedRate(any(), eq(service.getPingRate()));		
		assertNotNull(session);
		assertTrue(service.count()==1);		
	}
	
	@Test
	void testRemoveListener() {
				
		var session = service.registerListener("test");		
		service.removeListener(session);
		
		verify(schFuture).cancel(anyBoolean());		
		assertTrue(service.count()==0);		
	}
	
	@Test
	void testTaskCall() throws IOException {
				
		var session = service.registerListener("test");
		
		verify(scheduler).scheduleAtFixedRate(task1.capture(), eq(service.getPingRate()));
		
		// run the submitted task
		task1.getValue().run();
		
		ArgumentCaptor<SseEventBuilder> event = ArgumentCaptor.forClass(SseEventBuilder.class);
		verify(emitter).onCompletion(any());
		verify(emitter).onError(any());
		verify(emitter).send(event.capture());
		
		var data = event.getValue();
		assertEquals(":ping", data.build().stream().findFirst().get().getData().toString().trim());				
	}
}
