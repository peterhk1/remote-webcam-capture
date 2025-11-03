package peterhk.webcamcapture.config;

import static java.lang.System.Logger.Level.DEBUG;

import org.apache.catalina.connector.Connector;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.servlet.server.ServletWebServerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@Configuration
public class AppConfig {
	@Bean
	@ConditionalOnProperty(name = "server.ssl.key-store")
	public ServletWebServerFactory servletContainer(@Value("${server.http.port:8080}") int httpPort) {
		// configure http connector
		Connector connector = new Connector(TomcatServletWebServerFactory.DEFAULT_PROTOCOL);
		connector.setScheme("http");
		connector.setSecure(false);
		connector.setPort(httpPort);

		TomcatServletWebServerFactory tomcat = new TomcatServletWebServerFactory();
		tomcat.addAdditionalTomcatConnectors(connector);
		return tomcat;
	}

	@EventListener
	public void printMappings(ContextRefreshedEvent event) {
		System.out.println(AppConfig.class.getCanonicalName());
		var logger = System.getLogger(AppConfig.class.getCanonicalName() + ".printMappings");
		if (!logger.isLoggable(DEBUG)) {
			return;
		}

		var handlerMapping = event.getApplicationContext().getBean(RequestMappingHandlerMapping.class);

		logger.log(DEBUG, "Mappings:");
		handlerMapping.getHandlerMethods().forEach((key, value) -> System.out.println(key + " -> " + value));

	}
}
