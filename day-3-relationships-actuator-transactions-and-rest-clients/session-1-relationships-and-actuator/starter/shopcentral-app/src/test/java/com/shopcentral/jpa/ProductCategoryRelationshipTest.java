package com.shopcentral.jpa;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import com.shopcentral.catalog.product.infrastructure.CategoryEntity;
import com.shopcentral.catalog.product.infrastructure.CategoryJpaRepository;
import com.shopcentral.catalog.product.infrastructure.ProductEntity;
import com.shopcentral.catalog.product.infrastructure.ProductJpaRepository;
import com.shopcentral.testing.JpaSliceTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

/** D3-S1 Lab 1 · {@code @ManyToMany}, the owning side, cascade and orphan removal. */
@Disabled("enable in Lab 1")
@JpaSliceTest
class ProductCategoryRelationshipTest {

    @Autowired
    ProductJpaRepository products;
    @Autowired
    CategoryJpaRepository categories;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    EntityManager entityManager;

    @Test
    void theV3MigrationListedEveryProductInItsMainCategoryAndTwoInASecondOne() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product_categories", Integer.class)).isEqualTo(12);
        assertThat(categoryKeysOf("cotton-kurta")).containsExactly("women");
        assertThat(categoryKeysOf("silk-scarf")).containsExactlyInAnyOrder("women", "men");
        assertThat(categoryKeysOf("denim-jacket")).containsExactlyInAnyOrder("men", "women");
    }

    @Test
    void theJoinTableHasNoEntityOnlyTwoForeignKeys() {
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_schema = DATABASE() AND table_name = 'product_categories' ORDER BY ordinal_position",
                String.class)).containsExactly("product_id", "category_id");
        assertThat(entityManager.getMetamodel().getEntities()).extracting(type -> type.getName())
                .containsExactlyInAnyOrder("ProductEntity", "VariantEntity", "CategoryEntity", "StoreEntity");
    }

    @Test
    void aChangeOnTheOwningSideIsWrittenToTheJoinTable() {
        ProductEntity kurta = products.findByProductKey("cotton-kurta").orElseThrow();
        CategoryEntity men = categories.findByCategoryKey("men").orElseThrow();

        kurta.getCategories().add(men);          // ProductEntity.categories carries @JoinTable: the owning side
        products.flush();

        assertThat(categoryKeysOf("cotton-kurta")).containsExactlyInAnyOrder("women", "men");
    }

    @Test
    void aChangeOnTheInverseSideAloneIsNotWritten() {
        ProductEntity kurta = products.findByProductKey("cotton-kurta").orElseThrow();
        CategoryEntity men = categories.findByCategoryKey("men").orElseThrow();

        men.getProducts().add(kurta);            // CategoryEntity.products is mappedBy: a view, not the owner
        categories.flush();

        assertThat(categoryKeysOf("cotton-kurta")).containsExactly("women");
    }

    @Test
    void theInverseSideReadsTheSameRows() {
        CategoryEntity women = categories.findByCategoryKey("women").orElseThrow();

        assertThat(women.getProducts()).extracting(ProductEntity::getProductKey)
                .containsExactlyInAnyOrder("cotton-kurta", "silk-scarf", "denim-jacket");
    }

    @Test
    void deletingAProductDeletesItsRowsOfTheJoinTableAndLeavesTheCategories() {
        ProductEntity scarf = products.findByProductKey("silk-scarf").orElseThrow();

        products.delete(scarf);
        products.flush();

        assertThat(categoryKeysOf("silk-scarf")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM categories", Integer.class)).isEqualTo(8);
        // The variants are different: they are part of the product (cascade = ALL), and went with it.
        assertThat(products.existsBySku("SCARF-RED")).isFalse();
    }

    @Test
    void takingACategoryOutOfTheSetDeletesTheRowNotTheCategory() {
        ProductEntity scarf = products.findByProductKey("silk-scarf").orElseThrow();

        scarf.listIn(List.of(categories.findByCategoryKey("women").orElseThrow()));
        products.flush();

        assertThat(categoryKeysOf("silk-scarf")).containsExactly("women");
        assertThat(categories.findByCategoryKey("men")).isPresent();
    }

    /** Orphan removal is for a part that cannot exist alone: a variant taken out of its product is deleted. */
    @Test
    void orphanRemovalDeletesAVariantThatLeftItsProduct() {
        ProductEntity kurta = products.findByProductKey("cotton-kurta").orElseThrow();

        kurta.removeVariant(kurta.getVariants().get(0));
        products.flush();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM variants WHERE sku = 'KURTA-S'", Integer.class)).isZero();
    }

    @Test
    void theSearchFindsAProductThroughAnyOfItsCategoriesAndOnlyOnce() {
        assertThat(products.search(null, false, Set.of("men"), null, PageRequest.of(0, 20)).getContent())
                .extracting(ProductEntity::getProductKey)
                .containsExactlyInAnyOrder("linen-shirt", "denim-jacket", "rain-jacket", "silk-scarf");
        assertThat(products.search(null, false, Set.of("men", "women"), null, PageRequest.of(0, 20))
                .getTotalElements()).isEqualTo(5);
    }

    private List<String> categoryKeysOf(String productKey) {
        return jdbc.queryForList("SELECT c.category_key FROM product_categories pc "
                + "JOIN products p ON p.id = pc.product_id JOIN categories c ON c.id = pc.category_id "
                + "WHERE p.product_key = ?", String.class, productKey);
    }
}
