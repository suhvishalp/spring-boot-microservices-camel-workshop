package com.shopcentral.rest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shopcentral.testing.ShopCentralTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** D2-S1 Lab 3 · product CRUD with {@code ResponseEntity}, {@code Location}, {@code 204} and {@code 404}. */
@ShopCentralTest
class ProductCrudTest {

    static final String DESK_LAMP = """
            {"key": "crud-desk-lamp", "name": "Desk Lamp", "description": "A dimmable LED desk lamp.",
             "brand": "Hearth", "categoryKey": "home", "status": "DRAFT"}""";
    static final String DESK_LAMP_PUBLISHED = """
            {"name": "Desk Lamp Pro", "description": "A dimmable LED desk lamp with a USB port.",
             "brand": "Hearth", "categoryKey": "home", "status": "PUBLISHED"}""";

    @Autowired
    MockMvc mvc;

    @AfterEach
    void removeTheLamp() throws Exception {
        mvc.perform(delete("/api/products/crud-desk-lamp"));
    }

    @Test
    void postCreatesAndAnswers201WithTheLocationOfTheNewProduct() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(DESK_LAMP))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/products/crud-desk-lamp"))
                .andExpect(jsonPath("$.key").value("crud-desk-lamp"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.variants").isEmpty());

        mvc.perform(get("/api/products/crud-desk-lamp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Desk Lamp"));
    }

    @Test
    void putReplacesTheProductAndAnswers200WithTheNewState() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(DESK_LAMP));

        mvc.perform(put("/api/products/crud-desk-lamp").contentType(MediaType.APPLICATION_JSON)
                        .content(DESK_LAMP_PUBLISHED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("crud-desk-lamp"))
                .andExpect(jsonPath("$.name").value("Desk Lamp Pro"))
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
    }

    @Disabled("enable in Lab 5")
    @Test
    void putKeepsTheVariantsOfTheProduct() throws Exception {
        String kurta = """
                {"name": "Cotton Kurta", "description": "A hand-block-printed cotton kurta with a mandarin collar and side slits.",
                 "brand": "Aarna", "categoryKey": "women", "status": "PUBLISHED"}""";

        mvc.perform(put("/api/products/cotton-kurta").contentType(MediaType.APPLICATION_JSON).content(kurta))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.variants.length()").value(3));
    }

    @Test
    void deleteAnswers204WithoutABodyAndTheProductIsGone() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(DESK_LAMP));

        mvc.perform(delete("/api/products/crud-desk-lamp"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        mvc.perform(get("/api/products/crud-desk-lamp")).andExpect(status().isNotFound());
    }

    @Test
    void whatDoesNotExistIs404ForGetPutAndDelete() throws Exception {
        mvc.perform(get("/api/products/crud-no-such-product")).andExpect(status().isNotFound());
        mvc.perform(put("/api/products/crud-no-such-product").contentType(MediaType.APPLICATION_JSON)
                .content(DESK_LAMP_PUBLISHED)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/products/crud-no-such-product")).andExpect(status().isNotFound());
    }

    @Test
    void aKeyThatIsTakenIs409() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(DESK_LAMP))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(DESK_LAMP))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("A product with the key 'crud-desk-lamp' already exists"));
    }

    @Test
    void aCategoryThatDoesNotExistIs400() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
                        .content(DESK_LAMP.replace("\"home\"", "\"garden\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Category 'garden' does not exist"));
    }
}
