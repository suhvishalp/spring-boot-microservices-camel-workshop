package com.shopcentral.inventory;

import java.time.Clock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.context.annotation.Bean;

/**
 * Inventory as a service of its own: how much of each SKU is in stock, and what is held for an order. It was
 * never part of the single application; it joins the system as a fourth service with a database of its own.
 *
 * <p>{@code @EnableDiscoveryClient}: the service registers with the registry (Eureka, because its client is on
 * the classpath) and can look other services up by name. With the starter on the classpath Spring Cloud does
 * this without the annotation too; it is written down so that nobody has to know that.
 */
@SpringBootApplication
@EnableDiscoveryClient
public class InventoryServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(InventoryServiceApplication.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
