package com.shopcentral.order.resilience;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.shopcentral.order.checkout.application.CheckoutProperties;
import com.shopcentral.order.checkout.application.CheckoutProperties.WhenInventoryIsUnavailable;
import com.shopcentral.order.testing.Checkouts;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.shared.domain.UpstreamException;
import com.shopcentral.testing.Http;
import io.github.resilience4j.core.functions.Either;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.json.JsonMapper;

/**
 * D5-S1 Lab 3 · Retries with backoff and jitter; idempotency keys so a retried POST is safe. The catalogue's
 * GETs are retried because a GET is safe; the reservation is a POST and is retried because its
 * {@code reference} makes it safe.
 */
@Disabled("enable in Lab 3")
@OrderServiceTest
@ExtendWith(OutputCaptureExtension.class)
class RetryTest {

    static final String RESERVATIONS = "/api/inventory/reservations";

    @LocalServerPort
    int port;
    @Autowired
    RetryRegistry retries;
    @Autowired
    CheckoutProperties checkout;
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
    void aCatalogueThatFailsTwiceIsAskedAThirdTimeAndTheShopperNoticesNothing(CapturedOutput output) {
        Upstreams.CATALOG.stubFor(get(urlEqualTo("/api/stores/in")).inScenario("flaky")
                .whenScenarioStateIs(Scenario.STARTED).willReturn(aResponse().withStatus(503))
                .willSetStateTo("failed once"));
        Upstreams.CATALOG.stubFor(get(urlEqualTo("/api/stores/in")).inScenario("flaky")
                .whenScenarioStateIs("failed once").willReturn(aResponse().withStatus(500))
                .willSetStateTo("failed twice"));
        Upstreams.CATALOG.stubFor(get(urlEqualTo("/api/stores/in")).inScenario("flaky")
                .whenScenarioStateIs("failed twice").willReturn(Upstreams.json("""
                        {"key": "in", "name": "ShopCentral in", "countryCode": "IN", "currencyCode": "INR"}""")));

        Http.Answer placed = http.post("/api/orders", Checkouts.order(email));

        assertThat(placed.status()).isEqualTo(201);
        Upstreams.CATALOG.verify(3, getRequestedFor(urlEqualTo("/api/stores/in")));
        assertThat(output.getOut()).contains("retry 'catalog': attempt 1 failed (catalog-service could not be reached)")
                .contains("retry 'catalog': attempt 2 failed (catalog-service answered with status 500)");
    }

    @Test
    void afterThreeAttemptsTheRetryGivesUpWithTheLastFailure() {
        Upstreams.CATALOG.stubFor(get(urlEqualTo("/api/stores/in")).willReturn(aResponse().withStatus(500)));

        Http.Answer answer = http.post("/api/orders", Checkouts.order(email));

        assertThat(answer.status()).isEqualTo(502);
        Upstreams.CATALOG.verify(3, getRequestedFor(urlEqualTo("/api/stores/in")));
    }

    /** The same question would get the same answer: an unknown SKU is asked for once. */
    @Test
    void anAnswerThatWillNotChangeIsNotRetried() {
        Http.Answer answer = http.post("/api/orders", """
                {"storeKey": "in", "email": "%s", "lines": [{"sku": "NO-SUCH-SKU", "quantity": 1}]}"""
                .formatted(email));

        assertThat(answer.status()).isEqualTo(404);
        Upstreams.CATALOG.verify(1, getRequestedFor(urlEqualTo("/api/variants/NO-SUCH-SKU")));
    }

    /**
     * Backoff: the wait before the third attempt is about twice the wait before the second. Jitter: "about",
     * because each wait is spread at random around its value (here 20 ms and 40 ms, each by half).
     */
    @Test
    void theWaitsGrowFromAttemptToAttemptAndAreSpreadAtRandom() {
        RetryConfig config = retries.retry("catalog").getRetryConfig();
        Either<Throwable, Object> failure = Either.left(UpstreamException.unreachable("catalog-service", null));
        Set<Long> firstWaits = new HashSet<>();
        Set<Long> secondWaits = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            firstWaits.add(config.getIntervalBiFunction().apply(1, failure));
            secondWaits.add(config.getIntervalBiFunction().apply(2, failure));
        }

        assertThat(config.getMaxAttempts()).isEqualTo(3);
        assertThat(firstWaits).allMatch(wait -> wait >= 10 && wait <= 30).hasSizeGreaterThan(5);
        assertThat(secondWaits).allMatch(wait -> wait >= 20 && wait <= 60).hasSizeGreaterThan(5);
    }

    /**
     * The first reservation request gets no answer in time (it may well have reserved). The retry sends the
     * same reference, and inventory-service answers with the one reservation there is.
     */
    @Test
    void aReservationThatTimedOutIsAskedForAgainUnderTheSameKey() throws Exception {
        Upstreams.INVENTORY.stubFor(post(urlEqualTo(RESERVATIONS)).inScenario("lost answer")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(reservation(201).withFixedDelay(1500)).willSetStateTo("reserved"));
        Upstreams.INVENTORY.stubFor(post(urlEqualTo(RESERVATIONS)).inScenario("lost answer")
                .whenScenarioStateIs("reserved").willReturn(reservation(200)));

        Http.Answer placed = http.post("/api/orders", Checkouts.order(email));

        assertThat(placed.status()).isEqualTo(201);
        assertThat(placed.body().get("status").asString()).isEqualTo("PLACED");
        assertThat(placed.body().get("reservationId").asString()).isEqualTo(Upstreams.RESERVATION);
        List<LoggedRequest> sent = Upstreams.INVENTORY.findAll(postRequestedFor(urlEqualTo(RESERVATIONS)));
        assertThat(sent).hasSize(2);
        JsonMapper json = JsonMapper.builder().build();
        assertThat(json.readTree(sent.get(0).getBodyAsString()).get("reference").asString())
                .isEqualTo(json.readTree(sent.get(1).getBodyAsString()).get("reference").asString());
        Upstreams.INVENTORY.verify(0, deleteRequestedFor(urlPathEqualTo(RESERVATIONS)));
    }

    /**
     * No attempt gets an answer. The checkout has no reservation id, but it has the key: it tells
     * inventory-service to release whatever is held under it. (Refusing instead of taking the order is the
     * setting of this test; Lab 5 is about the other choice.)
     */
    @Test
    void whenNoAttemptGetsAnAnswerTheCheckoutReleasesByTheKey(CapturedOutput output) throws Exception {
        checkout.setWhenInventoryIsUnavailable(WhenInventoryIsUnavailable.REFUSE);
        Upstreams.INVENTORY.stubFor(post(urlEqualTo(RESERVATIONS)).willReturn(reservation(201).withFixedDelay(1500)));

        Http.Answer answer = http.post("/api/orders", Checkouts.order(email));

        assertThat(answer.status()).isEqualTo(504);
        List<LoggedRequest> sent = Upstreams.INVENTORY.findAll(postRequestedFor(urlEqualTo(RESERVATIONS)));
        assertThat(sent).hasSize(3);
        String reference = JsonMapper.builder().build().readTree(sent.get(0).getBodyAsString()).get("reference")
                .asString();
        Upstreams.INVENTORY.verify(1, deleteRequestedFor(urlPathEqualTo(RESERVATIONS))
                .withQueryParam("reference", equalTo(reference)));
        assertThat(output.getOut()).contains("whatever was held under the reference is released");
        assertThat(Checkouts.outcomes(http, email)).doesNotContain("STRANDED", "PLACED");
    }

    @Test
    void theRetriesAndWhatTheyDidAreInActuator() {
        Upstreams.CATALOG.stubFor(get(urlEqualTo("/api/stores/in")).willReturn(aResponse().withStatus(500)));
        http.post("/api/orders", Checkouts.order(email));

        assertThat(http.get("/actuator/retries").body().get("retries").toString())
                .contains("catalog").contains("inventory");
        assertThat(http.get("/actuator/retryevents/catalog").body().get("retryEvents").toString())
                .contains("\"type\":\"RETRY\"").contains("\"type\":\"ERROR\"");
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder reservation(int status) {
        return Upstreams.json("""
                {"id": "%s", "reference": "a-checkout", "status": "HELD", "lines": []}"""
                .formatted(Upstreams.RESERVATION)).withStatus(status);
    }
}
