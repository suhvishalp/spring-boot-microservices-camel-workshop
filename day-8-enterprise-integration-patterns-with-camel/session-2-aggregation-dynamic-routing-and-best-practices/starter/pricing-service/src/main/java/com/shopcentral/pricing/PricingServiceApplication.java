package com.shopcentral.pricing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/** Pricing as a service of its own: a price per SKU and currency, the discount-rule chain, quotes. *
 * <p>{@code @EnableDiscoveryClient}: the service registers with the registry (Eureka, because its client is on
 * the classpath) and can look other services up by name. With the starter on the classpath Spring Cloud does
 * this without the annotation too; it is written down so that nobody has to know that.
 */
@SpringBootApplication
@EnableDiscoveryClient
public class PricingServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(PricingServiceApplication.class, args);
    }
}
