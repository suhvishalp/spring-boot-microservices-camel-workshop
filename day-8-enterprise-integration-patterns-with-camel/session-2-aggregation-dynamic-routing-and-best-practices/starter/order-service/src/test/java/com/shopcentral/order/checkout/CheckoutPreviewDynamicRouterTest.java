package com.shopcentral.order.checkout;

import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.shopcentral.order.checkout.application.CheckoutPreviewProperties;
import com.shopcentral.order.checkout.domain.CheckoutPreview;
import com.shopcentral.order.checkout.infrastructure.PreviewNavigator;
import com.shopcentral.order.testing.Checkouts;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.shared.domain.Money;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * D8-S2 Lab 3 · Dynamic routing. {@code POST /api/checkout/preview/adaptive}: the same steps as the routing
 * slip's, but where to go next is asked after every step, with what that step found.
 */
@Disabled("enable in Lab 3")
@OrderServiceTest
class CheckoutPreviewDynamicRouterTest {

    @LocalServerPort
    int port;
    Http http;
    String email;

    @BeforeEach
    void client() {
        http = new Http(port);
        email = Checkouts.newEmail();
        Upstreams.reset();
        Upstreams.standardQuote();
    }

    /** The navigator as a plain object: after each step it is asked again, and null ends the trip. */
    @Test
    void theNavigatorAnswersWithTheNextEndpointUntilThereIsNone() {
        PreviewNavigator navigator = new PreviewNavigator(new CheckoutPreviewProperties(
                List.of("store", "catalog", "pricing"), java.util.Map.of(), 500_000));
        CheckoutPreview preview = CheckoutPreview.of("in", null, List.of(new CheckoutPreview.Item("KURTA-M", 1)));

        assertThat(navigator.next(preview)).isEqualTo("direct:preview-store");
        assertThat(navigator.next(preview.after("store"))).isEqualTo("direct:preview-catalog");
        assertThat(navigator.next(preview.after("store").after("catalog"))).isEqualTo("direct:preview-pricing");
        assertThat(navigator.next(preview.after("store").after("catalog").after("pricing")
                .withLines(List.of(), Money.of("INR", 149_900)))).isNull();
        // A refusal sends it to one last step, and then nowhere.
        assertThat(navigator.next(preview.after("store").refused("no"))).isEqualTo("direct:preview-refused");
        assertThat(navigator.next(preview.after("store").refused("no").after("refused"))).isNull();
    }

    @Test
    void aSmallOrderTakesThreeSteps() {
        Upstreams.quote("INR", 0, new Upstreams.Line("KURTA-M", 1, 149_900));

        Http.Answer preview = http.post("/api/checkout/preview/adaptive", """
                {"storeKey": "in", "email": "%s", "lines": [{"sku": "KURTA-M", "quantity": 1}]}""".formatted(email));

        assertThat(steps(preview)).containsExactly("store", "catalog", "pricing");
        assertThat(preview.body().get("orderable").asBoolean()).isTrue();
    }

    /** Decided by the result of a step: only after pricing is it known that this order is a large one. */
    @Test
    void aLargeOrderGetsOneStepMoreBecauseOfWhatPricingAnswered() {
        Http.Answer preview = http.post("/api/checkout/preview/adaptive", Checkouts.order(email));

        assertThat(preview.body().get("total").get("centAmount").asLong()).isEqualTo(789_412);
        assertThat(steps(preview)).containsExactly("store", "catalog", "pricing", "limit");
        assertThat(preview.body().get("notes").toString()).contains("3 more order(s) today for " + email);
    }

    /** Where the slip went on to pricing, the router stops: the answer is known after the second step. */
    @Test
    void aRefusalEndsTheTripAtOnce() {
        Http.Answer preview = http.post("/api/checkout/preview/adaptive", """
                {"storeKey": "in", "lines": [{"sku": "RAINCOAT-M", "quantity": 1}]}""");

        assertThat(preview.body().get("orderable").asBoolean()).isFalse();
        assertThat(steps(preview)).containsExactly("store", "catalog", "refused");
        Upstreams.PRICING.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void anUnknownStoreEndsItAfterTheFirstStep() {
        Http.Answer preview = http.post("/api/checkout/preview/adaptive", """
                {"storeKey": "atlantis", "lines": [{"sku": "KURTA-M", "quantity": 1}]}""");

        assertThat(preview.status()).isEqualTo(200);
        assertThat(steps(preview)).containsExactly("store", "refused");
        assertThat(preview.body().get("notes").toString()).contains("Store 'atlantis' is not known");
        Upstreams.CATALOG.verify(0, getRequestedFor(urlPathMatching("/api/variants/.*")));
    }

    /** The extra step can refuse too: the tests' limit is three orders a day. */
    @Test
    void theLimitStepRefusesAShopperWhoHasNoOrderLeftToday() {
        for (int order = 0; order < 3; order++) {
            assertThat(http.post("/api/orders", Checkouts.order(email)).status()).isEqualTo(201);
        }

        Http.Answer preview = http.post("/api/checkout/preview/adaptive", Checkouts.order(email));

        assertThat(preview.body().get("orderable").asBoolean()).isFalse();
        assertThat(steps(preview)).containsExactly("store", "catalog", "pricing", "limit", "refused");
        assertThat(preview.body().get("notes").toString()).contains("has placed 3 orders in the last 24 hours");
    }

    private static List<String> steps(Http.Answer preview) {
        return preview.body().get("steps").valueStream().map(JsonNode::asString).toList();
    }
}
