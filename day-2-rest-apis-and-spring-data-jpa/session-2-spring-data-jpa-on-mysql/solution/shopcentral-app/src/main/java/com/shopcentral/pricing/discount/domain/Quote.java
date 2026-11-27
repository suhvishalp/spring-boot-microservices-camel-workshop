package com.shopcentral.pricing.discount.domain;

import java.util.List;

import com.shopcentral.shared.domain.Money;

/** The priced basket: every line, every discount with the rule that gave it, and what is left to pay. */
public record Quote(String currencyCode, List<QuoteLine> lines, List<Discount> discounts, Money subtotal,
                    Money discountTotal, Money total) {
}
