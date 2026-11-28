package com.shopcentral.order.resilience;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.shopcentral.order.checkout.application.CheckoutProperties;
import com.shopcentral.order.checkout.application.CheckoutProperties.WhenInventoryIsUnavailable;
import com.shopcentral.order.testing.Checkouts;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.testing.Http;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * D5-S1 Lab 5 · Checkout degrades gracefully. With {@code shopcentral.checkout.when-inventory-is-unavailable:
 * accept} (the setting of {@code application.yml}) a shopper is not turned away because inventory-service is
 * down: the order is taken without a reservation and says so.
 *
 * <p>What the shopper sees: {@code 201}, an order number, and {@code "status": "AWAITING_STOCK"} in the place
 * of {@code "PLACED"}. What they do not see: a 500, a 503, or a spinner for six seconds.
 */
@Disabled("enable in Lab 5")
@OrderServiceTest
@ExtendWith(OutputCaptureExtension.class)
class GracefulDegradationTest {

    static final String RESERVATIONS = "/api/inventory/reservations";

    @LocalServerPort
    int port;
    @Autowired
    CheckoutProperties checkout;
    @Autowired
    CircuitBreakerRegistry breakers;
    @Autowired
    JdbcTemplate jdbc;
    Http http;
    String email;

    @BeforeEach
    void client() {
        http = new Http(port);
        email = Checkouts.newEmail();
        Upstreams.reset();
        Upstreams.standardQuote();
    }

    @Test
    void withInventoryDownTheOrderIsTakenWithoutAReservationAndSaysSo(CapturedOutput output) {
        Upstreams.INVENTORY.stubFor(post(urlEqualTo(RESERVATIONS)).willReturn(aResponse().withStatus(503)));

        Http.Answer placed = http.post("/api/orders", Checkouts.order(email));

        assertThat(placed.status()).isEqualTo(201);
        assertThat(placed.body().get("status").asString()).isEqualTo("AWAITING_STOCK");
        assertThat(placed.body().get("reservationId").isNull()).isTrue();
        assertThat(placed.body().get("total").get("centAmount").asLong()).isEqualTo(789_412);
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE email = ?", String.class, email))
                .isEqualTo("AWAITING_STOCK");
        assertThat(Checkouts.outcomes(http, email)).containsExactly("PLACED", "DEGRADED");
        assertThat(output.getOut()).contains("step 2/4 inventory: NOT AVAILABLE (inventory-service could not be "
                + "reached), the order goes on without a reservation");
    }

    /** With the breaker open nothing is asked and nothing is waited for: the degraded order is as fast as a normal one. */
    @Test
    void withTheBreakerOpenTheOrderIsTakenAtOnceAndInventoryIsLeftAlone() {
        breakers.circuitBreaker("inventory").transitionToOpenState();

        long started = System.nanoTime();
        Http.Answer placed = http.post("/api/orders", Checkouts.order(email));
        long millis = (System.nanoTime() - started) / 1_000_000;

        assertThat(placed.status()).isEqualTo(201);
        assertThat(placed.body().get("status").asString()).isEqualTo("AWAITING_STOCK");
        assertThat(millis).isLessThan(1000);
        Upstreams.INVENTORY.verify(0, anyRequestedFor(anyUrl()));
    }

    /** The request was sent and not answered: the order is taken, and whatever may be held is given back. */
    @Test
    void afterAReservationWithoutAnAnswerTheOrderIsTakenAndTheKeyIsReleased() {
        Upstreams.INVENTORY.stubFor(post(urlEqualTo(RESERVATIONS))
                .willReturn(Upstreams.json("{}").withFixedDelay(1500)));

        Http.Answer placed = http.post("/api/orders", Checkouts.order(email));

        assertThat(placed.status()).isEqualTo(201);
        assertThat(placed.body().get("status").asString()).isEqualTo("AWAITING_STOCK");
        Upstreams.INVENTORY.verify(1, deleteRequestedFor(urlPathEqualTo(RESERVATIONS)));
    }

    /** ... and when even that fails, the audit trail says that stock may be stranded, and under which name. */
    @Test
    void whenTheReleaseByKeyFailsTooTheAuditTrailSaysStockMayBeStranded(CapturedOutput output) {
        Upstreams.INVENTORY.stubFor(post(urlEqualTo(RESERVATIONS))
                .willReturn(Upstreams.json("{}").withFixedDelay(1500)));
        Upstreams.INVENTORY.stubFor(delete(urlPathEqualTo(RESERVATIONS)).willReturn(aResponse().withStatus(500)));

        Http.Answer placed = http.post("/api/orders", Checkouts.order(email));

        assertThat(placed.status()).isEqualTo(201);
        assertThat(Checkouts.outcomes(http, email)).containsExactly("PLACED", "DEGRADED", "STRANDED");
        assertThat(output.getOut()).contains("stock may still be held under reference");
    }

    /** Degrading is for "could not ask". "Asked, and there is not enough" is still a refusal. */
    @Test
    void notEnoughStockIsStillARefusal() {
        Upstreams.INVENTORY.stubFor(post(urlEqualTo(RESERVATIONS))
                .willReturn(Upstreams.problem(409, "Only 2 of KURTA-M available, 3 wanted")));

        assertThat(http.post("/api/orders", Checkouts.order(email)).status()).isEqualTo(409);
        assertThat(Checkouts.outcomes(http, email)).isEmpty();
    }

    /** The other choice, one property away: nothing is sold that may not be there. */
    @Test
    void whenTheSettingSaysRefuseTheShopperGetsA503AndNoOrderExists() {
        checkout.setWhenInventoryIsUnavailable(WhenInventoryIsUnavailable.REFUSE);
        Upstreams.INVENTORY.stubFor(post(urlEqualTo(RESERVATIONS)).willReturn(aResponse().withStatus(503)));

        Http.Answer answer = http.post("/api/orders", Checkouts.order(email));

        assertThat(answer.status()).isEqualTo(503);
        assertThat(answer.body().get("service").asString()).isEqualTo("inventory-service");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE email = ?", Integer.class, email))
                .isZero();
    }
}
