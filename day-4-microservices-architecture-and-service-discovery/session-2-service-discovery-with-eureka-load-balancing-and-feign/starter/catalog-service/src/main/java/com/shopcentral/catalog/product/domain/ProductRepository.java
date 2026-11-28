package com.shopcentral.catalog.product.domain;

import java.util.List;
import java.util.Optional;

import com.shopcentral.shared.domain.PageResult;

public interface ProductRepository {

    /** One page of the products that match, in a stable order. */
    PageResult<Product> find(ProductQuery query);

    /** Key, name and brand of the products in this status, by name. */
    List<ProductSummary> findSummaries(ProductStatus status);

    long countByStatus(ProductStatus status);

    Optional<Product> findByKey(String key);

    /** The product that has a variant with this SKU. */
    Optional<Product> findBySku(String sku);

    boolean existsByKey(String key);

    /** Whether any product has a variant with this SKU. */
    boolean existsBySku(String sku);

    /** Adds the product, or replaces the one with the same key. */
    void save(Product product);

    void deleteByKey(String key);
}
