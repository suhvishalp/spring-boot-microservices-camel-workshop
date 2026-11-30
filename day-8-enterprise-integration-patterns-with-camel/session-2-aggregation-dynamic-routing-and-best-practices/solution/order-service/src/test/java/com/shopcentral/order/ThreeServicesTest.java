package com.shopcentral.order;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.github.tomakehurst.wiremock.http.Fault;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.testing.ApiCollections;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.HandlerMapping;

/**
 * D3-S2 Lab 5 · three services calling each other. order-service runs for real; catalog-service and
 * pricing-service are played by WireMock, which also remembers what order-service asked them. (From D4-S1
 * inventory-service is the fourth; its part is in {@code checkout/CheckoutAcrossFourServicesTest}.)
 */
@OrderServiceTest
class ThreeServicesTest {

    static final String ORDER = """
            {"storeKey": "in", "email": "asha@example.com",
             "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}""";

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    List<HandlerMapping> handlerMappings;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
        Upstreams.reset();
        Upstreams.standardQuote();
    }

    @Test
    void anOrderIsPlacedPricedStoredAndAnnounced() {
        Http.Answer placed = http.post("/api/orders", ORDER);

        assertThat(placed.status()).isEqualTo(201);
        String orderNumber = placed.body().get("orderNumber").asString();
        assertThat(placed.header("Location")).isEqualTo("/api/orders/" + orderNumber);
        assertThat(placed.body().get("status").asString()).isEqualTo("PLACED");
        assertThat(placed.body().get("total").get("centAmount").asLong()).isEqualTo(789_412);
        assertThat(placed.body().get("lines").get(0).get("name").asString()).isEqualTo("Cotton Kurta, Size M");

        assertThat(http.get("/api/orders/" + orderNumber).body().get("email").asString())
                .isEqualTo("asha@example.com");
        assertThat(http.get("/api/order-events").body().findValuesAsString("orderNumber")).contains(orderNumber);
    }

    @Test
    void placingItTookOneRequestForTheStoreOnePerSkuAndOneQuote() {
        http.post("/api/orders", ORDER);

        Upstreams.CATALOG.verify(1, getRequestedFor(urlEqualTo("/api/stores/in")));
        Upstreams.CATALOG.verify(1, getRequestedFor(urlEqualTo("/api/variants/KURTA-M")));
        Upstreams.CATALOG.verify(1, getRequestedFor(urlEqualTo("/api/variants/SPEAKER-BLK")));
        Upstreams.PRICING.verify(1, postRequestedFor(urlEqualTo("/api/pricing/quotes")));
    }

    @Test
    void theOrderIsInTheOrdersDatabaseWhichHasNoTableOfAnotherService() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("orders");
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables "
                + "WHERE table_schema = DATABASE() ORDER BY table_name", String.class))
                .containsExactly("cart_lines", "carts", "flyway_schema_history", "order_attempts", "order_lines",
                        "order_numbers", "orders");
        assertThat(http.get("/actuator/health/serviceDatabase").body().get("details").get("database").asString())
                .isEqualTo("orders");
    }

    @Test
    void whatTheCatalogueDoesNotKnowIsA404InOurOwnErrorContract() {
        Http.Answer unknownStore = http.post("/api/orders", ORDER.replace("\"in\"", "\"mars\""));
        Http.Answer unknownSku = http.post("/api/orders", ORDER.replace("KURTA-M", "NO-SUCH-SKU"));

        assertThat(unknownStore.status()).isEqualTo(404);
        assertThat(unknownSku.status()).isEqualTo(404);
        assertThat(unknownSku.header("Content-Type")).isEqualTo("application/problem+json");
        assertThat(unknownSku.body().get("type").asString()).endsWith("/problems/not-found");
        assertThat(unknownSku.body().get("instance").asString()).isEqualTo("/api/orders");
        // Pricing was never asked: the order failed at the catalogue.
        Upstreams.PRICING.verify(0, postRequestedFor(urlPathMatching(".*")));
    }

    @Test
    void aProductThatIsNotOnSaleCannotBeOrdered() {
        Http.Answer answer = http.post("/api/orders", ORDER.replace("KURTA-M", "RAINCOAT-M"));

        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.body().get("detail").asString()).isEqualTo("'Rain Jacket, Size M' is not on sale");
    }

    @Test
    void whenPricingFailsTheAnswerIs502AndNamesTheServiceAndNoOrderIsStored() {
        Upstreams.PRICING.stubFor(post(urlEqualTo("/api/pricing/quotes")).willReturn(aResponse().withStatus(500)));
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class);

        Http.Answer answer = http.post("/api/orders", ORDER);

        assertThat(answer.status()).isEqualTo(502);
        assertThat(answer.body().get("type").asString()).endsWith("/problems/upstream-failure");
        assertThat(answer.body().get("service").asString()).isEqualTo("pricing-service");
        assertThat(answer.body().get("detail").asString()).isEqualTo("pricing-service answered with status 500");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class)).isEqualTo(before);
    }

    @Test
    void whenPricingDropsTheConnectionTheAnswerIs503() {
        Upstreams.PRICING.stubFor(post(urlEqualTo("/api/pricing/quotes"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThat(http.post("/api/orders", ORDER).status()).isEqualTo(503);
    }

    /** The read timeout is 500 ms in tests; pricing takes two seconds. */
    @Test
    void whenPricingIsTooSlowTheAnswerIs504AfterTheReadTimeout() {
        Upstreams.PRICING.stubFor(post(urlEqualTo("/api/pricing/quotes"))
                .willReturn(Upstreams.json(Upstreams.quoteJson("INR", 0)).withFixedDelay(2_000)));

        long started = System.currentTimeMillis();
        Http.Answer answer = http.post("/api/orders", ORDER);

        assertThat(answer.status()).isEqualTo(504);
        assertThat(answer.body().get("detail").asString()).isEqualTo("pricing-service did not answer in time");
        assertThat(System.currentTimeMillis() - started).isLessThan(1_800);
    }

    @Test
    void nestedObjectsAreValidatedAndNamedByTheirPath() {
        Http.Answer answer = http.post("/api/orders", """
                {"storeKey": "in", "email": "not-an-email", "lines": [{"sku": "KURTA-M", "quantity": 0}]}""");

        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.body().get("errors").findValuesAsString("field"))
                .containsExactly("email", "lines[0].quantity");
        assertThat(http.post("/api/orders", """
                {"storeKey": "in", "email": "asha@example.com", "lines": []}""").status()).isEqualTo(400);
    }

    @Test
    void everyRequestOfTheHttpFilesAndThePostmanFolderHasAControllerMethod() {
        assertThat(ApiCollections.ofHttpFiles()).hasSizeGreaterThanOrEqualTo(8);
        assertThat(ApiCollections.withoutAHandler(ApiCollections.ofHttpFiles(), handlerMappings)).isEmpty();
        assertThat(ApiCollections.ofPostmanFolder("order-service")).hasSizeGreaterThanOrEqualTo(8);
        assertThat(ApiCollections.withoutAHandler(ApiCollections.ofPostmanFolder("order-service"),
                handlerMappings)).isEmpty();
    }
}
