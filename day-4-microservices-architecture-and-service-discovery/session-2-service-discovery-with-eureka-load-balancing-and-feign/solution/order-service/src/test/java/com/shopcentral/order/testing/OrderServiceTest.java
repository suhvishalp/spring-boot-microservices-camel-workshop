package com.shopcentral.order.testing;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/**
 * A test of the whole of order-service: the real web server on a free port, MySQL in a container, and
 * {@link Upstreams} in the place of the services it calls. Every test class that carries this annotation
 * shares one application.
 *
 * <p>Two settings differ from {@code application.yml}, so that tests are fast: three orders a day per e-mail
 * address, and half a second of patience with another service.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"shopcentral.order.daily-limit=3", "shopcentral.clients.read-timeout=500ms",
                // No registry runs during ./mvnw verify: Upstreams lists the stand-ins by service name instead.
                "eureka.client.enabled=false"})
@AutoConfigureMockMvc
@Import({MySqlContainerConfiguration.class, Upstreams.Configuration.class})
public @interface OrderServiceTest {
}
