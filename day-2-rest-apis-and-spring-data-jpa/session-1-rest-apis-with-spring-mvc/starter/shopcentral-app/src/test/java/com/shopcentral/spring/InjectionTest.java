package com.shopcentral.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import com.shopcentral.catalog.store.application.StoreService;
import com.shopcentral.catalog.store.infrastructure.InMemoryStoreRepository;
import com.shopcentral.order.order.domain.OrderEventLog;
import com.shopcentral.order.order.domain.OrderEventPublisher;
import com.shopcentral.order.order.domain.OrderPlaced;
import com.shopcentral.order.order.infrastructure.LoggingOrderEventPublisher;
import com.shopcentral.order.order.infrastructure.OutboxOrderEventPublisher;
import com.shopcentral.pricing.discount.application.DiscountRuleDirectory;
import com.shopcentral.pricing.discount.application.PricingService;
import com.shopcentral.pricing.discount.domain.Basket;
import com.shopcentral.pricing.discount.domain.Discount;
import com.shopcentral.pricing.discount.domain.DiscountRule;
import com.shopcentral.shared.domain.Money;
import com.shopcentral.testing.ShopCentralTest;
import com.shopcentral.testing.Slices;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import tools.jackson.databind.json.JsonMapper;

/**
 * D1-S1 Lab 3 · injection: constructor or field {@code @Autowired}, {@code @Primary} and {@code @Qualifier}, a
 * {@code List} and a {@code Map} of beans for the discount-rule chain.
 */
@ShopCentralTest
class InjectionTest {

    @Autowired
    ApplicationContext context;

    @Test
    void theChainIsAnInjectedListInTheOrderOfTheOrderAnnotations() {
        assertThat(context.getBean(PricingService.class).chain()).extracting(DiscountRule::key)
                .containsExactly("promotion", "bulk-quantity", "basket-threshold");
    }

    @Test
    void anInjectedMapHasEveryBeanOfTheTypeUnderItsBeanName() {
        DiscountRuleDirectory directory = context.getBean(DiscountRuleDirectory.class);

        assertThat(context.getBeansOfType(DiscountRule.class))
                .containsOnlyKeys("promotionRule", "bulkQuantityRule", "basketThresholdRule");
        assertThat(directory.byBeanName("bulkQuantityRule").key()).isEqualTo("bulk-quantity");
        assertThat(directory.byBeanName("noSuchRule")).isNull();
    }

    @Test
    void aNewRuleBeanJoinsTheChainWithoutAnyClassBeingEdited() {
        DiscountRule oneRupeeOff = new DiscountRule() {
            public String key() {
                return "one-off";
            }

            public String description() {
                return "One minor unit off, for the test";
            }

            public List<Discount> apply(Basket basket) {
                return List.of(new Discount(key(), description(), null, Money.of(basket.currencyCode(), 1)));
            }
        };
        Slices.pricing().withBean("oneOffRule", DiscountRule.class, () -> oneRupeeOff).run(extended -> {
            // No @Order: the new rule has the lowest precedence and goes to the end of the chain.
            assertThat(extended.getBean(PricingService.class).chain()).extracting(DiscountRule::key)
                    .containsExactly("promotion", "bulk-quantity", "basket-threshold", "one-off");
            assertThat(extended.getBean(DiscountRuleDirectory.class).inChainOrder()).hasSize(4);
        });
    }

    @Test
    void ofTwoPublishersThePrimaryOneIsInjectedAndTheOtherIsAskedForByName() {
        OrderEventPublisher injected = context.getBean(OrderEventPublisher.class);

        assertThat(context.getBeansOfType(OrderEventPublisher.class))
                .containsOnlyKeys("loggingOrderEventPublisher", "outboxOrderEventPublisher");
        assertThat(injected).isInstanceOf(OutboxOrderEventPublisher.class);
        assertThat(context.getBean("loggingOrderEventPublisher")).isInstanceOf(LoggingOrderEventPublisher.class);

        // The outbox publisher was given the logging one (the @Qualifier), not itself: publishing ends.
        injected.publish(new OrderPlaced("SC-TEST", "in", "asha@example.com", Money.of("INR", 100), null));
        assertThat(context.getBean(OrderEventLog.class).published()).extracting(OrderPlaced::orderNumber)
                .contains("SC-TEST");
    }

    /** Needs one publisher. Not a component: the test registers it by hand. */
    static class NeedsAPublisher {
        final OrderEventPublisher publisher;

        NeedsAPublisher(OrderEventPublisher publisher) {
            this.publisher = publisher;
        }
    }

    /** A second publisher that is neither primary nor qualified. */
    static class AnotherPublisher implements OrderEventPublisher {
        @Override
        public void publish(OrderPlaced event) {
        }
    }

    @Test
    void twoCandidatesAndNoPrimaryStopTheContainerAndTheMessageNamesBoth() {
        assertThatThrownBy(() -> new AnnotationConfigApplicationContext(
                LoggingOrderEventPublisher.class, AnotherPublisher.class, NeedsAPublisher.class))
                .hasRootCauseInstanceOf(NoUniqueBeanDefinitionException.class)
                .rootCause()
                .hasMessageContaining("expected single matching bean but found 2")
                .hasMessageContaining("loggingOrderEventPublisher");
    }

    /** Field injection: short to write, and the dependency is invisible from outside. */
    static class WithFieldInjection {
        @Autowired
        StoreService stores;
    }

    @Test
    void fieldInjectionWorksInTheContainerAndLeavesNullOutsideIt() {
        try (AnnotationConfigApplicationContext small = new AnnotationConfigApplicationContext()) {
            small.registerBean(JsonMapper.class, () -> JsonMapper.builder().build());
            small.register(InMemoryStoreRepository.class, StoreService.class, WithFieldInjection.class);
            small.refresh();
            assertThat(small.getBean(WithFieldInjection.class).stores).isNotNull();
        }
        // Created with new, as a unit test would: nothing tells you a StoreService is needed, and nothing sets it.
        assertThat(new WithFieldInjection().stores).isNull();
    }
}
