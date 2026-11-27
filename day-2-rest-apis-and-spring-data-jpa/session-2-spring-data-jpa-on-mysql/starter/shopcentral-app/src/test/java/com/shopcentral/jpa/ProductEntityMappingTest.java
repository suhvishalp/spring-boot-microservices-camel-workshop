package com.shopcentral.jpa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import com.shopcentral.catalog.product.domain.ProductStatus;
import com.shopcentral.catalog.product.infrastructure.ProductEntity;
import com.shopcentral.testing.JpaSliceTest;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * D2-S2 Lab 1 · JPA, Hibernate and Spring Data: the first {@code @Entity}, {@code @Id}, {@code @GeneratedValue},
 * {@code @Column}, {@code @Enumerated}, {@code @Embedded}.
 */
@Disabled("enable in Lab 1")
@JpaSliceTest
class ProductEntityMappingTest {

    @Autowired
    TestEntityManager entities;
    @Autowired
    JdbcTemplate jdbc;

    private static ProductEntity deskLamp() {
        return new ProductEntity("jpa-desk-lamp", "Desk Lamp", "A dimmable LED desk lamp.", "Hearth", "home",
                ProductStatus.DRAFT);
    }

    @Test
    void theDatabaseHandsOutTheIdWhenTheRowIsInserted() {
        ProductEntity lamp = deskLamp();
        assertThat(lamp.getId()).isNull();

        entities.persistAndFlush(lamp);

        assertThat(lamp.getId()).isPositive();
    }

    @Test
    void theRowHasTheColumnsTheAnnotationsName() {
        entities.persistAndFlush(deskLamp());

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM products WHERE product_key = 'jpa-desk-lamp'");

        assertThat(row).containsKeys("id", "product_key", "name", "description", "brand", "category_key", "status",
                "created_at", "updated_at");
        assertThat(row.get("brand")).isEqualTo("Hearth");
    }

    @Test
    void theEnumIsStoredByNameAndReadBackAsAnEnum() {
        ProductEntity lamp = entities.persistAndFlush(deskLamp());

        assertThat(jdbc.queryForObject("SELECT status FROM products WHERE id = ?", String.class, lamp.getId()))
                .isEqualTo("DRAFT");

        entities.clear();       // forget the object, so that find really reads the row
        assertThat(entities.find(ProductEntity.class, lamp.getId()).getStatus()).isEqualTo(ProductStatus.DRAFT);
    }

    @Test
    void theEmbeddedAuditStampIsTwoColumnsOfTheSameTable() {
        ProductEntity lamp = entities.persistAndFlush(deskLamp());
        assertThat(lamp.getAudit().getCreatedAt()).isNotNull().isEqualTo(lamp.getAudit().getUpdatedAt());

        lamp.change("Desk Lamp Pro", lamp.getDescription(), lamp.getBrand(), lamp.getCategoryKey(),
                ProductStatus.PUBLISHED);
        entities.flush();       // no save call: Hibernate noticed the change and sends an UPDATE

        assertThat(jdbc.queryForObject("SELECT name FROM products WHERE id = ?", String.class, lamp.getId()))
                .isEqualTo("Desk Lamp Pro");
        assertThat(lamp.getAudit().getUpdatedAt()).isAfterOrEqualTo(lamp.getAudit().getCreatedAt());
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM products WHERE id = ? AND created_at <= updated_at", Integer.class,
                lamp.getId())).isEqualTo(1);
    }

    @Disabled("enable in Lab 2")
    @Test
    void theBusinessKeyIsUniqueInTheDatabaseWhateverTheApplicationChecks() {
        ProductEntity second = new ProductEntity("cotton-kurta", "Another Kurta", null, "Aarna", "women",
                ProductStatus.DRAFT);

        assertThatThrownBy(() -> entities.persistAndFlush(second))
                .hasMessageContaining("Duplicate entry 'cotton-kurta'");
    }

    @Disabled("enable in Lab 2")
    @Test
    void aCategoryThatDoesNotExistIsRefusedByTheForeignKey() {
        ProductEntity chair = new ProductEntity("jpa-garden-chair", "Garden Chair", null, "Northfield", "garden",
                ProductStatus.DRAFT);

        assertThatThrownBy(() -> entities.persistAndFlush(chair))
                .hasMessageContaining("fk_products_category");
    }
}
