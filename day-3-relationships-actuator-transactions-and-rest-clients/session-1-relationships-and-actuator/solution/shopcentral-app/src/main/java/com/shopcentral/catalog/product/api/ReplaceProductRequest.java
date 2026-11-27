package com.shopcentral.catalog.product.api;

import com.shopcentral.catalog.product.domain.ProductDetails;
import com.shopcentral.catalog.product.domain.ProductStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The body of {@code PUT /api/products/{key}}: the whole product again, without its key (that is in the URI)
 * and without its variants.
 */
public record ReplaceProductRequest(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 2000) String description,
        @NotBlank @Size(max = 80) String brand,
        @NotBlank String categoryKey,
        @NotNull ProductStatus status) {

    ProductDetails details() {
        return new ProductDetails(name, description, brand, categoryKey, status);
    }
}
