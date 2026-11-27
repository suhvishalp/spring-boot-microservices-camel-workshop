package com.shopcentral.boot;

import static org.assertj.core.api.Assertions.assertThat;

import com.shopcentral.pricing.PricingProperties;
import com.shopcentral.pricing.discount.application.PricingService;
import com.shopcentral.pricing.discount.domain.DiscountRule;
import com.shopcentral.testing.Slices;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;

/** D1-S2 Lab 3 · customising configuration: {@code application.yml}, profiles, {@code @ConfigurationProperties}. */
@Disabled("enable in Lab 3")
class ConfigurationPropertiesTest {

    @Test
    void theSettingsOfApplicationYmlAreBoundToOneTypedObject() {
        Slices.pricing().run(context -> {
            PricingProperties properties = context.getBean(PricingProperties.class);

            assertThat(properties.bulk().minimumQuantity()).isEqualTo(3);
            assertThat(properties.bulk().percent()).isEqualTo(5);
            assertThat(properties.basket().minimum()).containsEntry("INR", 500_000L).containsEntry("GBP", 6_000L);
            assertThat(properties.sale()).isNull();
        });
    }

    @Test
    void aSettingFromOutsideWinsOverTheFileInAnySpelling() {
        // SHOPCENTRAL_PRICING_BULK_MINIMUMQUANTITY=2 in the environment binds to the same field.
        Slices.pricing().withPropertyValues("shopcentral.pricing.bulk.minimumQuantity=2").run(context ->
                assertThat(context.getBean(PricingProperties.class).bulk().minimumQuantity()).isEqualTo(2));
    }

    @Test
    void anInvalidSettingStopsTheStartAndTheMessageNamesTheProperty() {
        Slices.pricing().withPropertyValues("shopcentral.pricing.bulk.percent=150").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    .hasRootCauseInstanceOf(BindValidationException.class)
                    .hasStackTraceContaining("shopcentral.pricing")
                    .rootCause()
                    .hasMessageContaining("percent")
                    .hasMessageContaining("must be less than or equal to 100");
        });
    }

    @Test
    void withoutAProfileTheChainHasThreeRules() {
        Slices.pricing().run(context ->
                assertThat(context.getBean(PricingService.class).chain()).extracting(DiscountRule::key)
                        .containsExactly("promotion", "bulk-quantity", "basket-threshold"));
    }

    @Test
    void theSaleProfileAddsABeanAndItsSettingsFile() {
        Slices.pricing().withPropertyValues("spring.profiles.active=sale").run(context -> {
            // application-sale.yml was read because the profile is active ...
            assertThat(context.getBean(PricingProperties.class).sale().percent()).isEqualTo(20);
            // ... and the @Profile("sale") bean exists, first in the chain.
            assertThat(context.getBean(PricingService.class).chain()).extracting(DiscountRule::key)
                    .containsExactly("sale", "promotion", "bulk-quantity", "basket-threshold");
        });
    }

    @Test
    void theDevProfileOnlyChangesSettings() {
        Slices.pricing().withPropertyValues("spring.profiles.active=dev").run(context -> {
            assertThat(context.getEnvironment().getProperty("logging.level.com.shopcentral")).isEqualTo("DEBUG");
            assertThat(context.getEnvironment().getProperty("shopcentral.feed.file"))
                    .isEqualTo("feeds/northfield.json");
            assertThat(context.getBean(PricingService.class).chain()).hasSize(3);
        });
    }
}
