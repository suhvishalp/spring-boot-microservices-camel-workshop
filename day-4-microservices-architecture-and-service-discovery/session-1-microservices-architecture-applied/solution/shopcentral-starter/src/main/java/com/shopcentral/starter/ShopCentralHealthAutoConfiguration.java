package com.shopcentral.starter;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The health indicator {@code serviceDatabase} for every service that has Actuator, a database, and says which
 * database is its own with {@code shopcentral.database.name}. It runs after Boot has made the
 * {@code JdbcTemplate}; a condition on a bean only sees beans that were defined before it is evaluated.
 */
@AutoConfiguration(afterName = "org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration")
@ConditionalOnClass({HealthIndicator.class, JdbcTemplate.class})
@ConditionalOnProperty("shopcentral.database.name")
public class ShopCentralHealthAutoConfiguration {

    @Bean
    @ConditionalOnBean(JdbcTemplate.class)
    @ConditionalOnMissingBean(name = "serviceDatabaseHealthIndicator")
    ServiceDatabaseHealthIndicator serviceDatabaseHealthIndicator(JdbcTemplate jdbc, Environment environment) {
        return new ServiceDatabaseHealthIndicator(jdbc, environment.getRequiredProperty("shopcentral.database.name"));
    }
}
