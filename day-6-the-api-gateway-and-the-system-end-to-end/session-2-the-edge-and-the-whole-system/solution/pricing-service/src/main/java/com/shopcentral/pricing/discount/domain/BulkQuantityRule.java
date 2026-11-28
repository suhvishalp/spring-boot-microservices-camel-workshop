package com.shopcentral.pricing.discount.domain;

import java.util.List;

/** Takes a percentage off every line that has at least {@code minimumQuantity} units. */
public final class BulkQuantityRule implements DiscountRule {

    private final int minimumQuantity;
    private final int percent;

    public BulkQuantityRule(int minimumQuantity, int percent) {
        this.minimumQuantity = minimumQuantity;
        this.percent = percent;
    }

    @Override
    public String key() {
        return "bulk-quantity";
    }

    @Override
    public String description() {
        return percent + "% off a line of " + minimumQuantity + " or more";
    }

    @Override
    public List<Discount> apply(Basket basket) {
        return basket.lines().stream()
                .filter(line -> line.quantity() >= minimumQuantity)
                .map(line -> new Discount(key(), description(), line.sku(), line.lineTotal().percent(percent)))
                .toList();
    }
}
