package com.shopcentral.jpa;

import static org.assertj.core.api.Assertions.assertThat;

import com.shopcentral.testing.Http;
import com.shopcentral.testing.ShopCentralTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/** D3-S1 Lab 1 · the many-to-many and orphan removal, seen through the API. */
@Disabled("enable in Lab 1")
@ShopCentralTest
class ProductCategoriesApiTest {

    @LocalServerPort
    int port;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
    }

    @Test
    void aProductShowsEveryCategoryItIsListedIn() {
        assertThat(http.get("/api/products/denim-jacket").body().get("categoryKey").asString()).isEqualTo("men");
        assertThat(http.get("/api/products/denim-jacket").body().get("categoryKeys").valueStream()
                .map(node -> node.asString())).containsExactly("men", "women");
    }

    @Test
    void aProductIsFoundUnderEachOfItsCategories() {
        assertThat(http.get("/api/products?category=women").body().get("items").findValuesAsString("key"))
                .containsExactly("cotton-kurta", "silk-scarf", "denim-jacket");
        assertThat(http.get("/api/products?category=fashion").body().get("totalItems").asInt()).isEqualTo(5);
    }

    @Test
    void puttingTheCategoriesReplacesTheSetAndIsIdempotent() {
        String both = """
                {"categoryKeys": ["kitchen", "home"]}""";
        try {
            assertThat(http.put("/api/products/chef-knife/categories", both).status()).isEqualTo(200);
            Http.Answer again = http.put("/api/products/chef-knife/categories", both);

            assertThat(again.body().get("categoryKeys").valueStream().map(node -> node.asString()))
                    .containsExactly("kitchen", "home");      // the main category first
        } finally {
            http.put("/api/products/chef-knife/categories", """
                    {"categoryKeys": ["kitchen"]}""");
        }
        assertThat(http.get("/api/products/chef-knife").body().get("categoryKeys")).hasSize(1);
    }

    @Test
    void theMainCategoryMustBeInTheSetAndEveryCategoryMustExist() {
        assertThat(http.put("/api/products/chef-knife/categories", """
                {"categoryKeys": ["home"]}""").status()).isEqualTo(400);
        assertThat(http.put("/api/products/chef-knife/categories", """
                {"categoryKeys": ["kitchen", "garden"]}""").status()).isEqualTo(400);
        assertThat(http.put("/api/products/chef-knife/categories", """
                {"categoryKeys": []}""").body().get("type").asString()).endsWith("/problems/validation");
    }

    @Test
    void deletingAVariantLeavesTheProductAndTheSecondDeleteIs404() {
        http.post("/api/products/chef-knife/variants", """
                {"sku": "KNIFE-15", "name": "15 cm"}""");

        assertThat(http.delete("/api/products/chef-knife/variants/KNIFE-15").status()).isEqualTo(204);
        assertThat(http.delete("/api/products/chef-knife/variants/KNIFE-15").status()).isEqualTo(404);
        assertThat(http.get("/api/products/chef-knife/variants").body().findValuesAsString("sku"))
                .doesNotContain("KNIFE-15").isNotEmpty();
    }
}
