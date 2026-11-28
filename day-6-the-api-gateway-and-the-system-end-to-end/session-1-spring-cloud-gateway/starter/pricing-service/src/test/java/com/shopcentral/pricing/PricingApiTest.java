package com.shopcentral.pricing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.shopcentral.pricing.testing.PricingServiceTest;
import com.shopcentral.testing.ApiCollections;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.HandlerMapping;

/**
 * pricing-service as a client sees it: started on a free port, asked over HTTP. D3-S2 Lab 5: the service owns
 * its routes, its database and its place in the collections, and shares the error contract through the starter.
 */
@PricingServiceTest
class PricingApiTest {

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
    }

    @Test
    void aPriceIsServedPerCurrency() {
        Http.Answer price = http.get("/api/pricing/prices/KURTA-M?currency=GBP");

        assertThat(price.body().get("amount").get("centAmount").asLong()).isEqualTo(1899);
        assertThat(http.get("/api/pricing/prices/KURTA-M").status()).isEqualTo(400);
        assertThat(http.get("/api/pricing/prices/KURTA-M?currency=USD").status()).isEqualTo(404);
    }

    @Test
    void aQuoteNamesEveryDiscountAndTheRuleThatGaveIt() {
        Http.Answer quote = http.post("/api/pricing/quotes", """
                {"currencyCode": "INR",
                 "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}""");

        assertThat(quote.status()).isEqualTo(200);
        assertThat(quote.body().get("discounts").findValuesAsString("rule"))
                .containsExactly("promotion", "bulk-quantity", "basket-threshold");
        assertThat(quote.body().get("subtotal").get("centAmount").asLong()).isEqualTo(949_600);
        assertThat(quote.body().get("discountTotal").get("centAmount").asLong()).isEqualTo(160_188);
        assertThat(quote.body().get("total").get("centAmount").asLong()).isEqualTo(789_412);
    }

    @Test
    void theDiscountRulesAreListedInChainOrderWithTheirBeanNames() {
        Http.Answer rules = http.get("/api/pricing/discount-rules");

        assertThat(rules.body().findValuesAsString("beanName"))
                .containsExactly("promotionRule", "bulkQuantityRule", "basketThresholdRule");
        assertThat(rules.body().get(1).get("description").asString()).isEqualTo("5% off a line of 3 or more");
    }

    @Test
    void thePricesAreRowsOfThePricingDatabaseAndOfNoOther() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("pricing");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM prices", Integer.class)).isEqualTo(40);
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables "
                + "WHERE table_schema = DATABASE() ORDER BY table_name", String.class))
                .containsExactly("flyway_schema_history", "prices");
    }

    @Test
    void theErrorContractOfTheStarterIsTheSameHereAsInEveryService() {
        Http.Answer unknown = http.get("/api/pricing/prices/NO-SUCH-SKU?currency=INR", "X-Request-Id", "pricing-7");

        assertThat(unknown.status()).isEqualTo(404);
        assertThat(unknown.header("Content-Type")).isEqualTo("application/problem+json");
        assertThat(unknown.body().get("type").asString()).endsWith("/problems/not-found");
        assertThat(unknown.body().get("instance").asString()).isEqualTo("/api/pricing/prices/NO-SUCH-SKU");
        assertThat(unknown.body().get("requestId").asString()).isEqualTo("pricing-7");
        assertThat(http.post("/api/pricing/quotes", """
                {"currencyCode": "rupees", "lines": []}""").body().get("errors")).hasSize(2);
    }

    @Test
    void healthKnowsThatTheDatabaseIsPricings() {
        Http.Answer health = http.get("/actuator/health/serviceDatabase");

        assertThat(health.body().get("status").asString()).isEqualTo("UP");
        assertThat(health.body().get("details").get("database").asString()).isEqualTo("pricing");
    }

    @Test
    void everyRequestOfTheHttpFilesAndThePostmanFolderHasAControllerMethod() {
        assertThat(ApiCollections.ofHttpFiles()).isNotEmpty();
        assertThat(ApiCollections.withoutAHandler(ApiCollections.ofHttpFiles(), handlerMappings)).isEmpty();
        assertThat(ApiCollections.ofPostmanFolder("pricing-service")).hasSizeGreaterThanOrEqualTo(3);
        assertThat(ApiCollections.withoutAHandler(ApiCollections.ofPostmanFolder("pricing-service"),
                handlerMappings)).isEmpty();
    }
}
