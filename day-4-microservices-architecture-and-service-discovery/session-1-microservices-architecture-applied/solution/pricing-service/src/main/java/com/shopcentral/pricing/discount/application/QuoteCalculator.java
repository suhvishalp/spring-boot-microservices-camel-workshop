package com.shopcentral.pricing.discount.application;

import java.util.ArrayList;
import java.util.List;

import com.shopcentral.pricing.discount.domain.Basket;
import com.shopcentral.pricing.discount.domain.Discount;
import com.shopcentral.pricing.discount.domain.DiscountRule;
import com.shopcentral.pricing.discount.domain.Quote;
import com.shopcentral.pricing.discount.domain.QuoteLine;
import com.shopcentral.shared.domain.Money;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

/**
 * Works out one quote, step by step. It <strong>remembers</strong> the lines and the discounts between the calls,
 * so one calculator serves exactly one quote: whoever needs a quote needs a calculator of their own.
 *
 * <p>That is why its scope is {@code prototype}: the container makes a new one every time it is asked. With the
 * default scope, singleton, every quote of every shopper would be added to the same lists.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public final class QuoteCalculator {

    private final List<QuoteLine> lines = new ArrayList<>();
    private final List<Discount> discounts = new ArrayList<>();
    private String currencyCode;

    public void start(String currencyCode) {
        this.currencyCode = currencyCode;
    }

    public void addLine(String sku, int quantity, Money unitPrice) {
        lines.add(new QuoteLine(sku, quantity, unitPrice));
    }

    public void apply(DiscountRule rule) {
        discounts.addAll(rule.apply(new Basket(currencyCode, List.copyOf(lines), subtotal(), discountTotal())));
    }

    public Quote toQuote() {
        Money subtotal = subtotal();
        Money discountTotal = discountTotal();
        return new Quote(currencyCode, List.copyOf(lines), List.copyOf(discounts), subtotal, discountTotal,
                subtotal.minus(discountTotal));
    }

    private Money subtotal() {
        return lines.stream().map(QuoteLine::lineTotal).reduce(Money.zero(currencyCode), Money::plus);
    }

    private Money discountTotal() {
        return discounts.stream().map(Discount::amount).reduce(Money.zero(currencyCode), Money::plus);
    }
}
