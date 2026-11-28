package com.shopcentral.order.pricing.domain;

import java.util.List;

import com.shopcentral.shared.domain.Money;

/** A quote as order-service reads it: the lines with their prices and the three sums. Discounts are pricing's business. */
public record PriceQuote(String currencyCode, List<Line> lines, Money subtotal, Money discountTotal, Money total) {

    public record Line(String sku, int quantity, Money unitPrice, Money lineTotal) {
    }
}
