package peterhk.webcamcapture.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Configuration
@EnableScheduling
public class BeansConfig {

	@Bean
	@Scope("prototype")
	SseEmitter sseEmitter() {
		return new SseEmitter(0L);
	}

//	@Bean
//	public SseManagementService createSseManagementService(TaskScheduler scheduler) {
//		return new SseManagementService(scheduler, ()->{ return new SseEmitter(0L);}); 
//	}
}
