package com.shopcentral.pricing;

import java.util.List;
import java.util.Map;

import com.shopcentral.pricing.discount.application.PricingService;
import com.shopcentral.pricing.discount.application.QuoteCalculator;
import com.shopcentral.pricing.discount.domain.BasketThresholdRule;
import com.shopcentral.pricing.discount.domain.BulkQuantityRule;
import com.shopcentral.pricing.discount.domain.DiscountRule;
import com.shopcentral.pricing.discount.domain.PromotionRule;
import com.shopcentral.pricing.discount.infrastructure.PromotionSeed;
import com.shopcentral.pricing.price.domain.PriceRepository;
import com.shopcentral.shared.config.AppConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import tools.jackson.databind.json.JsonMapper;

/** Pricing's part of the description of the application. */
// TODO(lab-2.4): make this class a @Configuration (the imports you will need today are already in this file)
public class PricingConfiguration {

    // TODO(lab-2.4): a @Bean method pricingService(PriceRepository, JsonMapper, AppConfig) that builds the discount
    //                chain exactly as ShopCentralApplication.start does today

    // TODO(lab-3.3): replace pricingService(...) by three @Bean methods, one per rule, each with @Order
}
