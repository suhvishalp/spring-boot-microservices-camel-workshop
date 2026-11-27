package com.shopcentral.pricing;

import com.shopcentral.pricing.discount.domain.BasketThresholdRule;
import com.shopcentral.pricing.discount.domain.BulkQuantityRule;
import com.shopcentral.pricing.discount.domain.DiscountRule;
import com.shopcentral.pricing.discount.domain.PromotionRule;
import com.shopcentral.pricing.discount.domain.SaleRule;
import com.shopcentral.pricing.discount.infrastructure.PromotionSeed;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import tools.jackson.databind.json.JsonMapper;

/**
 * The discount rules as beans. The rules are plain domain classes that take settings, so they come from
 * {@code @Bean} methods. Each method name is the bean's name; {@code @Order} is the rule's place in the chain,
 * because a {@code List<DiscountRule>} is injected in that order.
 */
@Configuration
@EnableConfigurationProperties(PricingProperties.class)
public class PricingConfiguration {

    /** Only when the profile {@code sale} is active: a fourth rule, in front of the others. */
    @Bean
    @Profile("sale")
    @Order(0)
    DiscountRule saleRule(PricingProperties properties) {
        return new SaleRule(properties.sale().percent());
    }

    @Bean
    @Order(1)
    DiscountRule promotionRule(JsonMapper json) {
        return new PromotionRule(PromotionSeed.load(json));
    }

    @Bean
    @Order(2)
    DiscountRule bulkQuantityRule(PricingProperties properties) {
        return new BulkQuantityRule(properties.bulk().minimumQuantity(), properties.bulk().percent());
    }

    /** Last: it looks at what remains after the other rules. */
    @Bean
    @Order(3)
    DiscountRule basketThresholdRule(PricingProperties properties) {
        return new BasketThresholdRule(properties.basket().minimum(), properties.basket().percent());
    }
}
