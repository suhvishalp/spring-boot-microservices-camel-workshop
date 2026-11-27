package com.shopcentral.jpa;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import com.shopcentral.catalog.product.domain.ProductStatus;
import com.shopcentral.catalog.product.infrastructure.ProductEntity;
import com.shopcentral.catalog.product.infrastructure.ProductJpaRepository;
import com.shopcentral.catalog.product.infrastructure.ProductSummaryView;
import com.shopcentral.testing.JpaSliceTest;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/** D2-S2 Lab 3 · {@code JpaRepository}, derived queries, {@code @Query}, paging and projections. */
@Disabled("enable in Lab 3")
@JpaSliceTest
class ProductJpaRepositoryTest {

    static final Set<String> NO_CATEGORIES = Set.of("-");

    @Autowired
    ProductJpaRepository products;

    @Test
    void theInterfaceInheritsTheEverydayMethods() {
        assertThat(products.count()).isEqualTo(10);
        ProductEntity first = products.findAll(Sort.by("id")).get(0);
        assertThat(products.findById(first.getId())).containsSame(first);
    }

    @Test
    void aDerivedQueryIsItsMethodName() {
        assertThat(products.findByProductKey("cotton-kurta")).map(ProductEntity::getName).contains("Cotton Kurta");
        assertThat(products.findByProductKey("no-such-product")).isEmpty();
        assertThat(products.existsByProductKey("boom-speaker")).isTrue();
        assertThat(products.countByCategoryKey("men")).isEqualTo(3);
    }

    @Test
    void aDerivedQueryCanIgnoreCaseAndSort() {
        assertThat(products.findByBrandIgnoreCaseOrderByNameAsc("northfield")).extracting(ProductEntity::getName)
                .containsExactly("Denim Jacket", "Linen Shirt", "Rain Jacket");
    }

    @Test
    void aPageableTurnsAQueryIntoOnePageAndACount() {
        Page<ProductEntity> page = products.findByStatus(ProductStatus.PUBLISHED,
                PageRequest.of(0, 4, Sort.by("name")));

        assertThat(page.getContent()).extracting(ProductEntity::getName)
                .containsExactly("Boom Speaker", "Cast Iron Pan", "Chef's Knife", "Cotton Kurta");
        assertThat(page.getTotalElements()).isEqualTo(9);
        assertThat(page.getTotalPages()).isEqualTo(3);
        assertThat(page.hasNext()).isTrue();
    }

    @Test
    void theSearchQueryTakesEveryFilterOrNone() {
        PageRequest firstTwenty = PageRequest.of(0, 20, Sort.by("id"));

        assertThat(products.search(null, true, NO_CATEGORIES, null, firstTwenty).getTotalElements()).isEqualTo(10);
        assertThat(products.search(ProductStatus.PUBLISHED, false, Set.of("fashion", "women", "men"), null,
                firstTwenty).getContent()).extracting(ProductEntity::getProductKey)
                .containsExactly("cotton-kurta", "silk-scarf", "linen-shirt", "denim-jacket");
        assertThat(products.search(null, true, NO_CATEGORIES, "JACKET", firstTwenty).getContent())
                .extracting(ProductEntity::getProductKey).containsExactly("denim-jacket", "rain-jacket");
    }

    @Test
    void theSearchQueryIsPagedLikeAnyOther() {
        Page<ProductEntity> second = products.search(null, true, NO_CATEGORIES, null,
                PageRequest.of(1, 4, Sort.by("id")));

        assertThat(second.getContent()).extracting(ProductEntity::getProductKey)
                .containsExactly("rain-jacket", "boom-speaker", "studio-headphones", "cast-iron-pan");
        assertThat(second.getTotalPages()).isEqualTo(3);
    }

    @Test
    void aProjectionReadsThreeColumnsInsteadOfWholeEntities() {
        List<ProductSummaryView> drafts = products.findSummariesByStatusOrderByNameAsc(ProductStatus.DRAFT);

        assertThat(drafts).hasSize(1);
        assertThat(drafts.get(0)).isNotInstanceOf(ProductEntity.class);
        assertThat(drafts.get(0).getProductKey()).isEqualTo("rain-jacket");
        assertThat(drafts.get(0).getName()).isEqualTo("Rain Jacket");
        assertThat(drafts.get(0).getBrand()).isEqualTo("Northfield");
    }
}
