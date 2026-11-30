package com.shopcentral.catalog.product.domain;

import java.util.Locale;
import java.util.Set;

/**
 * Which products, and which page of them.
 *
 * @param categoryKeys only products listed in one of these categories; empty for every category
 * @param status       only products in this status; {@code null} for every status
 * @param text         only products with this text in their name, in any case; {@code null} for all
 * @param page         counted from 0
 */
public record ProductQuery(Set<String> categoryKeys, ProductStatus status, String text, int page, int size) {

    public ProductQuery {
        categoryKeys = Set.copyOf(categoryKeys);
        text = text == null || text.isBlank() ? null : text.trim();
    }

    public boolean matches(Product product) {
        return (categoryKeys.isEmpty() || product.categoryKeys().stream().anyMatch(categoryKeys::contains))
                && (status == null || status == product.status())
                && (text == null || product.name().toLowerCase(Locale.ROOT).contains(text.toLowerCase(Locale.ROOT)));
    }
}
