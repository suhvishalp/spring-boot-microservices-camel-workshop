package com.shopcentral;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * ShopCentral as a Spring Boot application. {@code @SpringBootApplication} is three annotations in one:
 * {@code @SpringBootConfiguration} (a {@code @Configuration}), {@code @ComponentScan} (this package and below)
 * and {@code @EnableAutoConfiguration} (Boot configures what it finds on the classpath, unless we did).
 *
 * <p>Run it: {@code ./mvnw spring-boot:run}
 */
@SpringBootApplication
public class ShopCentralApplication {

    public static void main(String[] args) {
        SpringApplication.run(ShopCentralApplication.class, args);
    }
}
