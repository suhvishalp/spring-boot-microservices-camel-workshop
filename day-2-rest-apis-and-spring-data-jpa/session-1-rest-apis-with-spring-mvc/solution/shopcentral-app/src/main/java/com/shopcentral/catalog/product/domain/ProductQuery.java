package com.shopcentral.catalog.product.domain;

import java.util.Set;

/**
 * Which products, and which page of them.
 *
 * @param categoryKeys only products in one of these categories; empty for every category
 * @param status       only products in this status; {@code null} for every status
 * @param page         counted from 0
 */
public record ProductQuery(Set<String> categoryKeys, ProductStatus status, int page, int size) {

    public ProductQuery {
        categoryKeys = Set.copyOf(categoryKeys);
    }

    public boolean matches(Product product) {
        return (categoryKeys.isEmpty() || categoryKeys.contains(product.categoryKey()))
                && (status == null || status == product.status());
    }
}
