package com.shopcentral.pricing.discount;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import com.shopcentral.pricing.discount.application.QuoteCalculator;
import com.shopcentral.pricing.discount.domain.BasketThresholdRule;
import com.shopcentral.pricing.discount.domain.BulkQuantityRule;
import com.shopcentral.pricing.discount.domain.Discount;
import com.shopcentral.pricing.discount.domain.DiscountRule;
import com.shopcentral.pricing.discount.domain.Promotion;
import com.shopcentral.pricing.discount.domain.PromotionRule;
import com.shopcentral.pricing.discount.domain.Quote;
import com.shopcentral.shared.domain.Money;
import org.junit.jupiter.api.Test;

/** The three rules, and why the order of the chain is part of the result. */
class DiscountChainTest {

    final DiscountRule promotion = new PromotionRule(List.of(new Promotion("SPEAKER-BLK", 10, "Festive offer")));
    final DiscountRule bulk = new BulkQuantityRule(3, 5);
    final DiscountRule threshold = new BasketThresholdRule(Map.of("INR", 500_000L), 10);

    @Test
    void aPromotionTakesItsPercentageOffTheLineOfItsSku() {
        Quote quote = quote(List.of(promotion), 1, 1);

        assertThat(quote.discounts()).containsExactly(
                new Discount("promotion", "Festive offer", "SPEAKER-BLK", Money.of("INR", 49_990)));
    }

    @Test
    void theBulkRuleNeedsTheMinimumQuantityOnOneLine() {
        assertThat(quote(List.of(bulk), 2, 1).discounts()).isEmpty();
        assertThat(quote(List.of(bulk), 3, 1).discountTotal()).isEqualTo(Money.of("INR", 22_485));
    }

    @Test
    void theThresholdRuleLooksAtWhatRemainsAfterTheRulesBeforeIt() {
        // 1 speaker at 4,999.00 and nothing else: 4,999.00 is below the minimum of 5,000.00.
        assertThat(quote(List.of(threshold), 0, 1).discounts()).isEmpty();
        // 3 kurtas and a speaker: 9,496.00, minus 499.90 and 224.85, leaves 8,771.25; 10% of that is 877.13.
        Quote quote = quote(List.of(promotion, bulk, threshold), 3, 1);

        assertThat(quote.discounts()).extracting(Discount::rule)
                .containsExactly("promotion", "bulk-quantity", "basket-threshold");
        assertThat(quote.discounts().get(2).amount()).isEqualTo(Money.of("INR", 87_713));
        assertThat(quote.total()).isEqualTo(Money.of("INR", 789_412));
    }

    @Test
    void theSameRulesInAnotherOrderGiveAnotherTotal() {
        Quote thresholdLast = quote(List.of(promotion, bulk, threshold), 3, 1);
        Quote thresholdFirst = quote(List.of(threshold, promotion, bulk), 3, 1);

        assertThat(thresholdFirst.total()).isNotEqualTo(thresholdLast.total());
        assertThat(thresholdFirst.discounts().get(0).amount()).isEqualTo(Money.of("INR", 94_960));
    }

    private static Quote quote(List<DiscountRule> chain, int kurtas, int speakers) {
        QuoteCalculator calculator = new QuoteCalculator();
        calculator.start("INR");
        if (kurtas > 0) {
            calculator.addLine("KURTA-M", kurtas, Money.of("INR", 149_900));
        }
        if (speakers > 0) {
            calculator.addLine("SPEAKER-BLK", speakers, Money.of("INR", 499_900));
        }
        chain.forEach(calculator::apply);
        return calculator.toQuote();
    }
}
