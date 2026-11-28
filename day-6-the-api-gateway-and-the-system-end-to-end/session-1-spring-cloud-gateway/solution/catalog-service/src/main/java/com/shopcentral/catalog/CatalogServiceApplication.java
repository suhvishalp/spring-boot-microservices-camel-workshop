package com.shopcentral.catalog;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * The catalogue as a service of its own: stores, categories, products and variants, and the supplier feed.
 * {@code @SpringBootApplication} scans this package and below, {@code com.shopcentral.catalog}: what the service
 * shares with the others (the request id, the error contract) arrives through {@code shopcentral-starter}, as
 * auto-configuration, not by scanning.
 *
 * <p>{@code @EnableDiscoveryClient}: the service registers with the registry (Eureka, because its client is on
 * the classpath) and can look other services up by name. With the starter on the classpath Spring Cloud does
 * this without the annotation too; it is written down so that nobody has to know that.
 */
@SpringBootApplication
@EnableDiscoveryClient
public class CatalogServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(CatalogServiceApplication.class, args);
    }
}
