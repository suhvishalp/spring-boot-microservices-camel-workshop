package com.shopcentral.order.pricing.infrastructure;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.shopcentral.order.pricing.domain.PriceQuote;
import com.shopcentral.order.pricing.domain.Pricing;
import com.shopcentral.shared.domain.Money;
import com.shopcentral.shared.domain.NotFoundException;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * <strong>A STAND-IN, not a client.</strong> It prices four SKUs from a fixed list, in whatever currency it is
 * asked for, knows no discount and sends no request, so that order-service can start while the real client is
 * not written yet. Lab 3 deletes this class and makes {@link RestClientPricing} the {@link Pricing} bean.
 *
 * <p>You can tell which of the two priced an order: three kurtas and a speaker are 949,600 here and 789,412
 * once pricing-service is asked, because only pricing-service knows the discount rules.
 */
@Component
public class StandInPricing implements Pricing {

    /** Minor units, the same number for every currency: good enough to store an order, wrong as a price. */
    private static final Map<String, Long> UNIT_PRICES = Map.of(
            "KURTA-M", 149_900L,
            "SPEAKER-BLK", 499_900L,
            "BOOK-JAVA-PB", 69_900L,
            "RAINCOAT-M", 259_900L);

    public StandInPricing() {
        LoggerFactory.getLogger(StandInPricing.class)
                .warn("STAND-IN: quotes come from a fixed price list without discounts, pricing-service is not asked (until Lab 3)");
    }

    @Override
    public PriceQuote quote(String currencyCode, List<Item> items) {
        List<PriceQuote.Line> lines = new ArrayList<>();
        long subtotal = 0;
        for (Item item : items) {
            Long unitPrice = UNIT_PRICES.get(item.sku());
            if (unitPrice == null) {
                throw new NotFoundException("Price in " + currencyCode + " for SKU", item.sku());
            }
            long lineTotal = unitPrice * item.quantity();
            subtotal += lineTotal;
            lines.add(new PriceQuote.Line(item.sku(), item.quantity(), Money.of(currencyCode, unitPrice),
                    Money.of(currencyCode, lineTotal)));
        }
        return new PriceQuote(currencyCode, lines, Money.of(currencyCode, subtotal), Money.of(currencyCode, 0),
                Money.of(currencyCode, subtotal));
    }
}
