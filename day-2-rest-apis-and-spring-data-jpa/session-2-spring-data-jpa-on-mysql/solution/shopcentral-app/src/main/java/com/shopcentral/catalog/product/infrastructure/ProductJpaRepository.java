package com.shopcentral.catalog.product.infrastructure;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.shopcentral.catalog.product.domain.ProductStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data writes the class. {@code JpaRepository} brings {@code save}, {@code findById}, {@code findAll},
 * {@code delete}, {@code count} and paging; the methods below add the queries of the catalogue.
 */
public interface ProductJpaRepository extends JpaRepository<ProductEntity, Long> {

    // Derived queries: the method name is the query.

    Optional<ProductEntity> findByProductKey(String productKey);

    boolean existsByProductKey(String productKey);

    Page<ProductEntity> findByStatus(ProductStatus status, Pageable pageable);

    List<ProductEntity> findByBrandIgnoreCaseOrderByNameAsc(String brand);

    long countByCategoryKey(String categoryKey);

    /** A derived query with a projection as its result: {@code select product_key, name, brand ...}. */
    List<ProductSummaryView> findSummariesByStatusOrderByNameAsc(ProductStatus status);

    // @Query: JPQL, written against the entities, for what a method name cannot say.

    /**
     * The catalogue's search, one page at a time. Every filter is optional. Spring Data adds the ordering and
     * the limit of the {@code Pageable}, and runs a second query to count.
     */
    @Query("""
            select p from ProductEntity p
            where (:status is null or p.status = :status)
              and (:anyCategory = true or p.categoryKey in :categoryKeys)
              and (:text is null or lower(p.name) like lower(concat('%', :text, '%')))
            """)
    Page<ProductEntity> search(@Param("status") ProductStatus status,
                               @Param("anyCategory") boolean anyCategory,
                               @Param("categoryKeys") Collection<String> categoryKeys,
                               @Param("text") String text,
                               Pageable pageable);

    /** Through the relationship: from the variant with this SKU to its product. */
    @Query("select v.product from VariantEntity v where v.sku = :sku")
    Optional<ProductEntity> findBySku(@Param("sku") String sku);

    @Query("select count(v) > 0 from VariantEntity v where v.sku = :sku")
    boolean existsBySku(@Param("sku") String sku);
}
