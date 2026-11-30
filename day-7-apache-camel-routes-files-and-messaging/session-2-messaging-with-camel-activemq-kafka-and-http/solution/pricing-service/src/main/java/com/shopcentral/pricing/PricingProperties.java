package com.shopcentral.pricing;

import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * {@code shopcentral.pricing.*}, bound once at start-up and checked: a percentage of 150 stops the application
 * with a message that names the property, instead of surfacing in a customer's basket.
 *
 * @param sale only set by the {@code sale} profile
 */
@ConfigurationProperties("shopcentral.pricing")
@Validated
public record PricingProperties(@NotNull @Valid Bulk bulk, @NotNull @Valid Basket basket, @Valid Sale sale) {

    /**
     * @param minimumQuantity units on one line from which the bulk discount applies
     */
    public record Bulk(@Min(2) int minimumQuantity, @Min(1) @Max(100) int percent) {
    }

    /**
     * @param minimum per currency code, the amount in minor units a basket must reach
     */
    public record Basket(@Min(1) @Max(100) int percent, @NotEmpty Map<String, Long> minimum) {
    }

    public record Sale(@Min(1) @Max(90) int percent) {
    }
}
