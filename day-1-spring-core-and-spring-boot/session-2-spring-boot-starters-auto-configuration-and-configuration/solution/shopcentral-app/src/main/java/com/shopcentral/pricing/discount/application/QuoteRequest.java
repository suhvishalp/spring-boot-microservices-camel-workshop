package com.shopcentral.pricing.discount.application;

import java.util.List;

/** What to price: SKUs and quantities, in one currency. */
public record QuoteRequest(String currencyCode, List<Line> lines) {

    public record Line(String sku, int quantity) {
    }
}
