package com.shopcentral.catalog;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The catalogue as a service of its own: stores, categories, products and variants, and the supplier feed.
 * {@code @SpringBootApplication} scans this package and below, {@code com.shopcentral.catalog}: what the service
 * shares with the others (the request id, the error contract) arrives through {@code shopcentral-starter}, as
 * auto-configuration, not by scanning.
 */
// TODO(lab-2.2) @EnableDiscoveryClient, and its import
@SpringBootApplication
public class CatalogServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(CatalogServiceApplication.class, args);
    }
}
