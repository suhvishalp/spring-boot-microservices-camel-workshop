package com.shopcentral;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The beans that are still ours to declare: one. The {@code JsonMapper}, the web server, the connection pool and
 * the {@code JdbcTemplate} are auto-configured by Spring Boot, and scanning is done by
 * {@code @SpringBootApplication}.
 */
@Configuration
public class ShopCentralConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
