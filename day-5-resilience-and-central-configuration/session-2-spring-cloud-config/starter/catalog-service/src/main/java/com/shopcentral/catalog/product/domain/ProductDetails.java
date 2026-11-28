package com.shopcentral.catalog.product.domain;

/** What can be said about a product when it is created or replaced: everything but its key and variants. */
public record ProductDetails(String name, String description, String brand, String categoryKey,
                             ProductStatus status) {
}
