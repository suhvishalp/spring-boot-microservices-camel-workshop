package com.shopcentral.gateway;

import com.shopcentral.gateway.cors.CorsProperties;
import com.shopcentral.gateway.ratelimit.RateLimitProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * The single entry point of ShopCentral. A client talks to one address, {@code http://localhost:8080}; which
 * service answers a path is the gateway's knowledge, not the client's.
 *
 * <p>There is no gateway annotation: the starter on the classpath is the gateway. What this application adds
 * is its routes ({@code application.yml}, or {@code routes/JavaRoutes} with the profile {@code java-routes})
 * and its own filters ({@code filter/}).
 *
 * <p>It is a servlet application (Spring Cloud Gateway Server WebMVC), like every service: one thread per
 * request, the same filters, the same error contract.
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableConfigurationProperties({GatewayProperties.class, CorsProperties.class, RateLimitProperties.class})
public class ApiGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
