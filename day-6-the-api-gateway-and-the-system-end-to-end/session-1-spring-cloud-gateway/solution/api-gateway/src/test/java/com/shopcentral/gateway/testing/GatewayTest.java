package com.shopcentral.gateway.testing;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * A test of the whole gateway: the real web server on a free port, with {@link Services} in the place of the
 * services behind it. Every test class that carries this annotation shares one gateway.
 *
 * <p>One setting differs from the configuration repository, so that tests are fast: the gateway waits one
 * second for a service's answer, not fifteen.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "shopcentral.gateway.read-timeout=1s")
@Import(Services.Configuration.class)
public @interface GatewayTest {
}
