package com.shopcentral.pricing;

import java.util.Map;

import com.shopcentral.pricing.discount.domain.BasketThresholdRule;
import com.shopcentral.pricing.discount.domain.BulkQuantityRule;
import com.shopcentral.pricing.discount.domain.DiscountRule;
import com.shopcentral.pricing.discount.domain.PromotionRule;
import com.shopcentral.pricing.discount.infrastructure.PromotionSeed;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import tools.jackson.databind.json.JsonMapper;

/**
 * The discount rules as beans. The rules are plain domain classes that take settings, so they come from
 * {@code @Bean} methods. Each method name is the bean's name; {@code @Order} is the rule's place in the chain,
 * because a {@code List<DiscountRule>} is injected in that order.
 *
 * <p>The settings come from Spring's {@code Environment}, one {@code @Value} per setting: five property names
 * written as strings, no check of their values. Lab 3 replaces them with one typed, validated object.
 */
// TODO(lab-3.4): @EnableConfigurationProperties(PricingProperties.class); the two rules below take a
//  PricingProperties parameter instead of the @Value parameters; add the saleRule bean for the profile "sale".
@Configuration
public class PricingConfiguration {

    @Bean
    @Order(1)
    DiscountRule promotionRule(JsonMapper json) {
        return new PromotionRule(PromotionSeed.load(json));
    }

    @Bean
    @Order(2)
    DiscountRule bulkQuantityRule(@Value("${shopcentral.pricing.bulk.minimum-quantity}") int minimumQuantity,
                                  @Value("${shopcentral.pricing.bulk.percent}") int percent) {
        return new BulkQuantityRule(minimumQuantity, percent);
    }

    /** Last: it looks at what remains after the other rules. */
    @Bean
    @Order(3)
    DiscountRule basketThresholdRule(@Value("${shopcentral.pricing.basket.minimum.INR}") long minimumInr,
                                     @Value("${shopcentral.pricing.basket.minimum.GBP}") long minimumGbp,
                                     @Value("${shopcentral.pricing.basket.percent}") int percent) {
        return new BasketThresholdRule(Map.of("INR", minimumInr, "GBP", minimumGbp), percent);
    }
}
