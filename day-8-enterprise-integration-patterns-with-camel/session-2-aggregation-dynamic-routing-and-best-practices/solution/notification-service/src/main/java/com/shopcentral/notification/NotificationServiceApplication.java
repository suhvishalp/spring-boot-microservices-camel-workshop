package com.shopcentral.notification;

import java.time.Clock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.context.annotation.Bean;

/**
 * Notifications as a service of its own: it hears that an order was placed, sends the shopper a confirmation,
 * and remembers that it did. It knows nothing else about orders: what it is told is all it has.
 *
 * <p>How it hears is the part that changes. Today order-service tells it over HTTP
 * ({@code POST /api/notifications/order-placed}). On Day 7 a Camel route takes the same message from a queue
 * and calls the same method, {@code ConfirmationService.orderPlaced}: see {@code docs/camel-seams.md}.
 */
@SpringBootApplication
@EnableDiscoveryClient
public class NotificationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotificationServiceApplication.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
