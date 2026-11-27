package com.shopcentral.jpa;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.shopcentral.testing.JpaSliceTest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/** D2-S2 Lab 2 · Flyway migrations and seed data. */
@JpaSliceTest
class FlywayMigrationTest {

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    Flyway flyway;
    @Autowired
    Environment environment;

    @Disabled("enable in Lab 1")
    @Test
    void theMigrationsRanInOrderAndFlywayRemembersThem() {
        List<String> history = jdbc.queryForList(
                "SELECT CONCAT(version, ' ', description, ' ', success) FROM flyway_schema_history "
                        + "ORDER BY installed_rank", String.class);

        assertThat(history).containsExactly("1 catalog schema 1", "2 catalog seed 1",
                "3 product categories 1");     // V3 joined in D3-S1
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("3");
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Disabled("enable in Lab 1")
    @Test
    void theSchemaIsWhatTheMigrationsSayAndNothingElse() {
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE() "
                        + "ORDER BY table_name", String.class);

        assertThat(tables).containsExactly("categories", "flyway_schema_history", "product_categories",
                "products", "stores", "variants");
    }

    @Test
    void theSeedOfV2IsThere() {
        assertThat(count("stores")).isEqualTo(2);
        assertThat(count("categories")).isEqualTo(8);
        assertThat(count("products")).isEqualTo(10);
        assertThat(count("variants")).isEqualTo(20);
        assertThat(jdbc.queryForList("SELECT v.sku FROM variants v JOIN products p ON p.id = v.product_id "
                + "WHERE p.product_key = 'cotton-kurta' ORDER BY v.id", String.class))
                .containsExactly("KURTA-S", "KURTA-M", "KURTA-L");
    }

    @Test
    void hibernateOnlyValidatesItNeverChangesTheSchema() {
        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
    }

    @Disabled("enable in Lab 1")
    @Test
    void aMigrationThatHasRunIsProtectedByItsChecksum() {
        // validate() compares the files on the classpath with the checksums in the history table and throws
        // when one was edited after it ran.
        flyway.validate();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE checksum IS NOT NULL",
                Integer.class)).isEqualTo(3);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }
}
