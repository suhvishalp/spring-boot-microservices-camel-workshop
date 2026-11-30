package com.shopcentral.gateway.testing;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;

/**
 * A test of the whole gateway: the real web server on a free port, with {@link Services} in the place of the
 * services behind it. Every test class that carries this annotation shares one gateway.
 *
 * <p>A few settings differ from the configuration repository, so that tests are fast and do not get in each
 * other's way: the gateway waits one second for a service's answer, not fifteen; an open circuit breaker tries
 * again after one second, not ten; and the rate limit is so generous that only the test that tightens it runs
 * into it. Redis is the tests' own, in a container.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"shopcentral.gateway.read-timeout=1s",
                "resilience4j.circuitbreaker.instances.stock.wait-duration-in-open-state=1s",
                "shopcentral.gateway.rate-limit.replenish-rate=100000",
                "shopcentral.gateway.rate-limit.burst-capacity=100000"})
@Import(Services.Configuration.class)
@ContextConfiguration(initializers = Services.RedisPort.class)
public @interface GatewayTest {
}
