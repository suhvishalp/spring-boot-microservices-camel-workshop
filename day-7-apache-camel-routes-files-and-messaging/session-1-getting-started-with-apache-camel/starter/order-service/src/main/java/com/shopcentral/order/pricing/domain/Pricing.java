package com.shopcentral.order.pricing.domain;

import java.util.List;

/** The way to pricing. */
public interface Pricing {

    /** What to price. */
    record Item(String sku, int quantity) {
    }

    /** @throws com.shopcentral.shared.domain.NotFoundException when a SKU has no price in this currency */
    PriceQuote quote(String currencyCode, List<Item> items);
}
