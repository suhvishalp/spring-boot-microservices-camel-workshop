package com.shopcentral.catalog.product.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The body of {@code POST /api/products/{key}/variants}. */
public record AddVariantRequest(
        @NotBlank @Size(max = 64)
        @Pattern(regexp = "[A-Z0-9]+(-[A-Z0-9]+)*", message = "must be upper-case words joined by hyphens")
        String sku,
        @NotBlank @Size(max = 120) String name) {
}
