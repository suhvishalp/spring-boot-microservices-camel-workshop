package com.shopcentral.inventory;

import java.time.Clock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * Inventory as a service of its own: how much of each SKU is in stock, and what is held for an order. It was
 * never part of the single application; it joins the system as a fourth service with a database of its own.
 */
// TODO(lab-2.2) @EnableDiscoveryClient, and its import
@SpringBootApplication
public class InventoryServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(InventoryServiceApplication.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
