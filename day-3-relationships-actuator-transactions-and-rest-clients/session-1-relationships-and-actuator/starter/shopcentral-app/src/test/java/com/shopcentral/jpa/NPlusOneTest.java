package com.shopcentral.jpa;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductQuery;
import com.shopcentral.catalog.product.infrastructure.JpaProductRepository;
import com.shopcentral.catalog.product.infrastructure.ProductEntity;
import com.shopcentral.catalog.product.infrastructure.ProductJpaRepository;
import com.shopcentral.shared.domain.PageResult;
import com.shopcentral.testing.JpaSliceTest;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.TestPropertySource;

/**
 * D3-S1 Lab 2 · the N+1 problem, caught and fixed. Hibernate counts the statements it prepares
 * ({@code hibernate.generate_statistics}); a test that asserts on that number fails the day somebody brings the
 * N+1 back, long before a user notices a slow page.
 */
@Disabled("enable in Lab 2")
@JpaSliceTest
@Import(JpaProductRepository.class)
@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.generate_statistics=true",
        // Statistics also log a summary per session; not needed here.
        "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=WARN"})
class NPlusOneTest {

    @Autowired
    ProductJpaRepository jpa;
    @Autowired
    JpaProductRepository repository;
    @Autowired
    EntityManager entityManager;

    Statistics statistics;

    @BeforeEach
    void startCounting() {
        statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        entityManager.clear();      // nothing cached: every read has to go to the database
        statistics.clear();
    }

    /** The problem: one statement for the ten products, and then one more for each product's variants. */
    @Test
    void walkingALazyCollectionProductByProductCostsOneStatementPerProduct() {
        List<ProductEntity> products = jpa.findAll(Sort.by("id"));
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);

        int variants = products.stream().mapToInt(product -> product.getVariants().size()).sum();

        assertThat(variants).isEqualTo(20);
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1 + 10);
    }

    /** The fix: the variants of all ten products in one statement. */
    @Test
    void aJoinFetchReadsTheVariantsOfEveryProductInOneStatement() {
        List<ProductEntity> products = jpa.findAll(Sort.by("id"));
        jpa.fetchVariantsOf(products);

        int variants = products.stream().mapToInt(product -> product.getVariants().size()).sum();

        assertThat(variants).isEqualTo(20);
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
    }

    /** What the API uses. The number must not depend on how many products are on the page. */
    @Test
    void theProductListCostsTheSameNumberOfStatementsForTwoProductsAsForTen() {
        long forTwo = statementsFor(new ProductQuery(Set.of(), null, null, 0, 2));
        long forTen = statementsFor(new ProductQuery(Set.of(), null, null, 0, 10));

        // The page, its count (skipped when the page is the last one), the variants, the categories.
        assertThat(forTwo).isEqualTo(4);
        assertThat(forTen).isBetween(3L, 4L);
    }

    @Test
    void theListStillCarriesVariantsAndCategories() {
        PageResult<Product> page = repository.find(new ProductQuery(Set.of("men"), null, null, 0, 10));

        assertThat(page.items()).extracting(Product::key)
                .containsExactly("silk-scarf", "linen-shirt", "denim-jacket", "rain-jacket");
        assertThat(page.items().get(0).variants()).hasSize(2);
        assertThat(page.items().get(0).categoryKeys()).containsExactly("women", "men");     // the main category first
    }

    private long statementsFor(ProductQuery query) {
        entityManager.clear();
        statistics.clear();
        repository.find(query);
        return statistics.getPrepareStatementCount();
    }
}
