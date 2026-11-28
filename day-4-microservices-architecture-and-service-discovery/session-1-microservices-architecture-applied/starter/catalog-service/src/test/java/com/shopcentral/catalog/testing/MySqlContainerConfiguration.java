package com.shopcentral.catalog.testing;

import com.shopcentral.testing.MySql;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;

/**
 * The tests' own MySQL 8.4, connected to the database this service owns. {@code @ServiceConnection} points
 * {@code spring.datasource.*} at the container, whatever {@code application.yml} says.
 */
@TestConfiguration(proxyBeanMethods = false)
public class MySqlContainerConfiguration {

    @Bean
    @ServiceConnection
    MySQLContainer mySqlContainer() {
        return MySql.forDatabase("catalog");
    }
}
