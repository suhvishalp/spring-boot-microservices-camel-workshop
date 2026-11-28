package com.shopcentral.order;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * Orders as a service of its own: carts, checkout, orders and the order events. What it needs from the
 * catalogue and from pricing it asks for over HTTP; it has no access to their classes or their tables.
 *
 * <p>{@code @EnableDiscoveryClient}: the service registers with the registry (Eureka, because its client is on
 * the classpath) and can look other services up by name. With the starter on the classpath Spring Cloud does
 * this without the annotation too; it is written down so that nobody has to know that.
 *
 * <p>{@code @EnableFeignClients}: every interface with {@code @FeignClient} in this package and below gets an
 * implementation and becomes a bean.
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients
public class OrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
