package com.shopcentral.pricing.price.domain;

import com.shopcentral.shared.domain.Money;

/** What one unit of a SKU costs in one currency. */
public record Price(String sku, Money amount) {
}
