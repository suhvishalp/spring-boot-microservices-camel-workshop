package com.shopcentral.catalog.product.domain;

/** A category of the catalogue; {@code parentKey} is {@code null} for a top-level category. */
public record Category(String key, String name, String parentKey) {
}
