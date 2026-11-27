package com.shopcentral.shared.infrastructure;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Asks the database who it is. The {@link JdbcTemplate} and the connection pool behind it are auto-configured
 * from {@code spring.datasource.*}; this class only uses them.
 *
 * <p>TODO(lab-4.7): delete this class together with {@code SystemController}.
 */
@Repository
public class DatabaseInfo {

    /** What the connection says about itself. */
    public record Summary(String product, String version, String database, List<String> visibleDatabases) {
    }

    private static final List<String> SERVICE_DATABASES =
            List.of("catalog", "inventory", "notification", "orders", "pricing");

    private final JdbcTemplate jdbc;

    public DatabaseInfo(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Summary summary() {
        String version = jdbc.queryForObject("SELECT VERSION()", String.class);
        String database = jdbc.queryForObject("SELECT DATABASE()", String.class);
        List<String> visible = jdbc.queryForList("SHOW DATABASES", String.class).stream()
                .filter(SERVICE_DATABASES::contains).sorted().toList();
        return new Summary("MySQL", version, database, visible);
    }
}
