package com.shopcentral;

import static org.assertj.core.api.Assertions.assertThat;

import com.shopcentral.shared.config.AppConfig;
import com.shopcentral.shared.http.HttpApi;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/** The application as a client sees it: started once on a free port, asked over HTTP. */
class ShopCentralApiTest {

    static final String ORDER = """
            {"storeKey": "in", "email": "asha@example.com",
             "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}""";

    // TODO(lab-2.6): the application is now a container: keep a ConfigurableApplicationContext, ask it for the
    //                HttpApi bean to find the port, and close() it at the end
    static HttpApi api;
    static Http http;

    @BeforeAll
    static void start() {
        api = ShopCentralApplication.start(AppConfig.load().with("server.port", "0"));
        http = new Http(api.port());
    }

    @AfterAll
    static void stop() {
        api.stop();
    }

    @Test
    void theStoresAreServed() {
        Http.Answer answer = http.get("/api/stores");

        assertThat(answer.status()).isEqualTo(200);
        assertThat(answer.header("Content-Type")).isEqualTo("application/json");
        assertThat(answer.body()).hasSize(2);
        assertThat(http.get("/api/stores/uk").body().get("currencyCode").asString()).isEqualTo("GBP");
    }

    @Test
    void theCatalogueHasEightCategoriesAndTenProducts() {
        assertThat(http.get("/api/categories").body()).hasSize(8);
        assertThat(http.get("/api/products").body()).hasSize(10);
    }

    @Test
    void aCategoryListsTheProductsOfTheCategoriesBelowItToo() {
        Http.Answer fashion = http.get("/api/products?category=fashion");

        assertThat(fashion.body().findValuesAsString("key"))
                .containsExactly("cotton-kurta", "silk-scarf", "linen-shirt", "denim-jacket", "rain-jacket");
    }

    @Test
    void aProductComesWithItsVariants() {
        Http.Answer kurta = http.get("/api/products/cotton-kurta");

        assertThat(kurta.body().get("brand").asString()).isEqualTo("Aarna");
        assertThat(kurta.body().get("variants").findValuesAsString("sku"))
                .containsExactly("KURTA-S", "KURTA-M", "KURTA-L");
    }

    @Test
    void anUnknownProductIsAProblemDocumentWith404() {
        Http.Answer answer = http.get("/api/products/no-such-product");

        assertThat(answer.status()).isEqualTo(404);
        assertThat(answer.header("Content-Type")).isEqualTo("application/problem+json");
        assertThat(answer.body().get("title").asString()).isEqualTo("Not Found");
        assertThat(answer.body().get("detail").asString()).isEqualTo("Product 'no-such-product' was not found");
        assertThat(answer.body().get("instance").asString()).isEqualTo("/api/products/no-such-product");
    }

    @Test
    void anUnknownRouteIs404AndAWrongMethodIs405() {
        assertThat(http.get("/api/nothing-here").status()).isEqualTo(404);
        assertThat(http.delete("/api/stores").status()).isEqualTo(405);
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
    @Disabled("enable in Lab 3")
    void theDiscountRulesAreListedInChainOrderWithTheirBeanNames() {
        Http.Answer rules = http.get("/api/pricing/discount-rules");

        assertThat(rules.body().findValuesAsString("beanName"))
                .containsExactly("promotionRule", "bulkQuantityRule", "basketThresholdRule");
        assertThat(rules.body().get(1).get("description").asString()).isEqualTo("5% off a line of 3 or more");
    }

    @Test
    void aMalformedBodyIs400() {
        Http.Answer answer = http.post("/api/pricing/quotes", "{ this is not JSON");

        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.body().get("title").asString()).isEqualTo("Bad Request");
    }

    @Test
    void anOrderIsPlacedPricedAndAnnounced() {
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
    void anOrderWithoutLinesOrForAnUnknownStoreIsRefused() {
        assertThat(http.post("/api/orders", """
                {"storeKey": "in", "email": "asha@example.com", "lines": []}""").status()).isEqualTo(400);
        assertThat(http.post("/api/orders", """
                {"storeKey": "mars", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 1}]}""")
                .status()).isEqualTo(404);
    }
}
