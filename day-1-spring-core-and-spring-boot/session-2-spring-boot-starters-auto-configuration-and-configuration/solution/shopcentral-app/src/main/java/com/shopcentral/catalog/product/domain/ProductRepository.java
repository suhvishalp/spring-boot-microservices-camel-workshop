package com.shopcentral.catalog.product.domain;

import java.util.List;
import java.util.Optional;

public interface ProductRepository {

    List<Product> findAll();

    Optional<Product> findByKey(String key);

    /** The product that has a variant with this SKU. */
    Optional<Product> findBySku(String sku);

    /** Adds the product, or replaces the one with the same key. */
    void save(Product product);
}
