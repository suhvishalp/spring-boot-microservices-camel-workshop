package com.shopcentral.boot;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import com.shopcentral.testing.Http;
import com.shopcentral.testing.ShopCentralTest;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * D1-S2 Lab 4 · Spring Initializr and the Maven build: a multi-module project, the web starter and the data
 * starter on MySQL.
 */
@Disabled("enable in Lab 4")
@ShopCentralTest
class WebAndDataStarterTest {

    @LocalServerPort
    int port;
    @Autowired
    ServletWebServerApplicationContext context;
    @Autowired
    DataSource dataSource;
    @Autowired
    JdbcTemplate jdbc;

    @Test
    void theWebStarterBroughtAnEmbeddedTomcat() {
        assertThat(context.getWebServer().getClass().getSimpleName()).isEqualTo("TomcatWebServer");
        assertThat(context.getWebServer().getPort()).isEqualTo(port);
    }

    @Test
    void theRoutesOfThePlainHttpLayerAreServedBySpringMvc() {
        Http http = new Http(port);

        assertThat(http.get("/api/stores").body()).hasSize(2);
        assertThat(http.get("/api/stores").header("Content-Type")).isEqualTo("application/json");
    }

    @Test
    void theDataStarterBroughtAConnectionPoolForTheDriverOnTheClasspath() throws Exception {
        assertThat(dataSource).isInstanceOf(HikariDataSource.class);
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
            assertThat(connection.getMetaData().getDriverName()).contains("MySQL Connector/J");
        }
    }

    @Test
    void aQueryRunsThroughTheAutoConfiguredJdbcTemplate() {
        assertThat(jdbc.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4");
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("catalog");
    }

    @Test
    void theApplicationReportsItsDatabaseAndSeesOneDatabasePerService() {
        var answer = new Http(port).get("/api/system/database");

        assertThat(answer.status()).isEqualTo(200);
        assertThat(answer.body().get("product").asString()).isEqualTo("MySQL");
        assertThat(answer.body().get("version").asString()).startsWith("8.4");
        assertThat(answer.body().get("database").asString()).isEqualTo("catalog");
        assertThat(answer.body().get("visibleDatabases").valueStream().map(node -> node.asString()))
                .containsExactly("catalog", "inventory", "notification", "orders", "pricing");
    }
}
