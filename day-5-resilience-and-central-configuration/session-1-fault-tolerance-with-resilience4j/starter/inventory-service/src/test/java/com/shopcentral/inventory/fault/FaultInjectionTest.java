package com.shopcentral.inventory.fault;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.UUID;

import com.shopcentral.inventory.testing.InventoryServiceTest;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * D5-S1 Lab 1 · Break it on purpose. {@code /actuator/faults} makes inventory-service slow or failing while it
 * runs; nothing is injected until somebody asks.
 */
@Disabled("enable in Lab 1")
@InventoryServiceTest
class FaultInjectionTest {

    @LocalServerPort
    int port;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
        http.delete("/actuator/faults");
    }

    @AfterEach
    void switchOff() {
        http.delete("/actuator/faults");
    }

    @Test
    void nothingIsInjectedUntilSomebodyAsks() {
        Http.Answer faults = http.get("/actuator/faults");

        assertThat(faults.status()).isEqualTo(200);
        assertThat(faults.body().get("delayMs").asInt()).isZero();
        assertThat(faults.body().get("failureRate").asInt()).isZero();
        assertThat(millis(() -> http.get("/api/inventory/stock/PAN-26"))).isLessThan(300);
    }

    @Test
    void aDelayMakesEveryInventoryRequestSlowAndTheServiceStillLooksHealthy() {
        Http.Answer set = http.post("/actuator/faults", """
                {"delayMs": 400}""");

        assertThat(set.status()).isEqualTo(200);
        assertThat(set.body().get("delayMs").asInt()).isEqualTo(400);
        assertThat(millis(() -> assertThat(http.get("/api/inventory/stock/PAN-26").status()).isEqualTo(200)))
                .isGreaterThanOrEqualTo(400);
        // Actuator is not slowed down: a health check sees nothing wrong with a service nobody can use.
        assertThat(millis(() -> assertThat(http.get("/actuator/health").body().get("status").asString())
                .isEqualTo("UP"))).isLessThan(300);
    }

    @Test
    void anInjectedFailureIsA500InTheErrorContractAndNothingWasDone() {
        int before = available("PAN-26");
        http.post("/actuator/faults", """
                {"failureRate": 100}""");

        Http.Answer failed = http.post("/api/inventory/reservations", reserve("fault-" + UUID.randomUUID()));

        assertThat(failed.status()).isEqualTo(500);
        assertThat(failed.header("Content-Type")).isEqualTo("application/problem+json");
        assertThat(failed.body().get("type").asString()).endsWith("/problems/internal-error");
        assertThat(failed.body().get("requestId").asString()).isNotBlank();
        http.delete("/actuator/faults");
        assertThat(available("PAN-26")).isEqualTo(before);
    }

    @Test
    void limitedToANumberOfRequestsTheSwitchTurnsItselfOff() {
        http.post("/actuator/faults", """
                {"failureRate": 100, "requests": 2}""");

        assertThat(http.get("/api/inventory/stock/PAN-26").status()).isEqualTo(500);
        assertThat(http.get("/api/inventory/stock/PAN-26").status()).isEqualTo(500);
        assertThat(http.get("/api/inventory/stock/PAN-26").status()).isEqualTo(200);
        assertThat(http.get("/actuator/faults").body().get("failureRate").asInt()).isZero();
    }

    /**
     * The fault that makes Lab 3 necessary: the work is done and committed, and the answer comes too late. The
     * caller's timeout says "failed"; the database says "reserved".
     */
    @Test
    void withADelayAfterTheWorkTheCallerGivesUpOnAReservationThatWasMade() throws Exception {
        int before = available("PAN-26");
        String reference = "fault-" + UUID.randomUUID();
        http.post("/actuator/faults", """
                {"delayMs": 800, "delayAt": "after", "requests": 1}""");

        HttpRequest impatient = HttpRequest.newBuilder(URI.create("http://localhost:" + port
                        + "/api/inventory/reservations"))
                .timeout(Duration.ofMillis(300))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(reserve(reference))).build();
        assertThatThrownBy(() -> HttpClient.newHttpClient().send(impatient, HttpResponse.BodyHandlers.ofString()))
                .isInstanceOf(HttpTimeoutException.class);

        Thread.sleep(800);
        assertThat(available("PAN-26")).isEqualTo(before - 1);
        http.delete("/api/inventory/reservations?reference=" + reference);
    }

    @Test
    void aSettingThatMakesNoSenseIsRefused() {
        assertThat(http.post("/actuator/faults", """
                {"failureRate": 150}""").status()).isEqualTo(400);
        assertThat(http.get("/actuator/faults").body().get("failureRate").asInt()).isZero();
    }

    private int available(String sku) {
        return http.get("/api/inventory/stock/" + sku).body().get("available").asInt();
    }

    private static String reserve(String reference) {
        return """
                {"reference": "%s", "lines": [{"sku": "PAN-26", "quantity": 1}]}""".formatted(reference);
    }

    private static long millis(Runnable action) {
        long start = System.nanoTime();
        action.run();
        return (System.nanoTime() - start) / 1_000_000;
    }
}
