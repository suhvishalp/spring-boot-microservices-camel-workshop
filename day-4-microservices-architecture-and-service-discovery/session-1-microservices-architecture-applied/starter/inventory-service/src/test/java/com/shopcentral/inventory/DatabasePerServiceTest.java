package com.shopcentral.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.shopcentral.inventory.testing.InventoryServiceTest;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/** D4-S1 Lab 2 · a database per service: the inventory service joins, and no table is shared. */
@Disabled("enable in Lab 2")
@InventoryServiceTest
class DatabasePerServiceTest {

    /** Which database belongs to which service: the system table of the course, as data. */
    static final Map<String, String> DATABASE_OF = Map.of("catalog-service", "catalog",
            "pricing-service", "pricing", "order-service", "orders", "inventory-service", "inventory");

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;

    @Test
    void theServiceIsConnectedToItsOwnDatabaseAndSaysSo() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("inventory");
        assertThat(new Http(port).get("/actuator/health/serviceDatabase").body().get("details").get("database")
                .asString()).isEqualTo("inventory");
    }

    @Test
    void itsDatabaseHoldsItsOwnTablesAndNoOthers() {
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables "
                + "WHERE table_schema = DATABASE() ORDER BY table_name", String.class))
                .containsExactly("flyway_schema_history", "reservation_lines", "reservations", "stock");
    }

    @Test
    void noForeignKeyLeavesTheDatabase() {
        assertThat(jdbc.queryForList("SELECT constraint_name FROM information_schema.referential_constraints "
                + "WHERE constraint_schema = DATABASE() AND unique_constraint_schema <> constraint_schema",
                String.class)).isEmpty();
    }

    /** A SKU is a value here. Inventory can hold stock for a SKU the catalogue has never heard of. */
    @Test
    void aSkuIsOnlyTextTheCatalogueIsNotAsked() {
        jdbc.update("INSERT INTO stock (sku, on_hand) VALUES ('NOT-IN-THE-CATALOGUE', 1)");
        try {
            assertThat(new Http(port).get("/api/inventory/stock/NOT-IN-THE-CATALOGUE").status()).isEqualTo(200);
        } finally {
            jdbc.update("DELETE FROM stock WHERE sku = 'NOT-IN-THE-CATALOGUE'");
        }
    }

    /**
     * The rule for the whole system, checked on the source: every service has migrations of its own, and no
     * migration names a table in another service's database.
     */
    @Test
    void noMigrationOfAnyServiceNamesAnotherServicesDatabase() throws IOException {
        for (String service : DATABASE_OF.keySet()) {
            Path migrations = Path.of("..", service, "src/main/resources/db/migration");
            assertThat(migrations).as(service + " has its own migrations").isDirectory();
            for (Path migration : list(migrations)) {
                String sql = Files.readString(migration).replaceAll("(?m)--.*$", "").toLowerCase();
                for (String database : DATABASE_OF.values()) {
                    assertThat(sql).as(migration + " reaches into " + database)
                            .doesNotContainPattern("\\b" + database + "\\.[a-z_]+");
                }
            }
        }
    }

    private static List<Path> list(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(file -> file.toString().endsWith(".sql")).sorted().toList();
        }
    }
}
