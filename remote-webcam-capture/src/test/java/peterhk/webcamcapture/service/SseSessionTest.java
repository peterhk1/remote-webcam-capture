package peterhk.webcamcapture.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;

import peterhk.webcamcapture.service.SseSession;
import peterhk.webcamcapture.service.SseSession.TransferState;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@ExtendWith(MockitoExtension.class)
class SseSessionTest {	
	SseEmitter emitter;
	SseSession session;
		
	@BeforeEach
	void beforeEach() {
		emitter = mock(SseEmitter.class);
		session = new SseSession("deviceId", emitter);
	}
	
	@Test
	void testCaptureEvent() throws IOException {
		ArgumentCaptor<Set<DataWithMediaType>> event = ArgumentCaptor.forClass(Set.class);
		
		session.sendCaptureEvent("");
		
		verify(emitter).send(event.capture());
		var captParam = event.getValue();
		assertTrue(captParam.stream().findFirst().get().getData().toString().contains("event:capture"));
	}

	@Test
	void testStreamForwarding() throws InterruptedException {
		// producer/consumer rly
				
		AtomicReference<TransferState> ti = new AtomicReference<>();
		AtomicReference<TransferState> tiRecv = new AtomicReference<>();
		InputStream is = mock(InputStream.class);
		
		Thread t1 = new Thread(()->{			
			var transfer = session.initAndWaitForStream();
			tiRecv.set(transfer);
			transfer.close();
			
		});
		Thread t2 = new Thread(()-> {			
				session.forwardStream(is, 123);
		});
		
		t1.start();
		t2.start();
		t1.join();
		t2.join();
				
		assertEquals(is, tiRecv.get().getStream());
		assertEquals(123, tiRecv.get().getContentLength());
		assertTrue(session.getTxLock().availablePermits()==1);
	}
}
