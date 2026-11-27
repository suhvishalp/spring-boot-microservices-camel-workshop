package com.shopcentral.catalog.product.api;

import com.shopcentral.catalog.product.domain.ProductDetails;
import com.shopcentral.catalog.product.domain.ProductStatus;

/**
 * The body of {@code PUT /api/products/{key}}: the whole product again, without its key (that is in the URI)
 * and without its variants.
 */
// TODO(lab-4.1): the same constraints as CreateProductRequest, without the key.
public record ReplaceProductRequest(
        String name,
        String description,
        String brand,
        String categoryKey,
        ProductStatus status) {

    ProductDetails details() {
        return new ProductDetails(name, description, brand, categoryKey, status);
    }
}
