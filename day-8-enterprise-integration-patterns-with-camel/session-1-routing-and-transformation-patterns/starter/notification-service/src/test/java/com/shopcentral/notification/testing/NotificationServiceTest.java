package com.shopcentral.notification.testing;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/**
 * A test of the whole of notification-service: the real web server on a free port, a {@code MockMvc}, and MySQL in a
 * container. From D7-S2 also ActiveMQ Classic in a container and a stand-in for the catalogue ({@link Messaging}).
 * Every test class that carries this annotation shares one application.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
// No registry runs during ./mvnw verify: the Eureka client is switched off for tests.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "eureka.client.enabled=false")
@AutoConfigureMockMvc
@Import({MySqlContainerConfiguration.class, Messaging.Configuration.class})
public @interface NotificationServiceTest {
}
