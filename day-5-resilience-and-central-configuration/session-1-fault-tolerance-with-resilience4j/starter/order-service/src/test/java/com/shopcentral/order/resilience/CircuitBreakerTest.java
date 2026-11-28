package com.shopcentral.order.resilience;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import com.shopcentral.order.checkout.application.CheckoutProperties;
import com.shopcentral.order.checkout.application.CheckoutProperties.WhenInventoryIsUnavailable;
import com.shopcentral.order.testing.Checkouts;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * D5-S1 Lab 4 · The circuit breaker pattern and fallbacks with Resilience4j, watched in Actuator. The breaker
 * "inventory" stands in front of the reservation. In these tests the checkout <em>refuses</em> when inventory
 * cannot be asked, so that what the breaker itself does is visible; taking the order anyway is Lab 5.
 *
 * <p>In tests the breaker stays open for one second (ten in {@code application.yml}).
 */
@Disabled("enable in Lab 4")
@OrderServiceTest
@ExtendWith(OutputCaptureExtension.class)
class CircuitBreakerTest {

    static final String RESERVATIONS = "/api/inventory/reservations";

    @LocalServerPort
    int port;
    @Autowired
    CheckoutProperties checkout;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
        Upstreams.reset();
        Upstreams.standardQuote();
        checkout.setWhenInventoryIsUnavailable(WhenInventoryIsUnavailable.REFUSE);
    }

    /** The whole life of a breaker, in the order a participant watches it in the lab. */
    @Test
    void theBreakerOpensAfterFailuresFailsFastHalfOpensAndClosesAgain(CapturedOutput output) {
        assertThat(stateInHealth()).isEqualTo("CLOSED");

        // inventory-service fails. Four checkouts fail slowly: each one tries three times.
        Upstreams.INVENTORY.stubFor(post(urlEqualTo(RESERVATIONS)).willReturn(aResponse().withStatus(500)));
        for (int i = 0; i < 4; i++) {
            assertThat(placeOrder().status()).isEqualTo(502);
        }
        Upstreams.INVENTORY.verify(12, postRequestedFor(urlEqualTo(RESERVATIONS)));

        // Four failures of four calls: OPEN. The next checkout is answered without asking inventory at all.
        assertThat(stateInHealth()).isEqualTo("OPEN");
        Http.Answer refused = placeOrder();
        assertThat(refused.status()).isEqualTo(503);
        assertThat(refused.header("Retry-After")).isEqualTo("1");
        assertThat(refused.header("Content-Type")).isEqualTo("application/problem+json");
        assertThat(refused.body().get("type").asString()).endsWith("/problems/upstream-failure");
        assertThat(refused.body().get("service").asString()).isEqualTo("inventory-service");
        assertThat(refused.body().get("detail").asString())
                .isEqualTo("inventory-service is not available at the moment");
        Upstreams.INVENTORY.verify(12, postRequestedFor(urlEqualTo(RESERVATIONS)));
        assertThat(http.get("/actuator/circuitbreakers").body().get("circuitBreakers").get("inventory")
                .get("state").asString()).isEqualTo("OPEN");

        // inventory-service recovers. Nobody tells the breaker; after its waiting time it lets a few calls try.
        Upstreams.inventoryIsWell();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(
                () -> assertThat(stateInHealth()).isEqualTo("HALF_OPEN"));

        // Two trial calls succeed: CLOSED.
        assertThat(placeOrder().status()).isEqualTo(201);
        assertThat(placeOrder().status()).isEqualTo(201);
        assertThat(stateInHealth()).isEqualTo("CLOSED");

        assertThat(output.getOut())
                .contains("circuit breaker 'inventory': CLOSED -> OPEN")
                .contains("circuit breaker 'inventory' is open: call not made")
                .contains("circuit breaker 'inventory': OPEN -> HALF_OPEN")
                .contains("circuit breaker 'inventory': HALF_OPEN -> CLOSED");
        assertThat(http.get("/actuator/circuitbreakerevents/inventory").body().get("circuitBreakerEvents")
                .toString()).contains("STATE_TRANSITION").contains("NOT_PERMITTED");
    }

    @Test
    void aFailedTrialCallOpensTheBreakerAgain() {
        Upstreams.INVENTORY.stubFor(post(urlEqualTo(RESERVATIONS)).willReturn(aResponse().withStatus(500)));
        for (int i = 0; i < 4; i++) {
            placeOrder();
        }
        await().atMost(Duration.ofSeconds(5)).untilAsserted(
                () -> assertThat(stateInHealth()).isEqualTo("HALF_OPEN"));

        assertThat(placeOrder().status()).isEqualTo(502);
        assertThat(placeOrder().status()).isEqualTo(502);

        assertThat(stateInHealth()).isEqualTo("OPEN");
        assertThat(placeOrder().status()).isEqualTo(503);
    }

    /** "Not enough stock" is an answer. A sold-out product must not cut the shop off from its inventory. */
    @Test
    void anAnswerTheShopperWillNotLikeIsNotAFailureOfTheService() {
        Upstreams.INVENTORY.stubFor(post(urlEqualTo(RESERVATIONS))
                .willReturn(Upstreams.problem(409, "Only 2 of KURTA-M available, 3 wanted")));

        for (int i = 0; i < 8; i++) {
            assertThat(placeOrder().status()).isEqualTo(409);
        }

        assertThat(stateInHealth()).isEqualTo("CLOSED");
        Upstreams.INVENTORY.verify(8, postRequestedFor(urlEqualTo(RESERVATIONS)));
    }

    /** An open breaker is not an unhealthy order-service: it is order-service coping. Health stays UP. */
    @Test
    void anOpenBreakerIsVisibleInHealthWithoutTakingTheServiceDown() {
        Upstreams.INVENTORY.stubFor(post(urlEqualTo(RESERVATIONS)).willReturn(aResponse().withStatus(500)));
        for (int i = 0; i < 4; i++) {
            placeOrder();
        }

        Http.Answer health = http.get("/actuator/health");

        assertThat(health.status()).isEqualTo(200);
        assertThat(health.body().get("status").asString()).isEqualTo("UP");
        assertThat(health.body().get("components").get("circuitBreakers").get("details").get("inventory")
                .get("details").get("failureRate").asString()).isEqualTo("100.0%");
    }

    private Http.Answer placeOrder() {
        return http.post("/api/orders", Checkouts.order(Checkouts.newEmail()));
    }

    private String stateInHealth() {
        return http.get("/actuator/health").body().get("components").get("circuitBreakers").get("details")
                .get("inventory").get("details").get("state").asString();
    }
}
