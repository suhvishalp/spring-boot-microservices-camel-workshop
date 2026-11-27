package com.shopcentral.shared.infrastructure;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * A health indicator of our own. Spring Boot's {@code db} indicator says whether <em>a</em> database answers;
 * this one says whether it is <em>ours</em>: the connection is on the database this application owns, and Flyway
 * has migrated it. It appears in {@code /actuator/health} as {@code serviceDatabase}: the bean's name without
 * the suffix {@code HealthIndicator}.
 *
 * <p>An indicator is called on every health request, by load balancers and orchestrators, every few seconds:
 * it has to be cheap, and it must never throw. Whatever it throws is reported as DOWN with the exception.
 */
@Component
public class ServiceDatabaseHealthIndicator implements HealthIndicator {

    private static final List<String> SERVICE_DATABASES =
            List.of("catalog", "inventory", "notification", "orders", "pricing");

    private final JdbcTemplate jdbc;
    private final String expectedDatabase;

    public ServiceDatabaseHealthIndicator(JdbcTemplate jdbc,
                                          @Value("${shopcentral.database.name}") String expectedDatabase) {
        this.jdbc = jdbc;
        this.expectedDatabase = expectedDatabase;
    }

    @Override
    public Health health() {
        try {
            String database = jdbc.queryForObject("SELECT DATABASE()", String.class);
            Health.Builder health = expectedDatabase.equals(database) ? Health.up() : Health.down();
            return health
                    .withDetail("product", "MySQL")
                    .withDetail("version", jdbc.queryForObject("SELECT VERSION()", String.class))
                    .withDetail("database", String.valueOf(database))
                    .withDetail("expectedDatabase", expectedDatabase)
                    .withDetail("schemaVersion", jdbc.queryForObject(
                            "SELECT version FROM flyway_schema_history WHERE success = 1 "
                                    + "ORDER BY installed_rank DESC LIMIT 1", String.class))
                    .withDetail("visibleDatabases", jdbc.queryForList("SHOW DATABASES", String.class).stream()
                            .filter(SERVICE_DATABASES::contains).sorted().toList())
                    .build();
        } catch (RuntimeException e) {
            return Health.down(e).withDetail("expectedDatabase", expectedDatabase).build();
        }
    }
}
