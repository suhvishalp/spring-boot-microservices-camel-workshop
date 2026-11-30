package com.shopcentral.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;

/**
 * A test of the real config server on a free port, serving a Git repository made of {@code config-repo/}, with
 * the classroom's key. Every test class that carries this annotation shares one server and one repository
 * ({@link Repositories#SERVED}); a test that commits to it puts back what it changed.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(classes = ConfigServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        // What run.sh passes as ENCRYPT_KEY. Given here and not by the initializer: the key is read very early,
        // before the application context (and its initializers) exists.
        properties = "encrypt.key=" + ConfigRepository.KEY)
@ContextConfiguration(initializers = Repositories.Initializer.class)
public @interface ConfigServerTest {
}
