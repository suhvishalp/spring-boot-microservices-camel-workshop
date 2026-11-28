package com.shopcentral.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.shopcentral.gateway.testing.Services;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * What the filters have to do, for the routes of the configuration ({@code FiltersTest}, D6-S1 Lab 2) and for
 * the routes in Java ({@code FiltersInJavaTest}, Lab 4).
 */
abstract class FiltersContract {

    static final String ORDER = """
            {"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 3}]}""";

    @LocalServerPort
    int port;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
        Services.reset();
    }

    /** RewritePath: the public path is not the service's path. */
    @Test
    void thePublicStockPathIsRewrittenToTheInventoryServicesOwn() {
        Http.Answer answer = http.get("/api/stock/KURTA-M");

        assertThat(answer.status()).isEqualTo(200);
        assertThat(answer.body().get("answeredBy").asString()).isEqualTo("inventory-service");
        Services.INVENTORY.verify(1, getRequestedFor(urlEqualTo("/api/inventory/stock/KURTA-M")));
        Services.INVENTORY.verify(0, getRequestedFor(urlEqualTo("/api/stock/KURTA-M")));
    }

    /** AddResponseHeader: a filter on the way back. */
    @Test
    void aFilterAddsAHeaderToTheAnswerOfItsRouteOnly() {
        assertThat(http.get("/api/stock/KURTA-M").header("X-Gateway-Route")).isEqualTo("stock");
        assertThat(http.get("/api/inventory/stock/KURTA-M").header("X-Gateway-Route")).isNull();
    }

    /** RemoveRequestHeader: order-service's teaching aid cannot be used from outside. */
    @Test
    void theEdgeTakesTheFaultHeaderOffBeforeItReachesOrderService() {
        http.post("/api/orders", ORDER, "X-Fail-At-Step", "3");

        LoggedRequest forwarded = Services.ORDER.findAll(postRequestedFor(urlEqualTo("/api/orders"))).get(0);
        assertThat(forwarded.containsHeader("X-Fail-At-Step")).isFalse();
        assertThat(forwarded.getHeader("Content-Type")).startsWith("application/json");
    }

    /** The request id: the client's own is answered and forwarded. */
    @Test
    void theClientsRequestIdIsAnsweredAndForwarded() {
        Http.Answer answer = http.post("/api/orders", ORDER, "X-Request-Id", "edge-42");

        assertThat(answer.header("X-Request-Id")).isEqualTo("edge-42");
        // Once: the service answers with the id too, and its copy is not passed on beside the gateway's.
        assertThat(answer.raw().headers().allValues("X-Request-Id")).containsExactly("edge-42");
        Services.ORDER.verify(1, postRequestedFor(urlEqualTo("/api/orders"))
                .withHeader("X-Request-Id", equalTo("edge-42")));
    }

    /** Without one, the gateway makes it: this is where a request gets its id. */
    @Test
    void aRequestWithoutAnIdGetsOneAtTheGatewayAndThatOneIsForwarded() {
        Http.Answer answer = http.get("/api/pricing/discount-rules");

        String made = answer.header("X-Request-Id");
        assertThat(made).isNotBlank();
        Services.PRICING.verify(1, getRequestedFor(urlEqualTo("/api/pricing/discount-rules"))
                .withHeader("X-Request-Id", equalTo(made)));
    }

    /**
     * What {@code RequestIdRelay} is for: an id that is not usable is replaced, and the service gets the
     * replacement, not what the client sent. Without the relay the unusable one would travel on.
     */
    @Test
    void anUnusableIdIsReplacedAndTheServiceGetsTheReplacement() {
        Http.Answer answer = http.get("/api/categories", "X-Request-Id", "not an id!");

        String replaced = answer.header("X-Request-Id");
        assertThat(replaced).isNotEqualTo("not an id!").isNotBlank();
        LoggedRequest forwarded = Services.CATALOG.findAll(anyRequestedFor(anyUrl())).get(0);
        assertThat(forwarded.getHeaders().getHeader("X-Request-Id").values()).containsExactly(replaced);
    }
}
