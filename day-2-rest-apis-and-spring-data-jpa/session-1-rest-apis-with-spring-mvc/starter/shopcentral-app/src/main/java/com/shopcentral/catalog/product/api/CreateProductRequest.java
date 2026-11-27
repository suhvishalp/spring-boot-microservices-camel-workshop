package com.shopcentral.catalog.product.api;

import com.shopcentral.catalog.product.domain.ProductDetails;
import com.shopcentral.catalog.product.domain.ProductStatus;

/** The body of {@code POST /api/products}. */
// TODO(lab-4.1): the constraints, the first line of the error contract. key: not blank, at most 64 characters,
//                lower-case words joined by hyphens. name: not blank, at most 120. description: at most 2000.
//                brand: not blank, at most 80. categoryKey: not blank. status: not null.
public record CreateProductRequest(
        String key,
        String name,
        String description,
        String brand,
        String categoryKey,
        ProductStatus status) {

    ProductDetails details() {
        return new ProductDetails(name, description, brand, categoryKey, status);
    }
}
