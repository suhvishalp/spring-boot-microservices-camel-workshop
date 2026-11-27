package com.shopcentral.jpa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.product.infrastructure.JpaProductRepository;
import com.shopcentral.catalog.store.domain.StoreRepository;
import com.shopcentral.testing.ShopCentralTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * D2-S2 Lab 4 · REST with JPA: the product API served from the database. Lab 5's variant routes are tested
 * here too, at the end.
 */
@Disabled("enable in Lab 4")
@ShopCentralTest
class ProductApiFromDatabaseTest {

    static final String FLOOR_LAMP = """
            {"key": "db-floor-lamp", "name": "Floor Lamp", "description": "An arc floor lamp.", "brand": "Hearth",
             "categoryKey": "home", "status": "DRAFT"}""";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ApplicationContext context;

    @AfterEach
    void removeTheLamp() throws Exception {
        mvc.perform(delete("/api/products/db-floor-lamp"));
    }

    @Test
    void theDomainsPortsAreImplementedByJpaAndNothingElseChanged() {
        assertThat(context.getBean(ProductRepository.class)).isInstanceOf(JpaProductRepository.class);
        assertThat(context.getBeansOfType(ProductRepository.class)).containsOnlyKeys("jpaProductRepository");
        assertThat(context.getBeansOfType(StoreRepository.class)).containsOnlyKeys("jpaStoreRepository");
    }

    @Test
    void aProductCreatedThroughTheApiIsARowInMySql() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(FLOOR_LAMP))
                .andExpect(status().isCreated());
        assertThat(rows("db-floor-lamp")).isEqualTo(1);

        mvc.perform(put("/api/products/db-floor-lamp").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Arc Floor Lamp", "description": null, "brand": "Hearth", "categoryKey": "home",
                         "status": "PUBLISHED"}"""))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT CONCAT(name, ' / ', status) FROM products WHERE product_key = ?",
                String.class, "db-floor-lamp")).isEqualTo("Arc Floor Lamp / PUBLISHED");

        mvc.perform(delete("/api/products/db-floor-lamp")).andExpect(status().isNoContent());
        assertThat(rows("db-floor-lamp")).isZero();
    }

    @Disabled("enable in Lab 5")
    @Test
    void theCollectionIsPagedByTheDatabase() throws Exception {
        mvc.perform(get("/api/products?page=1&size=4"))
                .andExpect(jsonPath("$.items.length()").value(4))
                .andExpect(jsonPath("$.items[0].key").value("rain-jacket"))
                .andExpect(jsonPath("$.items[0].variants.length()").value(2))
                .andExpect(jsonPath("$.totalItems").value(10))
                .andExpect(jsonPath("$.totalPages").value(3));
    }

    @Test
    void theCollectionCanBeSearchedByName() throws Exception {
        mvc.perform(get("/api/products?q=jacket"))
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.items[0].key").value("denim-jacket"))
                .andExpect(jsonPath("$.items[1].key").value("rain-jacket"));
        mvc.perform(get("/api/products?q=jacket&status=PUBLISHED&category=fashion"))
                .andExpect(jsonPath("$.totalItems").value(1));
    }

    @Test
    void theSummariesAreAProjection() throws Exception {
        mvc.perform(get("/api/products/summaries"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(9))
                .andExpect(jsonPath("$[0].key").value("boom-speaker"))
                .andExpect(jsonPath("$[0].name").value("Boom Speaker"))
                .andExpect(jsonPath("$[0].brand").value("Sonic"))
                .andExpect(jsonPath("$[0].description").doesNotExist());
        mvc.perform(get("/api/products/summaries?status=DRAFT"))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void theDatabasesOwnRefusalsStillFollowTheErrorContract() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
                        .content(FLOOR_LAMP.replace("db-floor-lamp", "cotton-kurta")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://api.shopcentral.example/problems/conflict"));
    }

    @Disabled("enable in Lab 5")
    @Test
    void aProductsVariantsAreACollectionInsideIt() throws Exception {
        mvc.perform(get("/api/products/cotton-kurta/variants"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[1].sku").value("KURTA-M"))
                .andExpect(jsonPath("$[1].name").value("Size M"));
        mvc.perform(get("/api/products/no-such-product/variants")).andExpect(status().isNotFound());
    }

    @Disabled("enable in Lab 5")
    @Test
    void aVariantIsAddedThroughItsProduct() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(FLOOR_LAMP));

        mvc.perform(post("/api/products/db-floor-lamp/variants").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku": "DB-LAMP-BRASS", "name": "Brass"}"""))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/products/db-floor-lamp/variants"))
                .andExpect(jsonPath("$.variants[0].sku").value("DB-LAMP-BRASS"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM variants WHERE sku = 'DB-LAMP-BRASS'", Integer.class))
                .isEqualTo(1);

        // A SKU belongs to one variant in the whole catalogue.
        mvc.perform(post("/api/products/db-floor-lamp/variants").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku": "KURTA-M", "name": "Not a kurta"}"""))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/products/db-floor-lamp/variants").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku": "lower case", "name": ""}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(2));

        // Deleting the product (in @AfterEach) takes its variant with it.
        mvc.perform(delete("/api/products/db-floor-lamp")).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM variants WHERE sku = 'DB-LAMP-BRASS'", Integer.class))
                .isZero();
    }

    private int rows(String productKey) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE product_key = ?", Integer.class, productKey);
    }
}
