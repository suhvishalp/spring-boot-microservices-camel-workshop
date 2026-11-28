package com.shopcentral.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.shopcentral.testing.Http;
import com.shopcentral.catalog.testing.CatalogServiceTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/** catalog-service as a client sees it: started on a free port, asked over HTTP. */
@CatalogServiceTest
class CatalogApiTest {

    @LocalServerPort
    int port;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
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
        assertThat(http.get("/api/products").body().get("totalItems").asInt()).isEqualTo(10);
        assertThat(http.get("/api/products").body().get("items")).hasSize(10);
    }

    @Test
    void aCategoryListsTheProductsOfTheCategoriesBelowItToo() {
        Http.Answer fashion = http.get("/api/products?category=fashion");

        assertThat(fashion.body().get("items").findValuesAsString("key"))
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
    void aMalformedBodyIs400() {
        Http.Answer answer = http.post("/api/products", "{ this is not JSON");

        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.body().get("title").asString()).isEqualTo("Bad Request");
    }

    /** D4-S2: with two instances behind a load balancer, the answer says which one it came from. */
    @Test
    void everyAnswerSaysWhichInstanceGaveIt() {
        assertThat(http.get("/api/stores").header("X-Served-By")).isEqualTo("catalog-service:" + port);
    }

    /** What order-service asks: who sells this SKU, and what is it called. */
    @Test
    void aSkuLeadsToItsVariantAndItsProduct() {
        Http.Answer sku = http.get("/api/variants/KURTA-M");

        assertThat(sku.status()).isEqualTo(200);
        assertThat(sku.body().get("name").asString()).isEqualTo("Size M");
        assertThat(sku.body().get("productKey").asString()).isEqualTo("cotton-kurta");
        assertThat(sku.body().get("productName").asString()).isEqualTo("Cotton Kurta");
        assertThat(sku.body().get("status").asString()).isEqualTo("PUBLISHED");
        assertThat(http.get("/api/variants/NO-SUCH-SKU").status()).isEqualTo(404);
    }
}
