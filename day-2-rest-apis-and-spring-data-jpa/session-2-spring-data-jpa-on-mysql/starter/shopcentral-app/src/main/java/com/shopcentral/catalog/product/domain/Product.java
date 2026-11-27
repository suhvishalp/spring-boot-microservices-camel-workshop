package com.shopcentral.catalog.product.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** A product of the catalogue and its variants. Immutable: a change makes a new product. */
public record Product(String key, String name, String description, String brand, String categoryKey,
                      ProductStatus status, List<Variant> variants) {

    public Product {
        variants = variants == null ? List.of() : List.copyOf(variants);
    }

    public Optional<Variant> variant(String sku) {
        return variants.stream().filter(variant -> variant.sku().equals(sku)).findFirst();
    }

    /** This product with other details; the key and the variants stay. */
    public Product withDetails(ProductDetails details) {
        return new Product(key, details.name(), details.description(), details.brand(), details.categoryKey(),
                details.status(), variants);
    }

    /** This product with {@code variant} added, or put in the place of the variant with the same SKU. */
    public Product withVariant(Variant variant) {
        List<Variant> changed = new ArrayList<>(variants);
        changed.removeIf(existing -> existing.sku().equals(variant.sku()));
        changed.add(variant);
        return new Product(key, name, description, brand, categoryKey, status, changed);
    }
}
