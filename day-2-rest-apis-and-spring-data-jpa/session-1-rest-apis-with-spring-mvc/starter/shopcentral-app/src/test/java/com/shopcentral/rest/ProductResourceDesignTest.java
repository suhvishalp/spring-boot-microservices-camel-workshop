package com.shopcentral.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shopcentral.testing.ShopCentralTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * D2-S1 Lab 2 · resource design: URIs, GET, POST, PUT and DELETE, idempotency, status codes. The decisions are
 * written down in {@code docs/api-design.md}; these tests hold the API to them.
 */
@Disabled("enable in Lab 2")
@ShopCentralTest
class ProductResourceDesignTest {

    static final String TEA_POT = """
            {"key": "design-tea-pot", "name": "Tea Pot", "description": null, "brand": "Hearth",
             "categoryKey": "kitchen", "status": "DRAFT"}""";
    static final String TEA_POT_REPLACED = """
            {"name": "Cast Iron Tea Pot", "description": "Keeps tea warm for an hour.", "brand": "Hearth",
             "categoryKey": "kitchen", "status": "PUBLISHED"}""";

    @Autowired
    MockMvc mvc;

    @AfterEach
    void removeTheTeaPot() throws Exception {
        mvc.perform(delete("/api/products/design-tea-pot"));
    }

    @Test
    void theCollectionIsAlwaysAPage() throws Exception {
        mvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(10))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalItems").value(10))
                .andExpect(jsonPath("$.totalPages").value(1));

        mvc.perform(get("/api/products?page=1&size=4"))
                .andExpect(jsonPath("$.items.length()").value(4))
                .andExpect(jsonPath("$.items[0].key").value("rain-jacket"))
                .andExpect(jsonPath("$.totalPages").value(3));
    }

    @Test
    void filtersAreQueryParametersOfTheCollection() throws Exception {
        mvc.perform(get("/api/products?category=fashion&status=PUBLISHED"))
                .andExpect(jsonPath("$.totalItems").value(4));
        mvc.perform(get("/api/products?status=DRAFT"))
                .andExpect(jsonPath("$.items[0].key").value("rain-jacket"));
    }

    @Test
    void getIsSafeAskingTwiceChangesNothingAndAnswersTheSame() throws Exception {
        String first = mvc.perform(get("/api/products/cotton-kurta")).andReturn().getResponse().getContentAsString();
        String second = mvc.perform(get("/api/products/cotton-kurta")).andReturn().getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
    }

    @Disabled("enable in Lab 3")
    @Test
    void postIsNotIdempotentTheSecondIdenticalPostIsRefused() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(TEA_POT))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(TEA_POT))
                .andExpect(status().isConflict());
    }

    @Disabled("enable in Lab 3")
    @Test
    void putIsIdempotentTheSecondIdenticalPutLeavesTheSameState() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(TEA_POT));

        String first = mvc.perform(put("/api/products/design-tea-pot").contentType(MediaType.APPLICATION_JSON)
                .content(TEA_POT_REPLACED)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String second = mvc.perform(put("/api/products/design-tea-pot").contentType(MediaType.APPLICATION_JSON)
                .content(TEA_POT_REPLACED)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
    }

    @Disabled("enable in Lab 3")
    @Test
    void deleteIsIdempotentInItsEffectAndHonestInItsStatus() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(TEA_POT));

        mvc.perform(delete("/api/products/design-tea-pot")).andExpect(status().isNoContent());
        // The state after the second DELETE is the same (no tea pot); the status says what this call found.
        mvc.perform(delete("/api/products/design-tea-pot")).andExpect(status().isNotFound());
    }

    @Disabled("enable in Lab 3")
    @Test
    void aMethodTheResourceDoesNotOfferIs405WithAnAllowHeader() throws Exception {
        mvc.perform(delete("/api/products"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Allow")).contains("GET", "POST"));
    }
}
