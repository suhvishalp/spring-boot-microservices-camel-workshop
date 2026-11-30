package com.shopcentral.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.shopcentral.gateway.testing.Services;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * What the routes have to do, whichever way they are written down. {@code RoutesInConfigurationTest} runs
 * these against the routes of {@code application.yml} (D6-S1 Lab 1), {@code RoutesInJavaTest} against
 * {@code JavaRoutes} (Lab 4): the same tests, so the two are the same routes.
 */
abstract class RoutesContract {

    @LocalServerPort
    int port;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
        Services.reset();
    }

    /** Predicates on the path: every path of the shop's API reaches the service that owns it, unchanged. */
    @Test
    void everyPathOfTheApiReachesTheServiceThatOwnsIt() {
        Map<String, WireMockServer> owners = Map.ofEntries(
                Map.entry("/api/stores", Services.CATALOG), Map.entry("/api/stores/in", Services.CATALOG),
                Map.entry("/api/categories", Services.CATALOG), Map.entry("/api/products", Services.CATALOG),
                Map.entry("/api/products/desk-lamp/variants", Services.CATALOG),
                Map.entry("/api/variants/KURTA-M", Services.CATALOG),
                Map.entry("/api/pricing/prices/KURTA-M?currency=INR", Services.PRICING),
                Map.entry("/api/pricing/discount-rules", Services.PRICING),
                Map.entry("/api/inventory/stock/KURTA-M", Services.INVENTORY),
                Map.entry("/api/orders/SC-1001", Services.ORDER), Map.entry("/api/order-events", Services.ORDER),
                Map.entry("/api/order-attempts", Services.ORDER), Map.entry("/api/carts/abc", Services.ORDER),
                Map.entry("/api/diagnostics/catalog-instances?calls=2", Services.ORDER),
                Map.entry("/api/notifications/confirmations", Services.NOTIFICATION),
                Map.entry("/api/notifications/confirmations/SC-1001", Services.NOTIFICATION));

        owners.forEach((path, owner) -> {
            assertThat(http.get(path).status()).as(path).isEqualTo(200);
            owner.verify(1, getRequestedFor(urlEqualTo(path)));
        });
    }

    @Test
    void aPostTravelsWithItsBodyAndItsAnswerComesBackAsTheServiceGaveIt() {
        Http.Answer answer = http.post("/api/orders", """
                {"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 3}]}""");

        assertThat(answer.status()).isEqualTo(200);
        assertThat(answer.body().get("answeredBy").asString()).isEqualTo("order-service");
        // Which instance answered is still the service's to say; the gateway does not put its own name there.
        assertThat(answer.header("X-Served-By")).isEqualTo("order-service:0");
        Services.ORDER.verify(1, postRequestedFor(urlEqualTo("/api/orders")).withRequestBody(equalToJson("""
                {"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 3}]}""")));
    }

    /** A service's refusal is the service's answer: status, content type and body pass through untouched. */
    @Test
    void anErrorOfAServiceIsPassedOnAsItIs() {
        Services.CATALOG.stubFor(get(urlEqualTo("/api/products/no-such-product")).willReturn(
                com.github.tomakehurst.wiremock.client.WireMock.aResponse().withStatus(404)
                        .withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"status\": 404, \"detail\": \"Product 'no-such-product' was not found\"}")));

        Http.Answer answer = http.get("/api/products/no-such-product");

        assertThat(answer.status()).isEqualTo(404);
        assertThat(answer.header("Content-Type")).isEqualTo("application/problem+json");
        assertThat(answer.body().get("detail").asString()).isEqualTo("Product 'no-such-product' was not found");
    }

    /** A predicate on the method: feeds can be sent in; a GET matches no route and no service is asked. */
    @Test
    void theSupplierFeedRouteOnlyTakesAPost() {
        assertThat(http.post("/api/supplier-feeds/northfield", "[]").status()).isEqualTo(200);
        Services.CATALOG.verify(1, postRequestedFor(urlEqualTo("/api/supplier-feeds/northfield")));

        Http.Answer refused = http.get("/api/supplier-feeds/northfield");

        assertThat(refused.status()).isEqualTo(404);
        Services.CATALOG.verify(0, getRequestedFor(urlEqualTo("/api/supplier-feeds/northfield")));
    }

    /** D6-S2: what notification-service sent can be read through the gateway; telling it cannot be done there. */
    @Test
    void notificationsCanBeReadThroughTheGatewayButNotWritten() {
        Http.Answer told = http.post("/api/notifications/order-placed", "{}");

        assertThat(told.status()).isEqualTo(404);
        Services.NOTIFICATION.verify(0, anyRequestedFor(anyUrl()));
    }

    /** A predicate on a header: with X-Canary: true the request goes to the second instance, by its address. */
    @Test
    void aRequestWithTheCanaryHeaderGoesToTheSecondCatalogueInstance() {
        Http.Answer canary = http.get("/api/products/desk-lamp", "X-Canary", "true");
        Http.Answer usual = http.get("/api/products/desk-lamp");
        Http.Answer notTrue = http.get("/api/products/desk-lamp", "X-Canary", "false");

        assertThat(canary.body().get("answeredBy").asString()).isEqualTo("catalog-canary");
        assertThat(canary.header("X-Gateway-Route")).isEqualTo("catalog-canary");
        assertThat(usual.body().get("answeredBy").asString()).isEqualTo("catalog-service");
        assertThat(usual.header("X-Gateway-Route")).isNull();
        assertThat(notTrue.body().get("answeredBy").asString()).isEqualTo("catalog-service");
    }

    /** A predicate on a query parameter: a search is a route of its own, and it is only a search with q. */
    @Test
    void aSearchIsARouteOfItsOwn() {
        Http.Answer search = http.get("/api/products?q=lamp");
        Http.Answer list = http.get("/api/products?page=0");

        assertThat(search.header("X-Gateway-Route")).isEqualTo("catalog-search");
        Services.CATALOG.verify(1, getRequestedFor(urlEqualTo("/api/products?q=lamp")));
        assertThat(list.header("X-Gateway-Route")).isNull();
        Services.CATALOG.verify(1, getRequestedFor(urlEqualTo("/api/products?page=0")));
    }

    /** What is not routed is not reachable: Actuator of a service, a path nobody owns. */
    @Test
    void aPathWithoutARouteIsA404OfTheGatewayInTheErrorContract() {
        Http.Answer answer = http.get("/api/nothing-here");

        assertThat(answer.status()).isEqualTo(404);
        assertThat(answer.header("Content-Type")).isEqualTo("application/problem+json");
        assertThat(answer.body().get("instance").asString()).isEqualTo("/api/nothing-here");
        assertThat(answer.body().get("requestId").asString()).isEqualTo(answer.header("X-Request-Id"));
        for (WireMockServer service : new WireMockServer[] {Services.CATALOG, Services.PRICING,
                Services.INVENTORY, Services.ORDER}) {
            service.verify(0, anyRequestedFor(anyUrl()));
        }
    }
}
