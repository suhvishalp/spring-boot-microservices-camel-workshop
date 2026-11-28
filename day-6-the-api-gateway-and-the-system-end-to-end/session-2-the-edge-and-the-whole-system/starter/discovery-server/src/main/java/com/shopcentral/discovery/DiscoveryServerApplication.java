package com.shopcentral.discovery;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.netflix.eureka.server.EnableEurekaServer;

/**
 * The registry. {@code @EnableEurekaServer} turns an ordinary Spring Boot application into a Eureka server:
 * a table of who is where, kept in memory, with a REST API under {@code /eureka} that the services use and a
 * dashboard at {@code /} for people.
 *
 * <p>The table is made of <em>leases</em>. A service registers itself, renews its lease with a heartbeat every
 * few seconds, and cancels it when it shuts down properly. A lease that is not renewed expires, and the
 * server's eviction task removes it: that is how a crashed instance leaves the table.
 */
@SpringBootApplication
@EnableEurekaServer
public class DiscoveryServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(DiscoveryServerApplication.class, args);
    }
}
