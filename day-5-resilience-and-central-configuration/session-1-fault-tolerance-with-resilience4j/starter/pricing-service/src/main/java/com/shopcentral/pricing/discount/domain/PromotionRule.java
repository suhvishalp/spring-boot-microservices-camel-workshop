package com.shopcentral.pricing.discount.domain;

import java.util.ArrayList;
import java.util.List;

/** Takes a percentage off the lines whose SKU is on promotion. */
public final class PromotionRule implements DiscountRule {

    private final List<Promotion> promotions;

    public PromotionRule(List<Promotion> promotions) {
        this.promotions = List.copyOf(promotions);
    }

    @Override
    public String key() {
        return "promotion";
    }

    @Override
    public String description() {
        return promotions.size() + " SKUs on promotion";
    }

    @Override
    public List<Discount> apply(Basket basket) {
        List<Discount> discounts = new ArrayList<>();
        for (QuoteLine line : basket.lines()) {
            for (Promotion promotion : promotions) {
                if (promotion.sku().equals(line.sku())) {
                    discounts.add(new Discount(key(), promotion.name(), line.sku(),
                            line.lineTotal().percent(promotion.percent())));
                }
            }
        }
        return discounts;
    }
}
