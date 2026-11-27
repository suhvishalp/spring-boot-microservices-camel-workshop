package com.shopcentral.pricing.discount.application;

import java.util.List;
import java.util.function.Supplier;

import com.shopcentral.pricing.discount.domain.DiscountRule;
import com.shopcentral.pricing.discount.domain.Quote;
import com.shopcentral.pricing.price.domain.Price;
import com.shopcentral.pricing.price.domain.PriceRepository;
import com.shopcentral.shared.domain.InvalidRequestException;
import com.shopcentral.shared.domain.NotFoundException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Pricing's use cases, and the only way another module asks for a price. */
@Service
public final class PricingService {

    private final PriceRepository prices;
    private final List<DiscountRule> chain;
    private final Supplier<QuoteCalculator> calculators;

    /**
     * The constructor Spring uses; with two constructors it has to be told which. The {@code List} holds every
     * {@link DiscountRule} bean, in {@code @Order}. The {@code ObjectProvider} asks the container for a calculator
     * at every call: a {@code QuoteCalculator} parameter would be filled once, when this singleton is created.
     */
    @Autowired
    public PricingService(PriceRepository prices, List<DiscountRule> chain,
                          ObjectProvider<QuoteCalculator> calculators) {
        this(prices, chain, (Supplier<QuoteCalculator>) calculators::getObject);
    }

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

    // TODO(lab-4.3): delete the two hand-written checks; the controller's @Valid does them now.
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
