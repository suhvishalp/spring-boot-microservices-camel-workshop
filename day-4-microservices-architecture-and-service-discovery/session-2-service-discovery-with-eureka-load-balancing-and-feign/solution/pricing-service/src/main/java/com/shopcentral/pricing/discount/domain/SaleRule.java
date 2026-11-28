package com.shopcentral.pricing.discount.domain;

import java.util.List;

/** A sale: a percentage off everything in the basket. */
public final class SaleRule implements DiscountRule {

    private final int percent;

    public SaleRule(int percent) {
        this.percent = percent;
    }

    @Override
    public String key() {
        return "sale";
    }

    @Override
    public String description() {
        return "Sale: " + percent + "% off everything";
    }

    @Override
    public List<Discount> apply(Basket basket) {
        return List.of(new Discount(key(), description(), null, basket.remaining().percent(percent)));
    }
}
