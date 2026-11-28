package com.shopcentral.order.checkout;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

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
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * D4-S1 Lab 3 · checkout across four services: the order of the calls, what happens when step three fails,
 * a manual compensation. order-service runs for real; the other three are played by WireMock.
 */
@Disabled("enable in Lab 3")
@OrderServiceTest
@ExtendWith(OutputCaptureExtension.class)
class CheckoutAcrossFourServicesTest {

    static final String RELEASE = "/api/inventory/reservations/" + Upstreams.RESERVATION;

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    Http http;
    String email;

    @BeforeEach
    void client() {
        http = new Http(port);
        email = "checkout-" + UUID.randomUUID() + "@example.com";
        Upstreams.reset();
        Upstreams.standardQuote();
    }

    @Test
    void theFourStepsRunInTheDefinedOrder(CapturedOutput output) {
        Http.Answer placed = http.post("/api/orders", order());

        assertThat(placed.status()).isEqualTo(201);
        List<String> steps = output.getOut().lines().filter(line -> line.contains(" step ")).toList();
        assertThat(steps).hasSize(4);
        assertThat(steps.get(0)).contains("step 1/4 catalog");
        assertThat(steps.get(1)).contains("step 2/4 inventory: reservation " + Upstreams.RESERVATION);
        assertThat(steps.get(2)).contains("step 3/4 pricing: 789412 INR to pay");
        assertThat(steps.get(3)).contains("step 4/4 order: " + placed.body().get("orderNumber").asString());
    }

    @Test
    void theStockIsReservedUnderOneReferenceAndTheOrderRemembersTheReservation() {
        Http.Answer placed = http.post("/api/orders", order());

        Upstreams.INVENTORY.verify(1, postRequestedFor(urlEqualTo("/api/inventory/reservations"))
                .withRequestBody(matchingJsonPath("$.reference"))
                .withRequestBody(matchingJsonPath("$.lines[0].sku", com.github.tomakehurst.wiremock.client.WireMock
                        .equalTo("KURTA-M")))
                .withRequestBody(matchingJsonPath("$.lines[0].quantity", com.github.tomakehurst.wiremock.client
                        .WireMock.equalTo("3"))));
        Upstreams.INVENTORY.verify(0, deleteRequestedFor(anyUrl()));
        assertThat(placed.body().get("reservationId").asString()).isEqualTo(Upstreams.RESERVATION);
        assertThat(jdbc.queryForObject("SELECT reservation_id FROM orders WHERE email = ?", String.class, email))
                .isEqualTo(Upstreams.RESERVATION);
    }

    /** Step 1 only reads: a checkout that fails there has changed nothing anywhere. */
    @Test
    void whenStepOneRefusesNothingWasReservedAndNothingIsCompensated() {
        Http.Answer answer = http.post("/api/orders", order().replace("KURTA-M", "NO-SUCH-SKU"));

        assertThat(answer.status()).isEqualTo(404);
        Upstreams.INVENTORY.verify(0, anyRequestedFor(anyUrl()));
        Upstreams.PRICING.verify(0, anyRequestedFor(anyUrl()));
    }

    /** Step 2 refuses: inventory rolled its own transaction back, so again there is nothing to undo. */
    @Test
    void whenThereIsNotEnoughStockTheCheckoutStopsAtStepTwoWith409() {
        Upstreams.INVENTORY.stubFor(post(urlEqualTo("/api/inventory/reservations"))
                .willReturn(Upstreams.problem(409, "Only 2 of KURTA-M available, 3 wanted")));

        Http.Answer answer = http.post("/api/orders", order());

        assertThat(answer.status()).isEqualTo(409);
        assertThat(answer.body().get("detail").asString()).isEqualTo("Only 2 of KURTA-M available, 3 wanted");
        Upstreams.PRICING.verify(0, anyRequestedFor(anyUrl()));
        Upstreams.INVENTORY.verify(0, deleteRequestedFor(anyUrl()));
        assertThat(orders()).isZero();
    }

    /** The injectable failure: one header makes step 3 fail, after step 2 has reserved stock in another service. */
    @Test
    void whenStepThreeFailsTheReservationOfStepTwoIsReleased(CapturedOutput output) {
        Http.Answer answer = http.post("/api/orders", order(), "X-Fail-At-Step", "3");

        assertThat(answer.status()).isEqualTo(502);
        assertThat(answer.body().get("detail").asString()).isEqualTo("Injected failure at step 3 (pricing)");
        Upstreams.INVENTORY.verify(1, postRequestedFor(urlEqualTo("/api/inventory/reservations")));
        Upstreams.INVENTORY.verify(1, deleteRequestedFor(urlEqualTo(RELEASE)));        // the compensation
        Upstreams.PRICING.verify(0, anyRequestedFor(anyUrl()));
        assertThat(orders()).isZero();
        assertThat(attempts()).containsExactly("COMPENSATED");
        assertThat(output.getOut()).contains("compensated, reservation " + Upstreams.RESERVATION + " is released");
    }

    /** The same when pricing-service itself fails: no header, a real 500 from the other side. */
    @Test
    void aRealFailureOfPricingIsCompensatedTheSameWay() {
        Upstreams.PRICING.stubFor(post(urlEqualTo("/api/pricing/quotes")).willReturn(aResponse().withStatus(500)));

        assertThat(http.post("/api/orders", order()).status()).isEqualTo(502);

        Upstreams.INVENTORY.verify(1, deleteRequestedFor(urlEqualTo(RELEASE)));
        assertThat(orders()).isZero();
    }

    /** Step 4 is our own transaction. It rolls back by itself; the reservation in the other service does not. */
    @Test
    void whenStepFourRollsBackTheReservationIsReleasedToo() {
        for (int i = 0; i < 3; i++) {
            assertThat(http.post("/api/orders", order()).status()).isEqualTo(201);
        }
        Upstreams.INVENTORY.resetRequests();

        assertThat(http.post("/api/orders", order()).status()).isEqualTo(409);       // the daily limit of 3

        Upstreams.INVENTORY.verify(1, deleteRequestedFor(urlEqualTo(RELEASE)));
        assertThat(orders()).isEqualTo(3);
        assertThat(attempts()).endsWith("REJECTED", "COMPENSATED");
    }

    /** A compensation is a remote call, and remote calls fail. Then it must not be silent. */
    @Test
    void whenTheCompensationFailsTooTheReservationIsReportedAsStranded(CapturedOutput output) {
        Upstreams.INVENTORY.stubFor(delete(urlEqualTo(RELEASE)).willReturn(aResponse().withStatus(500)));

        Http.Answer answer = http.post("/api/orders", order(), "X-Fail-At-Step", "3");

        assertThat(answer.status()).isEqualTo(502);         // the caller hears of the first failure
        assertThat(attempts()).containsExactly("STRANDED");
        assertThat(http.get("/api/order-attempts").body().get(0).get("detail").asString())
                .isEqualTo("reservation " + Upstreams.RESERVATION + " is still held");
        assertThat(output.getOut()).contains("has to be released by hand");
    }

    @Test
    void aCartCheckoutTakesTheSameFourSteps(CapturedOutput output) {
        Upstreams.quote("INR", 0, new Upstreams.Line("KURTA-M", 3, 149_900));
        String cartId = http.post("/api/carts", "{\"storeKey\": \"in\"}").body().get("id").asString();
        http.put("/api/carts/" + cartId + "/lines/KURTA-M", "{\"quantity\": 3, \"version\": 0}");

        Http.Answer failed = http.post("/api/carts/" + cartId + "/checkout", "{\"email\": \"" + email + "\"}",
                "X-Fail-At-Step", "4");

        assertThat(failed.status()).isEqualTo(502);
        Upstreams.INVENTORY.verify(1, deleteRequestedFor(urlEqualTo(RELEASE)));
        assertThat(http.get("/api/carts/" + cartId).body().get("status").asString()).isEqualTo("OPEN");

        assertThat(http.post("/api/carts/" + cartId + "/checkout", "{\"email\": \"" + email + "\"}").status())
                .isEqualTo(201);
        assertThat(output.getOut()).contains("step 4/4 order");
    }

    private String order() {
        return """
                {"storeKey": "in", "email": "%s",
                 "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}"""
                .formatted(email);
    }

    private int orders() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE email = ?", Integer.class, email);
    }

    private List<String> attempts() {
        return jdbc.queryForList("SELECT outcome FROM order_attempts WHERE email = ? ORDER BY id", String.class,
                email);
    }
}
