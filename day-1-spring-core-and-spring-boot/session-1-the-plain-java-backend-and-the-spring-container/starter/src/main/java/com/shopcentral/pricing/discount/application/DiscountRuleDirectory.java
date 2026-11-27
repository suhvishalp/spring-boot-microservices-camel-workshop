package com.shopcentral.pricing.discount.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.shopcentral.pricing.discount.domain.DiscountRule;

/**
 * The discount rules by name, for {@code GET /api/pricing/discount-rules}. Nobody registers a rule here: the map
 * holds every {@code DiscountRule} bean under its bean name.
 */
// TODO(lab-3.5): @Service
public final class DiscountRuleDirectory {

    /** One rule as the API shows it. */
    public record Entry(int position, String beanName, String key, String description) {
    }

    private final Map<String, DiscountRule> rulesByBeanName;
    private final PricingService pricing;

    // TODO(lab-3.5): replace this constructor by one that takes a Map<String, DiscountRule> and the PricingService
    public DiscountRuleDirectory() {
        this.rulesByBeanName = Map.of();
        this.pricing = null;
    }

    /** The rule registered under this bean name, or {@code null}. */
    public DiscountRule byBeanName(String beanName) {
        return rulesByBeanName.get(beanName);
    }

    /** The rules in the order of the chain, each with the name of its bean. */
    public List<Entry> inChainOrder() {
        List<Entry> entries = new ArrayList<>();
        for (DiscountRule rule : pricing.chain()) {
            String beanName = rulesByBeanName.entrySet().stream()
                    .filter(entry -> entry.getValue() == rule)
                    .map(Map.Entry::getKey).findFirst().orElse("?");
            entries.add(new Entry(entries.size() + 1, beanName, rule.key(), rule.description()));
        }
        return entries;
    }
}
