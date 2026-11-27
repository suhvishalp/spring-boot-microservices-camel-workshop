package com.shopcentral.actuator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shopcentral.shared.infrastructure.ServiceDatabaseHealthIndicator;
import com.shopcentral.testing.Http;
import com.shopcentral.testing.ShopCentralTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/** D3-S1 Lab 4 · customising Actuator: a health indicator and an endpoint of our own. */
@Disabled("enable in Lab 4")
@ShopCentralTest
class CustomActuatorTest {

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
    }

    @Test
    void theIndicatorIsAComponentOfHealthNamedAfterItsBean() {
        JsonNode component = http.get("/actuator/health").body().get("components").get("serviceDatabase");

        assertThat(component.get("status").asString()).isEqualTo("UP");
        assertThat(component.get("details").get("database").asString()).isEqualTo("catalog");
        assertThat(component.get("details").get("version").asString()).startsWith("8.4");
        assertThat(component.get("details").get("schemaVersion").asString()).isEqualTo("3");
        assertThat(component.get("details").get("visibleDatabases").valueStream().map(JsonNode::asString))
                .containsExactly("catalog", "inventory", "notification", "orders", "pricing");
    }

    @Test
    void itHasAnAddressOfItsOwnAndReplacesTheRouteOfDayOne() {
        assertThat(http.get("/actuator/health/serviceDatabase").body().get("status").asString()).isEqualTo("UP");
        assertThat(http.get("/api/system/database").status()).isEqualTo(404);
    }

    @Test
    void connectedToAnotherDatabaseItIsDown() {
        Health health = new ServiceDatabaseHealthIndicator(jdbc, "orders").health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsEntry("database", "catalog").containsEntry("expectedDatabase", "orders");
    }

    @Test
    void anIndicatorNeverThrowsItReportsDown() {
        JdbcTemplate broken = mock(JdbcTemplate.class);
        when(broken.queryForObject(anyString(), eq(String.class)))
                .thenThrow(new DataAccessResourceFailureException("Connection refused"));

        Health health = new ServiceDatabaseHealthIndicator(broken, "catalog").health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails().get("error").toString()).contains("Connection refused");
    }

    @Test
    void theEndpointOfOurOwnIsServedUnderActuator() {
        Http.Answer catalog = http.get("/actuator/catalog");

        assertThat(catalog.status()).isEqualTo(200);
        assertThat(catalog.body().get("categories").asInt()).isEqualTo(8);
        assertThat(catalog.body().get("productsByStatus").get("PUBLISHED").asInt()).isGreaterThanOrEqualTo(9);
        assertThat(catalog.body().get("productsByStatus").has("ARCHIVED")).isTrue();
    }

    @Test
    void aSelectorIsAPathSegment() {
        Http.Answer drafts = http.get("/actuator/catalog/DRAFT");

        assertThat(drafts.body().get("status").asString()).isEqualTo("DRAFT");
        assertThat(drafts.body().get("products").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(http.get("/actuator/catalog/NO_SUCH_STATUS").status()).isEqualTo(400);
    }
}
