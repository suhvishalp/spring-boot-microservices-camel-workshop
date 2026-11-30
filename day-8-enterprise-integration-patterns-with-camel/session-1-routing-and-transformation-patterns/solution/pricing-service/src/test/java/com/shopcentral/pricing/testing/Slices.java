package com.shopcentral.pricing.testing;

import com.shopcentral.pricing.PricingConfiguration;
import com.shopcentral.pricing.discount.application.DiscountRuleDirectory;
import com.shopcentral.pricing.discount.application.PricingService;
import com.shopcentral.pricing.discount.application.QuoteCalculator;
import com.shopcentral.pricing.testing.fake.InMemoryPriceRepository;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.autoconfigure.RefreshAutoConfiguration;

/**
 * Small containers for tests that need a variation of the service (another profile, another setting, an extra
 * bean): the pricing beans, {@code application.yml}, a fake for the prices, no database and no web server.
 * They start in milliseconds.
 */
public final class Slices {

    private Slices() {
    }

    public static ApplicationContextRunner pricing() {
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class,
                        // The refresh scope two of the rules live in (D5-S2).
                        RefreshAutoConfiguration.class))
                .withUserConfiguration(PricingConfiguration.class, InMemoryPriceRepository.class,
                        PricingService.class, QuoteCalculator.class, DiscountRuleDirectory.class);
    }
}
