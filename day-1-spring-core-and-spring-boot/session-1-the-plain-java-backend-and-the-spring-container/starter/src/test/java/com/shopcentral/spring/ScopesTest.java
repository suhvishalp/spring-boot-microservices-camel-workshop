package com.shopcentral.spring;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.shopcentral.pricing.discount.application.PricingService;
import com.shopcentral.pricing.discount.application.QuoteCalculator;
import com.shopcentral.pricing.discount.application.QuoteRequest;
import com.shopcentral.pricing.discount.domain.Quote;
import com.shopcentral.pricing.price.domain.PriceRepository;
import com.shopcentral.shared.domain.Money;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** D1-S1 Lab 4 · scopes, and the stateful-singleton bug. */
@Disabled("enable in Lab 4")
class ScopesTest {

    static final QuoteRequest ONE_BOOK = new QuoteRequest("GBP", List.of(new QuoteRequest.Line("BOOK-JAVA-PB", 1)));

    static AnnotationConfigApplicationContext context;

    @BeforeAll
    static void start() {
        context = TestContext.start();
    }

    @AfterAll
    static void close() {
        context.close();
    }

    @Test
    void aBeanIsASingletonUnlessItSaysOtherwise() {
        assertThat(context.getBeanDefinition("pricingService").getScope())
                .isIn("", BeanDefinition.SCOPE_SINGLETON);
        assertThat(context.getBean(PricingService.class)).isSameAs(context.getBean(PricingService.class));
    }

    @Test
    void aPrototypeBeanIsNewEveryTimeItIsAskedFor() {
        assertThat(context.getBeanDefinition("quoteCalculator").isPrototype()).isTrue();
        assertThat(context.getBean(QuoteCalculator.class)).isNotSameAs(context.getBean(QuoteCalculator.class));
    }

    @Test
    void twoQuotesFromTheSingletonServiceDoNotMix() {
        PricingService pricing = context.getBean(PricingService.class);

        pricing.quote(ONE_BOOK);
        Quote second = pricing.quote(ONE_BOOK);

        assertThat(second.lines()).hasSize(1);
        assertThat(second.total()).isEqualTo(Money.of("GBP", 999));
    }

    @Test
    void theBugWithTheCalculatorAsASingletonTheSecondQuoteContainsTheFirst() {
        // The same classes, but the calculator registered with the default scope, as it is without @Scope.
        try (AnnotationConfigApplicationContext buggy = new AnnotationConfigApplicationContext()) {
            buggy.registerBean("quoteCalculator", QuoteCalculator.class,
                    definition -> definition.setScope(BeanDefinition.SCOPE_SINGLETON));
            buggy.refresh();
            PricingService pricing = new PricingService(context.getBean(PriceRepository.class), List.of(),
                    buggy.getBeanProvider(QuoteCalculator.class)::getObject);

            pricing.quote(ONE_BOOK);
            Quote second = pricing.quote(ONE_BOOK);

            assertThat(second.lines()).hasSize(2);
            assertThat(second.total()).isEqualTo(Money.of("GBP", 1998));
        }
    }

    /** A singleton that takes the calculator as a constructor parameter. */
    static class KeepsItsCalculator {
        final QuoteCalculator calculator;

        KeepsItsCalculator(QuoteCalculator calculator) {
            this.calculator = calculator;
        }
    }

    @Test
    void aPrototypeInjectedIntoASingletonIsCreatedOnceForThatSingleton() {
        try (AnnotationConfigApplicationContext small = new AnnotationConfigApplicationContext(
                QuoteCalculator.class, KeepsItsCalculator.class)) {
            // Prototype scope alone does not fix the bug: injection happens once, when the singleton is created.
            assertThat(small.getBean(KeepsItsCalculator.class).calculator)
                    .isSameAs(small.getBean(KeepsItsCalculator.class).calculator);
            // Asking the container each time does: that is what ObjectProvider.getObject() is for.
            assertThat(small.getBeanProvider(QuoteCalculator.class).getObject())
                    .isNotSameAs(small.getBeanProvider(QuoteCalculator.class).getObject());
        }
    }
}
