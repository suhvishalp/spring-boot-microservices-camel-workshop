package com.shopcentral.testing;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * The tests' own MySQL 8.4: one container per test run of a module, set up by the same script as
 * {@code compose.yaml}, so the five databases exist and the tests of a service connect to the one it owns.
 */
public final class MySql {

    private static final Map<String, MySQLContainer> CONTAINERS = new ConcurrentHashMap<>();

    private MySql() {
    }

    /** The container, connected to this database. Asked again, the same container. */
    public static MySQLContainer forDatabase(String database) {
        return CONTAINERS.computeIfAbsent(database, name -> new MySQLContainer("mysql:8.4")
                .withDatabaseName(name)
                .withUsername("shopcentral")
                .withPassword("shopcentral")
                // Tests run in the module's folder; the script is one level up, at the root of the build.
                .withCopyFileToContainer(MountableFile.forHostPath("../docker/mysql/01-databases.sql"),
                        "/docker-entrypoint-initdb.d/01-databases.sql"));
    }
}
