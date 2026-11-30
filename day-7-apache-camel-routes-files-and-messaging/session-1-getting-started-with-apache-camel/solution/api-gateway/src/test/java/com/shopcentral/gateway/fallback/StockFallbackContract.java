package com.shopcentral.gateway.fallback;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import com.github.tomakehurst.wiremock.http.Fault;
import com.shopcentral.gateway.testing.Services;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * What the circuit breaker and the fallback of the route {@code stock} have to do, for the route of the
 * configuration ({@code StockFallbackTest}, D6-S2 Lab 3) and for the route in Java
 * ({@code StockFallbackInJavaTest}). In tests the breaker stays open for one second (ten in the configuration
 * repository).
 */
abstract class StockFallbackContract {

    static final String INSIDE = "/api/inventory/stock/KURTA-M";

    @LocalServerPort
    int port;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
        Services.reset();
    }

    @Test
    void whileInventoryAnswersTheRouteIsAnOrdinaryRoute() {
        Http.Answer answer = http.get("/api/stock/KURTA-M");

        assertThat(answer.status()).isEqualTo(200);
        assertThat(answer.body().get("answeredBy").asString()).isEqualTo("inventory-service");
        assertThat(answer.header("X-Fallback")).isNull();
        assertThat(breaker()).isEqualTo("CLOSED");
    }

    /** From the first failure on the product page gets an answer it can show, not an error. */
    @Test
    void whenInventoryFailsThePageIsToldThatTheStockIsNotKnown() {
        Services.INVENTORY.stubFor(get(urlEqualTo(INSIDE)).willReturn(aResponse().withStatus(500)));

        Http.Answer answer = http.get("/api/stock/KURTA-M");

        assertThat(answer.status()).isEqualTo(200);
        assertThat(answer.header("X-Fallback")).isEqualTo("stock");
        assertThat(answer.body().get("sku").asString()).isEqualTo("KURTA-M");
        assertThat(answer.body().get("known").asBoolean()).isFalse();
        assertThat(answer.body().get("available").isNull()).isTrue();
    }

    @Test
    void aConnectionThatBreaksIsAFallbackToo() {
        Services.INVENTORY.stubFor(get(urlEqualTo(INSIDE))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThat(http.get("/api/stock/KURTA-M").header("X-Fallback")).isEqualTo("stock");
    }

    /** The whole life of the breaker at the edge: open after failures, no call while open, closed again. */
    @Test
    void afterEnoughFailuresTheBreakerOpensAndInventoryIsLeftAloneUntilItIsWell() {
        Services.INVENTORY.stubFor(get(urlEqualTo(INSIDE)).willReturn(aResponse().withStatus(503)));
        for (int i = 0; i < 4; i++) {
            assertThat(http.get("/api/stock/KURTA-M").header("X-Fallback")).isEqualTo("stock");
        }
        Services.INVENTORY.verify(4, getRequestedFor(urlEqualTo(INSIDE)));
        assertThat(breaker()).isEqualTo("OPEN");

        // Open: the answer is still the fallback, and inventory-service is not asked.
        assertThat(http.get("/api/stock/KURTA-M").header("X-Fallback")).isEqualTo("stock");
        Services.INVENTORY.verify(4, getRequestedFor(urlEqualTo(INSIDE)));

        // inventory-service is well again; after its waiting time the breaker lets two calls try.
        Services.inventoryIsWell();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(breaker()).isEqualTo("HALF_OPEN"));
        assertThat(http.get("/api/stock/KURTA-M").header("X-Fallback")).isNull();
        assertThat(http.get("/api/stock/KURTA-M").header("X-Fallback")).isNull();
        assertThat(breaker()).isEqualTo("CLOSED");
    }

    /** One route has the breaker. The same service by its other route is passed on as it is, error and all. */
    @Test
    void theOtherRouteToTheSameServiceHasNoFallback() {
        Services.INVENTORY.stubFor(get(urlEqualTo(INSIDE)).willReturn(aResponse().withStatus(500)));

        assertThat(http.get(INSIDE).status()).isEqualTo(500);
        assertThat(http.get(INSIDE).header("X-Fallback")).isNull();
    }

    private String breaker() {
        return http.get("/actuator/circuitbreakers").body().get("circuitBreakers").get("stock").get("state")
                .asString();
    }
}
