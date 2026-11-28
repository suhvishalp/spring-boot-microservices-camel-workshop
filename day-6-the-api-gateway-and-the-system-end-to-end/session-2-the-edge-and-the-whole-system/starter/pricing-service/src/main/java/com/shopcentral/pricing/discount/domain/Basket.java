package com.shopcentral.pricing.discount.domain;

import java.util.List;

import com.shopcentral.shared.domain.Money;

/**
 * What a rule sees: the lines, and what the rules before it in the chain already took off. That second number is
 * why the order of the chain matters.
 */
public record Basket(String currencyCode, List<QuoteLine> lines, Money subtotal, Money discountedSoFar) {

    /** What the shopper would pay if the chain stopped here. */
    public Money remaining() {
        return subtotal.minus(discountedSoFar);
    }
}
