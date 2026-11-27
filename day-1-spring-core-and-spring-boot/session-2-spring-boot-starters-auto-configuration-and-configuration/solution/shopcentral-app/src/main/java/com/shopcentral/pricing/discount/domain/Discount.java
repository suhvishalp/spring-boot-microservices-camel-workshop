package com.shopcentral.pricing.discount.domain;

import com.shopcentral.shared.domain.Money;

/** What one rule took off: from one line ({@code sku}) or from the basket as a whole ({@code sku} is null). */
public record Discount(String rule, String description, String sku, Money amount) {
}
