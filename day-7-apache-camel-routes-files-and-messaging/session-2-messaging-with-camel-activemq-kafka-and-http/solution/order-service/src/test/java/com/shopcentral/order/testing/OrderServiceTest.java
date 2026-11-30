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
 * <p>A few settings differ from {@code application.yml}, so that tests are fast: three orders a day per e-mail
 * address, half a second of patience with another service, and shorter waits in the fault tolerance.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"shopcentral.order.daily-limit=3", "shopcentral.clients.read-timeout=500ms",
                // Fault tolerance, hurried along: retries wait 20 ms instead of 200, an open breaker tries again
                // after one second instead of ten, and no test runs into the rate limit by accident.
                "shopcentral.clients.catalog.read-timeout=300ms",
                "spring.cloud.openfeign.client.config.catalog-service.read-timeout=300",
                "resilience4j.retry.instances.catalog.wait-duration=20ms",
                "resilience4j.retry.instances.inventory.wait-duration=20ms",
                "resilience4j.circuitbreaker.instances.inventory.wait-duration-in-open-state=1s",
                "resilience4j.ratelimiter.instances.checkout.limit-for-period=1000",
                // No registry runs during ./mvnw verify: Upstreams lists the stand-ins by service name instead.
                "eureka.client.enabled=false"})
@AutoConfigureMockMvc
@Import({MySqlContainerConfiguration.class, Upstreams.Configuration.class})
public @interface OrderServiceTest {
}
