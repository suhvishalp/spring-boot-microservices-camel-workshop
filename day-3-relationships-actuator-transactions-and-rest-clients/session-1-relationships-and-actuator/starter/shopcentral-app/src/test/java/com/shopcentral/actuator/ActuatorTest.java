package com.shopcentral.actuator;

import static org.assertj.core.api.Assertions.assertThat;

import com.shopcentral.testing.Http;
import com.shopcentral.testing.ShopCentralTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/** D3-S1 Lab 3 · Actuator: exposing and configuring endpoints, health groups, {@code info}. */
@ShopCentralTest
class ActuatorTest {

    @LocalServerPort
    int port;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
    }

    @Disabled("enable in Lab 4")
    @Test
    void theIndexListsExactlyTheEndpointsThatAreExposed() {
        Http.Answer index = http.get("/actuator");

        assertThat(index.status()).isEqualTo(200);
        assertThat(index.body().get("_links").propertyNames())
                .contains("health", "info", "metrics", "loggers", "mappings", "catalog")
                .doesNotContain("env", "beans", "shutdown", "heapdump");
    }

    @Disabled("enable in Lab 3")
    @Test
    void anEndpointThatIsNotExposedIsNotThere() {
        assertThat(http.get("/actuator/env").status()).isEqualTo(404);
        assertThat(http.get("/actuator/beans").status()).isEqualTo(404);
    }

    @Disabled("enable in Lab 3")
    @Test
    void healthIsUpAndShowsItsComponentsBecauseShowDetailsSaysSo() {
        Http.Answer health = http.get("/actuator/health");

        assertThat(health.status()).isEqualTo(200);
        assertThat(health.body().get("status").asString()).isEqualTo("UP");
        assertThat(health.body().get("components").propertyNames()).contains("db", "diskSpace", "ping");
        assertThat(health.body().get("components").get("db").get("details").get("database").asString())
                .isEqualTo("MySQL");
    }

    @Disabled("enable in Lab 4")
    @Test
    void livenessAndReadinessAreTwoGroupsWithTwoDifferentQuestions() {
        Http.Answer liveness = http.get("/actuator/health/liveness");
        Http.Answer readiness = http.get("/actuator/health/readiness");

        assertThat(liveness.body().get("status").asString()).isEqualTo("UP");
        // The liveness group is Boot's own and is not configured in application.yml: it answers with the status
        // alone. The readiness group is configured there, and shows what it is made of.
        assertThat(liveness.body().has("components")).isFalse();
        assertThat(readiness.body().get("status").asString()).isEqualTo("UP");
        assertThat(readiness.body().get("components").propertyNames())
                .containsExactlyInAnyOrder("readinessState", "db", "serviceDatabase");
    }

    @Disabled("enable in Lab 4")
    @Test
    void aGroupOfOurOwnCollectsWhatBelongsTogether() {
        Http.Answer storage = http.get("/actuator/health/storage");

        assertThat(storage.status()).isEqualTo(200);
        assertThat(storage.body().get("components").propertyNames())
                .containsExactlyInAnyOrder("db", "serviceDatabase", "diskSpace");
    }

    @Disabled("enable in Lab 3")
    @Test
    void infoShowsWhatTheContributorsThatAreSwitchedOnKnow() {
        Http.Answer info = http.get("/actuator/info");

        assertThat(info.body().get("app").get("name").asString()).isEqualTo("ShopCentral");
        assertThat(info.body().get("java").get("version").asString()).isNotBlank();
        assertThat(info.body().get("os").get("name").asString()).isNotBlank();
    }

    @Disabled("enable in Lab 3")
    @Test
    void theLogLevelOfOnePackageCanBeReadAndChangedWhileTheApplicationRuns() {
        String logger = "/actuator/loggers/com.shopcentral.catalog";
        try {
            assertThat(http.post(logger, """
                    {"configuredLevel": "DEBUG"}""").status()).isEqualTo(204);
            assertThat(http.get(logger).body().get("effectiveLevel").asString()).isEqualTo("DEBUG");
        } finally {
            http.post(logger, """
                    {"configuredLevel": null}""");
        }
        assertThat(http.get(logger).body().get("effectiveLevel").asString()).isEqualTo("INFO");
    }
}
