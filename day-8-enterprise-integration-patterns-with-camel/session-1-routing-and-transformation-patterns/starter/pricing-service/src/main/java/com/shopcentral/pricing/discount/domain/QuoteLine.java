package com.shopcentral.pricing.discount.domain;

import com.shopcentral.shared.domain.Money;

public record QuoteLine(String sku, int quantity, Money unitPrice, Money lineTotal) {

    public QuoteLine(String sku, int quantity, Money unitPrice) {
        this(sku, quantity, unitPrice, unitPrice.times(quantity));
    }
}
