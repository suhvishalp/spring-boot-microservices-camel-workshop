package com.shopcentral.jpa;

import static org.assertj.core.api.Assertions.assertThat;

import com.shopcentral.catalog.product.infrastructure.ProductEntity;
import com.shopcentral.catalog.product.infrastructure.ProductJpaRepository;
import com.shopcentral.catalog.product.infrastructure.VariantEntity;
import com.shopcentral.testing.JpaSliceTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceUnitUtil;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** D2-S2 Lab 5 · a first relationship: {@code @ManyToOne} and {@code @OneToMany}. */
@Disabled("enable in Lab 5")
@JpaSliceTest
class ProductVariantRelationshipTest {

    @Autowired
    ProductJpaRepository products;
    @Autowired
    EntityManager entityManager;
    @Autowired
    JdbcTemplate jdbc;

    @Test
    void aProductHasManyVariantsAndEachVariantHasItsOneProduct() {
        ProductEntity kurta = products.findByProductKey("cotton-kurta").orElseThrow();

        assertThat(kurta.getVariants()).extracting(VariantEntity::getSku)
                .containsExactly("KURTA-S", "KURTA-M", "KURTA-L");
        assertThat(kurta.getVariants()).allSatisfy(variant -> assertThat(variant.getProduct()).isSameAs(kurta));
    }

    @Test
    void theVariantsAreNotReadUntilSomeoneAsksForThem() {
        PersistenceUnitUtil util = entityManager.getEntityManagerFactory().getPersistenceUnitUtil();
        ProductEntity kurta = products.findByProductKey("cotton-kurta").orElseThrow();

        assertThat(util.isLoaded(kurta, "variants")).isFalse();      // @OneToMany is lazy by default
        kurta.getVariants().size();                                  // the second SELECT happens here
        assertThat(util.isLoaded(kurta, "variants")).isTrue();
    }

    @Test
    void theRelationshipIsOneForeignKeyOnTheManySide() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM variants v JOIN products p ON p.id = v.product_id "
                + "WHERE p.product_key = 'cotton-kurta'", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_schema = DATABASE() AND table_name = 'products'", String.class))
                .doesNotContain("variants", "variant_id");
    }

    @Test
    void aVariantAddedToTheProductIsInsertedWithItByCascade() {
        ProductEntity kurta = products.findByProductKey("cotton-kurta").orElseThrow();

        kurta.addVariant("KURTA-XL", "Size XL");     // no repository for variants, and no save call for this one
        products.flush();

        assertThat(skusOf("cotton-kurta")).isEqualTo(4);
        assertThat(products.findBySku("KURTA-XL")).containsSame(kurta);
    }

    @Test
    void aVariantTakenOutOfTheListIsDeleted() {
        ProductEntity kurta = products.findByProductKey("cotton-kurta").orElseThrow();

        kurta.removeVariant(kurta.getVariants().get(0));
        products.flush();

        assertThat(skusOf("cotton-kurta")).isEqualTo(2);
        assertThat(products.existsBySku("KURTA-S")).isFalse();
    }

    @Test
    void deletingAProductDeletesItsVariantsFirst() {
        ProductEntity kurta = products.findByProductKey("cotton-kurta").orElseThrow();

        products.delete(kurta);
        products.flush();

        assertThat(skusOf("cotton-kurta")).isZero();
        assertThat(products.existsBySku("KURTA-M")).isFalse();
    }

    @Test
    void aQueryCanWalkTheRelationshipFromTheVariantToItsProduct() {
        assertThat(products.findBySku("SPEAKER-BLU")).map(ProductEntity::getProductKey).contains("boom-speaker");
        assertThat(products.findBySku("NO-SUCH-SKU")).isEmpty();
    }

    private int skusOf(String productKey) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM variants v JOIN products p ON p.id = v.product_id "
                + "WHERE p.product_key = ?", Integer.class, productKey);
    }
}
