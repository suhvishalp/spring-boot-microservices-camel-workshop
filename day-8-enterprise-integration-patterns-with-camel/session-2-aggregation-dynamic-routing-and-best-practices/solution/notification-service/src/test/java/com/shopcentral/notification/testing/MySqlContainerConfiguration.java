package com.shopcentral.notification.testing;

import com.shopcentral.testing.MySql;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;

/** The tests' own MySQL 8.4, connected to the database this service owns. */
@TestConfiguration(proxyBeanMethods = false)
public class MySqlContainerConfiguration {

    @Bean
    @ServiceConnection
    MySQLContainer mySqlContainer() {
        return MySql.forDatabase("notification");
    }
}
