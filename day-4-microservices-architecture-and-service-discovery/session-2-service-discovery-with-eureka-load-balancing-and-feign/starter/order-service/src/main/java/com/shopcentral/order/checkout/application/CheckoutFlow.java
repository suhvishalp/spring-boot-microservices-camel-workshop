package com.shopcentral.order.checkout.application;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.shopcentral.order.cart.domain.Cart;
import com.shopcentral.order.catalog.domain.ProductLookup;
import com.shopcentral.order.catalog.domain.SkuInfo;
import com.shopcentral.order.catalog.domain.StoreInfo;
import com.shopcentral.order.catalog.domain.StoreLookup;
import com.shopcentral.order.checkout.domain.CheckoutFaults;
import com.shopcentral.order.inventory.domain.Inventory;
import com.shopcentral.order.inventory.domain.StockReservation;
import com.shopcentral.order.order.application.OrderDraft;
import com.shopcentral.order.order.application.OrderRecorder;
import com.shopcentral.order.order.domain.Order;
import com.shopcentral.order.order.domain.OrderAttemptLog;
import com.shopcentral.order.order.domain.OrderLine;
import com.shopcentral.order.order.domain.OrderRejectedException;
import com.shopcentral.order.pricing.domain.PriceQuote;
import com.shopcentral.order.pricing.domain.Pricing;
import com.shopcentral.shared.domain.InvalidRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * A checkout crosses four services, and there is no transaction that spans four databases. What there is: a
 * fixed order of steps, each a local transaction in one service, and for every step that changed something a
 * way to undo it, the <em>compensation</em>.
 *
 * <pre>
 * step 1  catalog-service    is the store known, are the SKUs on sale     reads only: nothing to undo
 * step 2  inventory-service  reserve the stock                            undo: release the reservation
 * step 3  pricing-service    the quote                                    reads only: nothing to undo
 * step 4  order-service      store the order (one local transaction)      the database rolls back by itself
 * </pre>
 *
 * The order is chosen. Reads that can refuse the checkout come first, so most failures cost nothing. The one
 * step with a side effect elsewhere comes as late as it can while still being before the order is written:
 * an order must not exist for stock that could not be held.
 *
 * <p>When step 3 or 4 fails, step 2 has already happened in another service's database. Nothing rolls that
 * back for us: this class does, by hand, and says in the audit trail what it did.
 */
@Service
public class CheckoutFlow {

    private static final Logger log = LoggerFactory.getLogger(CheckoutFlow.class);

    private final StoreLookup stores;
    private final ProductLookup products;
    private final Inventory inventory;
    private final Pricing pricing;
    private final OrderRecorder recorder;
    private final OrderAttemptLog attempts;
    private final CheckoutFaults faults;

    public CheckoutFlow(StoreLookup stores, ProductLookup products, Inventory inventory, Pricing pricing,
                        OrderRecorder recorder, OrderAttemptLog attempts, CheckoutFaults faults) {
        this.stores = stores;
        this.products = products;
        this.inventory = inventory;
        this.pricing = pricing;
        this.recorder = recorder;
        this.attempts = attempts;
        this.faults = faults;
    }

    /**
     * @param cart the cart the order comes from, or {@code null} for an order placed from a list of lines
     */
    public Order run(String storeKey, String email, List<Pricing.Item> items, Cart cart)
            throws OrderRejectedException {
        // Our name for this checkout. Inventory reserves under it, so asking twice reserves once.
        String checkoutId = UUID.randomUUID().toString();

        faults.at(1, "catalog");
        StoreInfo store = stores.find(storeKey);
        List<SkuInfo> skus = new ArrayList<>();
        for (Pricing.Item item : items) {
            SkuInfo sku = products.bySku(item.sku());
            if (!sku.onSale()) {
                throw new InvalidRequestException("'" + sku.lineName() + "' is not on sale");
            }
            skus.add(sku);
        }
        log.info("checkout {} step 1/4 catalog: store {} and {} SKU(s) are known and on sale", checkoutId,
                store.key(), skus.size());

        faults.at(2, "inventory");
        StockReservation reservation = inventory.reserve(checkoutId, items.stream()
                .map(item -> new Inventory.Item(item.sku(), item.quantity())).toList());
        log.info("checkout {} step 2/4 inventory: reservation {} holds the stock", checkoutId, reservation.id());

        // From here on there is something to undo.
        try {
            faults.at(3, "pricing");
            PriceQuote quote = pricing.quote(store.currencyCode(), items);
            log.info("checkout {} step 3/4 pricing: {} {} to pay", checkoutId, quote.total().centAmount(),
                    quote.total().currencyCode());

            faults.at(4, "order");
            Order order = recorder.record(draft(store, email, skus, quote, reservation), cart);
            log.info("checkout {} step 4/4 order: {} is stored", checkoutId, order.orderNumber());
            return order;
        } catch (RuntimeException | OrderRejectedException failure) {
            compensate(checkoutId, email, reservation, failure);
            throw failure;
        }
    }

    /**
     * The manual compensation: release what step 2 reserved. It can fail too, and then stock is held for an
     * order that does not exist. That must not be silent: it is logged as an error and written to the audit
     * trail as STRANDED, for a person (or, later, a retrying job) to release.
     */
    private void compensate(String checkoutId, String email, StockReservation reservation, Exception failure) {
        try {
            inventory.release(reservation.id());
            log.warn("checkout {} failed after step 2 ({}): compensated, reservation {} is released", checkoutId,
                    failure.getMessage(), reservation.id());
            attempts.record(email, "COMPENSATED", "reservation " + reservation.id() + " released");
        } catch (RuntimeException compensationFailure) {
            log.error("checkout {} failed after step 2 ({}) and the compensation failed too ({}): "
                            + "reservation {} is still held and has to be released by hand", checkoutId,
                    failure.getMessage(), compensationFailure.getMessage(), reservation.id());
            attempts.record(email, "STRANDED", "reservation " + reservation.id() + " is still held");
        }
    }

    private static OrderDraft draft(StoreInfo store, String email, List<SkuInfo> skus, PriceQuote quote,
                                    StockReservation reservation) {
        List<OrderLine> lines = new ArrayList<>();
        for (PriceQuote.Line line : quote.lines()) {
            String name = skus.stream().filter(sku -> sku.sku().equals(line.sku())).findFirst().orElseThrow()
                    .lineName();
            lines.add(new OrderLine(line.sku(), name, line.quantity(), line.unitPrice(), line.lineTotal()));
        }
        return new OrderDraft(store.key(), email, lines, quote.subtotal(), quote.discountTotal(), quote.total(),
                reservation.id());
    }
}
