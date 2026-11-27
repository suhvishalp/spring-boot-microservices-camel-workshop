package com.shopcentral.pricing.discount;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.shopcentral.pricing.discount.application.PricingService;
import com.shopcentral.pricing.discount.application.QuoteCalculator;
import com.shopcentral.pricing.discount.application.QuoteRequest;
import com.shopcentral.pricing.discount.domain.Quote;
import com.shopcentral.pricing.price.infrastructure.InMemoryPriceRepository;
import com.shopcentral.shared.domain.Money;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** A calculator remembers its lines, so every quote needs a calculator of its own. */
class QuoteCalculatorTest {

    static final QuoteRequest ONE_BOOK = new QuoteRequest("GBP", List.of(new QuoteRequest.Line("BOOK-JAVA-PB", 1)));

    final InMemoryPriceRepository prices = new InMemoryPriceRepository(JsonMapper.builder().build());

    @Test
    void withANewCalculatorPerQuoteTwoQuotesDoNotMix() {
        PricingService pricing = new PricingService(prices, List.of(), QuoteCalculator::new);

        Quote first = pricing.quote(ONE_BOOK);
        Quote second = pricing.quote(ONE_BOOK);

        assertThat(first.total()).isEqualTo(Money.of("GBP", 999));
        assertThat(second.lines()).hasSize(1);
        assertThat(second.total()).isEqualTo(Money.of("GBP", 999));
    }

    @Test
    void withOneSharedCalculatorTheSecondQuoteContainsTheFirst() {
        QuoteCalculator shared = new QuoteCalculator();
        PricingService pricing = new PricingService(prices, List.of(), () -> shared);

        pricing.quote(ONE_BOOK);
        Quote second = pricing.quote(ONE_BOOK);

        // This is the bug to recognise later: one book was asked for, two are on the quote.
        assertThat(second.lines()).hasSize(2);
        assertThat(second.total()).isEqualTo(Money.of("GBP", 1998));
    }
}
