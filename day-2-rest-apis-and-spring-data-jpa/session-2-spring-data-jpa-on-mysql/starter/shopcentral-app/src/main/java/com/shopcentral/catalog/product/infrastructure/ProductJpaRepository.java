package com.shopcentral.catalog.product.infrastructure;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.shopcentral.catalog.product.domain.ProductStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

/**
 * Spring Data writes the class. {@code JpaRepository} brings {@code save}, {@code findById}, {@code findAll},
 * {@code delete}, {@code count} and paging; the methods below add the queries of the catalogue.
 *
 * <p>In the starter every method is a placeholder with a body, so that the tests compile. A lab step turns a
 * placeholder into a query by deleting {@code default} and the body: what is left is a declaration, and Spring
 * Data writes the query for it.
 */
@NoRepositoryBean       // TODO(lab-3.1): delete this line, so that Spring Data makes a bean of this interface
public interface ProductJpaRepository extends JpaRepository<ProductEntity, Long> {

    // TODO(lab-3.2): four derived queries: the method name is the query

    default Optional<ProductEntity> findByProductKey(String productKey) {
        throw new UnsupportedOperationException("TODO(lab-3.2)");
    }

    default boolean existsByProductKey(String productKey) {
        throw new UnsupportedOperationException("TODO(lab-3.2)");
    }

    default List<ProductEntity> findByBrandIgnoreCaseOrderByNameAsc(String brand) {
        throw new UnsupportedOperationException("TODO(lab-3.2)");
    }

    default long countByCategoryKey(String categoryKey) {
        throw new UnsupportedOperationException("TODO(lab-3.2)");
    }

    // TODO(lab-3.3): a derived query, one page at a time

    default Page<ProductEntity> findByStatus(ProductStatus status, Pageable pageable) {
        throw new UnsupportedOperationException("TODO(lab-3.3)");
    }

    // TODO(lab-3.4): a derived query with a projection as its result

    default List<ProductSummaryView> findSummariesByStatusOrderByNameAsc(ProductStatus status) {
        throw new UnsupportedOperationException("TODO(lab-3.4)");
    }

    // TODO(lab-3.5): the catalogue's search in JPQL with @Query and @Param; every filter is optional

    default Page<ProductEntity> search(ProductStatus status, boolean anyCategory, Collection<String> categoryKeys,
                                       String text, Pageable pageable) {
        throw new UnsupportedOperationException("TODO(lab-3.5)");
    }

    // TODO(lab-5.4): two @Query methods that go through the relationship, from a variant to its product

    default Optional<ProductEntity> findBySku(String sku) {
        return Optional.empty();
    }

    default boolean existsBySku(String sku) {
        return false;
    }
}
