package com.shopcentral.testing;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * The tests' own MySQL 8.4: one container for the whole test run, set up by the same script as
 * {@code compose.yaml}. {@code @ServiceConnection} points {@code spring.datasource.*} at it, whatever
 * {@code application.yml} says.
 */
@TestConfiguration(proxyBeanMethods = false)
public class MySqlContainerConfiguration {

    private static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withDatabaseName("catalog")
            .withUsername("shopcentral")
            .withPassword("shopcentral")
            .withCopyFileToContainer(MountableFile.forHostPath("../docker/mysql/01-databases.sql"),
                    "/docker-entrypoint-initdb.d/01-databases.sql");

    @Bean
    @ServiceConnection
    MySQLContainer mySqlContainer() {
        return MYSQL;
    }
}
