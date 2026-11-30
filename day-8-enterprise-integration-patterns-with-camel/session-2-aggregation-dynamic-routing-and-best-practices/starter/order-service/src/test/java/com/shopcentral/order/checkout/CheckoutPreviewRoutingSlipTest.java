package com.shopcentral.order.checkout;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.shopcentral.order.checkout.infrastructure.CheckoutPreviewRoutes;
import com.shopcentral.order.testing.Checkouts;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.testing.Http;
import org.apache.camel.CamelContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * D8-S2 Lab 2 · The routing slip on the checkout flow. {@code POST /api/checkout/preview}: the steps a preview
 * goes through are a list of endpoints, fixed before the first step, from configuration, per store. The flow
 * stands beside {@code CheckoutFlow}; the tests of the real checkout ({@code CheckoutAcrossFourServicesTest},
 * {@code GracefulDegradationTest}, {@code RetryTest}) did not change.
 */
@Disabled("enable in Lab 2")
@OrderServiceTest
@ExtendWith(OutputCaptureExtension.class)
class CheckoutPreviewRoutingSlipTest {

    @LocalServerPort
    int port;
    @Autowired
    CamelContext camel;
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
    void aPreviewVisitsTheStepsOfItsSlipInOrderAndAnswersWithThePrice(CapturedOutput output) {
        Http.Answer preview = http.post("/api/checkout/preview", Checkouts.order(email));

        assertThat(preview.status()).isEqualTo(200);
        assertThat(steps(preview)).containsExactly("store", "catalog", "pricing");
        assertThat(preview.body().get("orderable").asBoolean()).isTrue();
        assertThat(preview.body().get("currencyCode").asString()).isEqualTo("INR");
        assertThat(preview.body().get("total").get("centAmount").asLong()).isEqualTo(789_412);
        assertThat(preview.body().get("lines")).hasSize(2);
        assertThat(output.getOut()).contains("Preview for store in: the slip is direct:preview-store,"
                + "direct:preview-catalog,direct:preview-pricing");
    }

    /** The slip comes from configuration: the UK store's list has one step more. */
    @Test
    void anotherStoreHasAnotherSlip() {
        Upstreams.quote("GBP", 0, new Upstreams.Line("BOOK-JAVA-PB", 1, 2_499));

        Http.Answer preview = http.post("/api/checkout/preview", """
                {"storeKey": "uk", "email": "%s", "lines": [{"sku": "BOOK-JAVA-PB", "quantity": 1}]}"""
                .formatted(email));

        assertThat(steps(preview)).containsExactly("store", "catalog", "limit", "pricing");
        assertThat(preview.body().get("notes").toString()).contains("3 more order(s) today for " + email);
        assertThat(preview.body().get("total").get("currencyCode").asString()).isEqualTo("GBP");
    }

    /**
     * A slip is written before the trip: it cannot change its mind. The second step finds that the order would
     * not be taken; the third is visited all the same, and has nothing left to do.
     */
    @Test
    void aSlipVisitsEveryStepEvenWhenAnEarlyOneAlreadyKnowsTheAnswer() {
        Http.Answer preview = http.post("/api/checkout/preview", """
                {"storeKey": "in", "lines": [{"sku": "RAINCOAT-M", "quantity": 1}]}""");

        assertThat(preview.status()).isEqualTo(200);
        assertThat(preview.body().get("orderable").asBoolean()).isFalse();
        assertThat(preview.body().get("notes").toString()).contains("'Rain Jacket, Size M' is not on sale");
        assertThat(steps(preview)).containsExactly("store", "catalog", "pricing");
        Upstreams.PRICING.verify(0, anyRequestedFor(anyUrl()));
    }

    /** Why this flow can be a routing slip: it has no side effect, so there is nothing to undo. */
    @Test
    void aPreviewReservesNothingAndStoresNothing() {
        Integer before = jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class);

        http.post("/api/checkout/preview", Checkouts.order(email));

        Upstreams.INVENTORY.verify(0, anyRequestedFor(anyUrl()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class)).isEqualTo(before);
        assertThat(Checkouts.outcomes(http, email)).isEmpty();
    }

    /** A service that cannot be asked is an error, in the error contract: the route's exception, unwrapped. */
    @Test
    void whenAStepsServiceFailsTheAnswerIsAProblemDocument() {
        Upstreams.PRICING.stubFor(post(urlEqualTo("/api/pricing/quotes")).willReturn(aResponse().withStatus(500)));

        Http.Answer preview = http.post("/api/checkout/preview", Checkouts.order(email));

        assertThat(preview.status()).isEqualTo(502);
        assertThat(preview.header("Content-Type")).isEqualTo("application/problem+json");
    }

    @Test
    void theStepsAreRoutesOfTheirOwnBesideTheCheckout() {
        assertThat(camel.getRoute("checkout-preview").getEndpoint().getEndpointUri())
                .isEqualTo("direct://checkout-preview");
        assertThat(camel.getRoutes()).extracting(route -> route.getRouteId()).contains("preview-store",
                "preview-catalog", "preview-limit", "preview-pricing", "preview-refused");
        assertThat(CheckoutPreviewRoutes.SLIP).isEqualTo("direct:checkout-preview");
    }

    private static List<String> steps(Http.Answer preview) {
        return preview.body().get("steps").valueStream().map(JsonNode::asString).toList();
    }
}
