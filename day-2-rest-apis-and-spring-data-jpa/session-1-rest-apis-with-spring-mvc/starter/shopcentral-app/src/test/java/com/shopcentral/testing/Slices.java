package com.shopcentral.testing;

import com.shopcentral.catalog.CatalogConfiguration;
import com.shopcentral.catalog.feed.application.SupplierFeedImporter;
import com.shopcentral.catalog.feed.infrastructure.SupplierFeedFile;
import com.shopcentral.catalog.product.infrastructure.InMemoryCategoryRepository;
import com.shopcentral.catalog.product.infrastructure.InMemoryProductRepository;
import com.shopcentral.pricing.PricingConfiguration;
import com.shopcentral.pricing.discount.application.DiscountRuleDirectory;
import com.shopcentral.pricing.discount.application.PricingService;
import com.shopcentral.pricing.discount.application.QuoteCalculator;
import com.shopcentral.pricing.price.infrastructure.InMemoryPriceRepository;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Small containers for tests that need a variation of the application (another profile, another setting, an
 * extra bean): one module's beans, {@code application.yml}, and nothing else. They start in milliseconds.
 */
public final class Slices {

    private Slices() {
    }

    /** Reads {@code application.yml} and the profile files, and auto-configures the {@code JsonMapper}. */
    public static ApplicationContextRunner base() {
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class));
    }

    /** The pricing module. */
    public static ApplicationContextRunner pricing() {
        return base().withUserConfiguration(PricingConfiguration.class, InMemoryPriceRepository.class,
                PricingService.class, QuoteCalculator.class, DiscountRuleDirectory.class);
    }

    /** The catalogue's products and the supplier feed. */
    public static ApplicationContextRunner catalogFeed() {
        return base().withUserConfiguration(CatalogConfiguration.class, InMemoryCategoryRepository.class,
                InMemoryProductRepository.class, SupplierFeedImporter.class, SupplierFeedFile.class);
    }
}
