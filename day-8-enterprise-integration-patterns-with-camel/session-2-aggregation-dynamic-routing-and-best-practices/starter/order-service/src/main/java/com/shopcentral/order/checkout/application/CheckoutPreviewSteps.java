package com.shopcentral.order.checkout.application;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.shopcentral.order.OrderProperties;
import com.shopcentral.order.catalog.domain.ProductLookup;
import com.shopcentral.order.catalog.domain.SkuInfo;
import com.shopcentral.order.catalog.domain.StoreLookup;
import com.shopcentral.order.checkout.domain.CheckoutPreview;
import com.shopcentral.order.order.domain.OrderRepository;
import com.shopcentral.order.pricing.domain.PriceQuote;
import com.shopcentral.order.pricing.domain.Pricing;
import com.shopcentral.shared.domain.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The steps of a checkout preview, each one method from a preview to a preview: the read-only half of what
 * {@link CheckoutFlow} does, through the same ports. Nothing here knows in which order the steps run, or
 * whether all of them do: that is the routes' business (D8-S2 Labs 2 and 3). No Camel type in this class.
 *
 * <p>A step that finds the order would not be taken says so in the preview ({@code refused}) and does not
 * throw; a step that comes after a refusal has nothing left to find out and passes the preview on. A service
 * that cannot be asked is an exception, as everywhere.
 */
@Service
public class CheckoutPreviewSteps {

    private final StoreLookup stores;
    private final ProductLookup products;
    private final Pricing pricing;
    private final OrderRepository orders;
    private final OrderProperties orderProperties;
    private final Clock clock;

    public CheckoutPreviewSteps(StoreLookup stores, ProductLookup products, Pricing pricing,
                                OrderRepository orders, OrderProperties orderProperties, Clock clock) {
        this.stores = stores;
        this.products = products;
        this.pricing = pricing;
        this.orders = orders;
        this.orderProperties = orderProperties;
        this.clock = clock;
    }

    /** Is the store known, and what is its currency? */
    public CheckoutPreview store(CheckoutPreview preview) {
        CheckoutPreview here = preview.after("store");
        if (!preview.orderable()) {
            return here;
        }
        try {
            return here.withCurrency(stores.find(preview.storeKey()).currencyCode());
        } catch (NotFoundException unknown) {
            return here.refused("Store '" + preview.storeKey() + "' is not known");
        }
    }

    /** Are the SKUs known and on sale? */
    public CheckoutPreview catalog(CheckoutPreview preview) {
        CheckoutPreview here = preview.after("catalog");
        if (!preview.orderable()) {
            return here;
        }
        for (CheckoutPreview.Item item : preview.items()) {
            try {
                SkuInfo sku = products.bySku(item.sku());
                if (!sku.onSale()) {
                    here = here.refused("'" + sku.lineName() + "' is not on sale");
                }
            } catch (NotFoundException unknown) {
                here = here.refused("SKU '" + item.sku() + "' is not known");
            }
        }
        return here;
    }

    /** Has this address room for one more order today? Skipped, with a note, when no address was given. */
    @Transactional(readOnly = true)
    public CheckoutPreview limit(CheckoutPreview preview) {
        CheckoutPreview here = preview.after("limit");
        if (!preview.orderable()) {
            return here;
        }
        if (preview.email() == null || preview.email().isBlank()) {
            return here.withNote("The daily order limit was not checked: no e-mail address");
        }
        long placed = orders.countByEmailSince(preview.email(), clock.instant().minus(Duration.ofHours(24)));
        if (placed >= orderProperties.dailyLimit()) {
            return here.refused(preview.email() + " has placed " + placed + " orders in the last 24 hours; the "
                    + "limit is " + orderProperties.dailyLimit());
        }
        return here.withNote((orderProperties.dailyLimit() - placed) + " more order(s) today for "
                + preview.email());
    }

    /** What would it cost? Needs the currency, so the store step has to come before it. */
    public CheckoutPreview pricing(CheckoutPreview preview) {
        CheckoutPreview here = preview.after("pricing");
        if (!preview.orderable()) {
            return here;
        }
        if (preview.currencyCode() == null) {
            return here.refused("No price without a store: the pricing step came before the store step");
        }
        PriceQuote quote = pricing.quote(preview.currencyCode(), preview.items().stream()
                .map(item -> new Pricing.Item(item.sku(), item.quantity())).toList());
        List<CheckoutPreview.Line> lines = new ArrayList<>();
        for (PriceQuote.Line line : quote.lines()) {
            lines.add(new CheckoutPreview.Line(line.sku(), line.quantity(), line.unitPrice(), line.lineTotal()));
        }
        CheckoutPreview priced = here.withLines(lines, quote.total());
        return quote.discountTotal().centAmount() > 0
                ? priced.withNote("Discounts of " + quote.discountTotal().centAmount() + " "
                        + quote.discountTotal().currencyCode() + " are in the total")
                : priced;
    }

    /** The last word of a preview that would not be taken. */
    public CheckoutPreview refused(CheckoutPreview preview) {
        return preview.after("refused");
    }
}
