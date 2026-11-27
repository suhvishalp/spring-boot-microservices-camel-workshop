package com.shopcentral.pricing.discount.application;

import java.util.List;
import java.util.function.Supplier;

import com.shopcentral.pricing.discount.domain.DiscountRule;
import com.shopcentral.pricing.discount.domain.Quote;
import com.shopcentral.pricing.price.domain.Price;
import com.shopcentral.pricing.price.domain.PriceRepository;
import com.shopcentral.shared.domain.InvalidRequestException;
import com.shopcentral.shared.domain.NotFoundException;

/** Pricing's use cases, and the only way another module asks for a price. */
// TODO(lab-3.4): @Service
public final class PricingService {

    private final PriceRepository prices;
    private final List<DiscountRule> chain;
    private final Supplier<QuoteCalculator> calculators;

    // TODO(lab-3.4): a second constructor for the container, with @Autowired: (PriceRepository, List<DiscountRule>)
    // TODO(lab-4.1): give that constructor a third parameter, the QuoteCalculator bean, and watch what happens
    // TODO(lab-4.3): make the third parameter an ObjectProvider<QuoteCalculator>

    /**
     * For plain Java, without a container.
     *
     * @param chain       the discount rules, in the order they are applied
     * @param calculators gives a new calculator for every quote
     */
    public PricingService(PriceRepository prices, List<DiscountRule> chain, Supplier<QuoteCalculator> calculators) {
        this.prices = prices;
        this.chain = List.copyOf(chain);
        this.calculators = calculators;
    }

    /** The discount rules, in the order they are applied. */
    public List<DiscountRule> chain() {
        return chain;
    }

    public Price price(String sku, String currencyCode) {
        return prices.find(sku, currencyCode)
                .orElseThrow(() -> new NotFoundException("Price in " + currencyCode + " for SKU", sku));
    }

    public Quote quote(QuoteRequest request) {
        if (request.currencyCode() == null || request.lines() == null || request.lines().isEmpty()) {
            throw new InvalidRequestException("A quote needs a currencyCode and at least one line");
        }
        QuoteCalculator calculator = calculators.get();
        calculator.start(request.currencyCode());
        for (QuoteRequest.Line line : request.lines()) {
            if (line.quantity() < 1) {
                throw new InvalidRequestException("The quantity of " + line.sku() + " must be 1 or more");
            }
            calculator.addLine(line.sku(), line.quantity(), price(line.sku(), request.currencyCode()).amount());
        }
        chain.forEach(calculator::apply);
        return calculator.toQuote();
    }
}
