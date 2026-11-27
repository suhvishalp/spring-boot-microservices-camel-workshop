package com.shopcentral.catalog.product.api;

import com.shopcentral.catalog.product.domain.ProductDetails;
import com.shopcentral.catalog.product.domain.ProductStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The body of {@code POST /api/products}. The constraints are the first line of the error contract. */
public record CreateProductRequest(
        @NotBlank @Size(max = 64)
        @Pattern(regexp = "[a-z0-9]+(-[a-z0-9]+)*", message = "must be lower-case words joined by hyphens")
        String key,
        @NotBlank @Size(max = 120) String name,
        @Size(max = 2000) String description,
        @NotBlank @Size(max = 80) String brand,
        @NotBlank String categoryKey,
        @NotNull ProductStatus status) {

    ProductDetails details() {
        return new ProductDetails(name, description, brand, categoryKey, status);
    }
}
