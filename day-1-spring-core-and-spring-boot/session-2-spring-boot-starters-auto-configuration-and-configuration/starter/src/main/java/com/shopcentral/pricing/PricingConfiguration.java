package com.shopcentral.pricing;

import java.util.Map;

import com.shopcentral.pricing.discount.domain.BasketThresholdRule;
import com.shopcentral.pricing.discount.domain.BulkQuantityRule;
import com.shopcentral.pricing.discount.domain.DiscountRule;
import com.shopcentral.pricing.discount.domain.PromotionRule;
import com.shopcentral.pricing.discount.infrastructure.PromotionSeed;
import com.shopcentral.shared.config.AppConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import tools.jackson.databind.json.JsonMapper;

/**
 * The discount rules as beans. The rules are plain domain classes that take settings, so they come from
 * {@code @Bean} methods. Each method name is the bean's name; {@code @Order} is the rule's place in the chain,
 * because a {@code List<DiscountRule>} is injected in that order.
 */
@Configuration
public class PricingConfiguration {

    @Bean
    @Order(1)
    DiscountRule promotionRule(JsonMapper json) {
        return new PromotionRule(PromotionSeed.load(json));
    }

    @Bean
    @Order(2)
    DiscountRule bulkQuantityRule(AppConfig config) {
        return new BulkQuantityRule(
                config.getInt("shopcentral.pricing.bulk.minimum-quantity"),
                config.getInt("shopcentral.pricing.bulk.percent"));
    }

    /** Last: it looks at what remains after the other rules. */
    @Bean
    @Order(3)
    DiscountRule basketThresholdRule(AppConfig config) {
        return new BasketThresholdRule(
                Map.of("INR", config.getLong("shopcentral.pricing.basket.minimum.INR"),
                        "GBP", config.getLong("shopcentral.pricing.basket.minimum.GBP")),
                config.getInt("shopcentral.pricing.basket.percent"));
    }
}
