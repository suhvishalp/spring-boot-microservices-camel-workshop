package com.shopcentral.pricing.discount.application;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;

/** What to price: SKUs and quantities, in one currency. */
public record QuoteRequest(
        @NotBlank @Pattern(regexp = "[A-Z]{3}", message = "must be a three-letter currency code") String currencyCode,
        @NotEmpty List<@Valid Line> lines) {

    public record Line(@NotBlank String sku, @Min(1) int quantity) {
    }
}
