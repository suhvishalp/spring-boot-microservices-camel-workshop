package com.shopcentral.catalog.product.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A product of the catalogue and its variants. Immutable: a change makes a new product.
 *
 * @param categoryKey  the product's main category, the one a shopper finds it under first
 * @param categoryKeys every category the product is listed in; the main category is always one of them
 */
public record Product(String key, String name, String description, String brand, String categoryKey,
                      ProductStatus status, List<Variant> variants, Set<String> categoryKeys) {

    public Product {
        variants = variants == null ? List.of() : List.copyOf(variants);
        Set<String> all = new LinkedHashSet<>();
        all.add(categoryKey);
        if (categoryKeys != null) {
            all.addAll(new java.util.TreeSet<>(categoryKeys));      // the main category first, the others by key
        }
        categoryKeys = java.util.Collections.unmodifiableSet(all);
    }

    /** A product listed in its main category only. */
    public Product(String key, String name, String description, String brand, String categoryKey,
                   ProductStatus status, List<Variant> variants) {
        this(key, name, description, brand, categoryKey, status, variants, Set.of(categoryKey));
    }

    public Optional<Variant> variant(String sku) {
        return variants.stream().filter(variant -> variant.sku().equals(sku)).findFirst();
    }

    /** This product with other details; the key and the variants stay, and so do its other categories. */
    public Product withDetails(ProductDetails details) {
        Set<String> others = new LinkedHashSet<>(categoryKeys);
        others.remove(categoryKey);
        return new Product(key, details.name(), details.description(), details.brand(), details.categoryKey(),
                details.status(), variants, others);
    }

    /** This product listed in exactly these categories and its main category. */
    public Product withCategories(Set<String> keys) {
        return new Product(key, name, description, brand, categoryKey, status, variants, keys);
    }

    /** This product with {@code variant} added, or put in the place of the variant with the same SKU. */
    public Product withVariant(Variant variant) {
        List<Variant> changed = new ArrayList<>(variants);
        changed.removeIf(existing -> existing.sku().equals(variant.sku()));
        changed.add(variant);
        return new Product(key, name, description, brand, categoryKey, status, changed, categoryKeys);
    }

    /** This product without the variant with this SKU. */
    public Product withoutVariant(String sku) {
        List<Variant> changed = new ArrayList<>(variants);
        changed.removeIf(existing -> existing.sku().equals(sku));
        return new Product(key, name, description, brand, categoryKey, status, changed, categoryKeys);
    }
}
