package com.shopcentral.catalog.product.api;

import java.util.List;

import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductStatus;

/** A product as the API shows it. The domain object can change without the JSON changing with it. */
public record ProductResponse(String key, String name, String description, String brand, String categoryKey,
                              ProductStatus status, List<VariantResponse> variants, List<String> categoryKeys) {

    public record VariantResponse(String sku, String name) {
    }

    public static ProductResponse from(Product product) {
        return new ProductResponse(product.key(), product.name(), product.description(), product.brand(),
                product.categoryKey(), product.status(),
                product.variants().stream().map(v -> new VariantResponse(v.sku(), v.name())).toList(),
                List.copyOf(product.categoryKeys()));
    }
}
