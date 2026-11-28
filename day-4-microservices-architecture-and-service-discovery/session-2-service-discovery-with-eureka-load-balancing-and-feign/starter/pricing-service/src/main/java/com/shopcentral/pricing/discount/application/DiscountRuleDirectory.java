package com.shopcentral.pricing.discount.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.shopcentral.pricing.discount.domain.DiscountRule;
import org.springframework.stereotype.Service;

/**
 * The discount rules by name. A {@code Map<String, DiscountRule>} is injected with every bean of that type, keyed
 * by <em>bean name</em>: nobody registers a rule here, a new {@code DiscountRule} bean simply appears.
 */
@Service
public final class DiscountRuleDirectory {

    /** One rule as the API shows it. */
    public record Entry(int position, String beanName, String key, String description) {
    }

    private final Map<String, DiscountRule> rulesByBeanName;
    private final PricingService pricing;

    public DiscountRuleDirectory(Map<String, DiscountRule> rulesByBeanName, PricingService pricing) {
        this.rulesByBeanName = rulesByBeanName;
        this.pricing = pricing;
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
