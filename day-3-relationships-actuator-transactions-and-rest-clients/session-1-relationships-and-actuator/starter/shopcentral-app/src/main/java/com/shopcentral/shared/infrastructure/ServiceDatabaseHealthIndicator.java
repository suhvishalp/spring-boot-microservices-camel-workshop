package com.shopcentral.shared.infrastructure;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A health indicator of our own. Spring Boot's {@code db} indicator says whether <em>a</em> database answers;
 * this one says whether it is <em>ours</em>: the connection is on the database this application owns, and Flyway
 * has migrated it.
 *
 * <p>An indicator is called on every health request, by load balancers and orchestrators, every few seconds:
 * it has to be cheap, and it must never throw.
 */
// TODO(lab-4.1): make this class a bean that implements HealthIndicator
public class ServiceDatabaseHealthIndicator {

    private static final List<String> SERVICE_DATABASES =
            List.of("catalog", "inventory", "notification", "orders", "pricing");

    private final JdbcTemplate jdbc;
    private final String expectedDatabase;

    public ServiceDatabaseHealthIndicator(JdbcTemplate jdbc,
                                          @Value("${shopcentral.database.name}") String expectedDatabase) {
        this.jdbc = jdbc;
        this.expectedDatabase = expectedDatabase;
    }

    // TODO(lab-4.2): UP when the connection is on expectedDatabase, DOWN otherwise or when a query fails;
    //  details: product, version, database, expectedDatabase, schemaVersion, visibleDatabases
    public Health health() {
        return Health.unknown().build();
    }
}
