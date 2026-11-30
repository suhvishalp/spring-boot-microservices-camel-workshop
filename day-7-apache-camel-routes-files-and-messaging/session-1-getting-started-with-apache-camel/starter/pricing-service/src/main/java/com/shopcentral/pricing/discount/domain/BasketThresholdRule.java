package com.shopcentral.pricing.discount.domain;

import java.util.List;
import java.util.Map;

/**
 * Takes a percentage off the whole basket when what remains to pay reaches a minimum. It looks at what remains
 * after the rules before it, so it belongs at the end of the chain.
 */
public final class BasketThresholdRule implements DiscountRule {

    private final Map<String, Long> minimumByCurrency;
    private final int percent;

    public BasketThresholdRule(Map<String, Long> minimumByCurrency, int percent) {
        this.minimumByCurrency = Map.copyOf(minimumByCurrency);
        this.percent = percent;
    }

    @Override
    public String key() {
        return "basket-threshold";
    }

    @Override
    public String description() {
        return percent + "% off a basket that reaches the minimum";
    }

    @Override
    public List<Discount> apply(Basket basket) {
        Long minimum = minimumByCurrency.get(basket.currencyCode());
        if (minimum == null || !basket.remaining().isAtLeast(minimum)) {
            return List.of();
        }
        return List.of(new Discount(key(), description(), null, basket.remaining().percent(percent)));
    }
}
