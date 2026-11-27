package com.shopcentral.order;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Orders as a service of its own: carts, checkout, orders and the order events. What it needs from the
 * catalogue and from pricing it asks for over HTTP; it has no access to their classes or their tables.
 */
@SpringBootApplication
public class OrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
