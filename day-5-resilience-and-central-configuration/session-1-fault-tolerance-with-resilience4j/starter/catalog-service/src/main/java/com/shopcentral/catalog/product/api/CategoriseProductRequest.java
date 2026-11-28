package com.shopcentral.catalog.product.api;

import java.util.Set;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

/** The body of {@code PUT /api/products/{key}/categories}: every category the product is listed in. */
public record CategoriseProductRequest(@NotEmpty Set<@NotBlank String> categoryKeys) {
}
