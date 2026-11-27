package com.shopcentral.pricing;

import java.util.Map;

/**
 * {@code shopcentral.pricing.*}, bound once at start-up and checked: a percentage of 150 stops the application
 * with a message that names the property, instead of surfacing in a customer's basket.
 *
 * @param sale only set by the {@code sale} profile
 */
// TODO(lab-3.3): bind this record to the prefix "shopcentral.pricing" and have it validated:
//  @ConfigurationProperties and @Validated here; @NotNull @Valid on bulk and basket, @Valid on sale;
//  @Min and @Max on the numbers, @NotEmpty on the map.
public record PricingProperties(Bulk bulk, Basket basket, Sale sale) {

    /**
     * @param minimumQuantity units on one line from which the bulk discount applies
     */
    public record Bulk(int minimumQuantity, int percent) {
    }

    /**
     * @param minimum per currency code, the amount in minor units a basket must reach
     */
    public record Basket(int percent, Map<String, Long> minimum) {
    }

    public record Sale(int percent) {
    }
}
