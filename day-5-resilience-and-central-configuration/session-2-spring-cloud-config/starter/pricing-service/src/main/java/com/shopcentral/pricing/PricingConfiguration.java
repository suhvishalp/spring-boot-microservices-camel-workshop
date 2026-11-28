package com.shopcentral.pricing;

import com.shopcentral.pricing.discount.domain.BasketThresholdRule;
import com.shopcentral.pricing.discount.domain.BulkQuantityRule;
import com.shopcentral.pricing.discount.domain.DiscountRule;
import com.shopcentral.pricing.discount.domain.PromotionRule;
import com.shopcentral.pricing.discount.domain.SaleRule;
import com.shopcentral.pricing.discount.infrastructure.PromotionSeed;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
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

    // TODO(lab-4.1): this rule is built once, at start-up, from two settings, and keeps them for as long as the
    //  service runs. Put it and basketThresholdRule in the refresh scope, so that POST /actuator/refresh throws
    //  them away and they are built again when they are next used.
    // TODO(lab-4.2): ... and then give both the settings of that moment (settingsOfThisMoment, below), not the
    //  PricingProperties bean. RefreshScopeTest shows why.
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

    /**
     * {@code shopcentral.pricing.*} as the environment has it now. The {@code PricingProperties} <em>bean</em>
     * will not do for a rule that is rebuilt: it is a record, bound through its constructor once at start-up,
     * and a refresh does not make a new one. (A properties class with setters is bound again by a refresh;
     * order-service's {@code CheckoutProperties} is one.)
     */
    private static PricingProperties settingsOfThisMoment(Environment environment) {
        return Binder.get(environment).bind("shopcentral.pricing", PricingProperties.class).get();
    }
}
