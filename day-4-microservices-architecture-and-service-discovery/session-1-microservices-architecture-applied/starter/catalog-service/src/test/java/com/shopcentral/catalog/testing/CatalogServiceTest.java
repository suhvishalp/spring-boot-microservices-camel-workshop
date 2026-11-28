package com.shopcentral.catalog.testing;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/**
 * A test of the whole application: the real web server on a free port, a {@code MockMvc} for tests that do not
 * need the network, and MySQL in a container. Every test
 * class that carries this annotation asks for the same configuration, so the test framework starts the
 * application once and shares it between them.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(MySqlContainerConfiguration.class)
public @interface CatalogServiceTest {
}
