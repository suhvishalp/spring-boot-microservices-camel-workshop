package com.shopcentral.order.checkout.application;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.shopcentral.order.cart.domain.Cart;
import com.shopcentral.order.catalog.domain.ProductLookup;
import com.shopcentral.order.catalog.domain.SkuInfo;
import com.shopcentral.order.catalog.domain.StoreInfo;
import com.shopcentral.order.catalog.domain.StoreLookup;
import com.shopcentral.order.checkout.application.CheckoutProperties.WhenInventoryIsUnavailable;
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
import com.shopcentral.shared.domain.UpstreamException;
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
    private final CheckoutProperties properties;

    public CheckoutFlow(StoreLookup stores, ProductLookup products, Inventory inventory, Pricing pricing,
                        OrderRecorder recorder, OrderAttemptLog attempts, CheckoutFaults faults,
                        CheckoutProperties properties) {
        this.properties = properties;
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
        StockReservation reservation = reserve(checkoutId, email, items);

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
            if (reservation.confirmed()) {
                compensate(checkoutId, email, reservation, failure);
            }
            throw failure;
        }
    }

    /**
     * Step 2, and what happens when inventory-service cannot do its part (D5-S1). Not enough stock is an answer
     * and ends the checkout (a 409). No answer is something else, and there are two things to settle:
     *
     * <p><strong>Is stock held that we do not know of?</strong> After a timeout, yes, possibly: the request was
     * sent, and inventory may have reserved without our hearing of it. The reference is ours, so we can say
     * "release whatever you hold under it" without knowing an id. (After a refused connection, an error status
     * or an open circuit breaker there is nothing to release.)
     *
     * <p><strong>Does the shopper get an order?</strong> A business decision, and therefore a setting:
     * {@code shopcentral.checkout.when-inventory-is-unavailable}. {@code accept}: the order is taken without
     * a reservation and says so (status AWAITING_STOCK). {@code refuse}: 503 with {@code Retry-After}.
     */
    private StockReservation reserve(String checkoutId, String email, List<Pricing.Item> items) {
        try {
            StockReservation reservation = inventory.reserve(checkoutId, items.stream()
                    .map(item -> new Inventory.Item(item.sku(), item.quantity())).toList());
            log.info("checkout {} step 2/4 inventory: reservation {} holds the stock", checkoutId,
                    reservation.id());
            return reservation;
        } catch (UpstreamException unavailable) {
            if (unavailable.outcomeUnknown()) {
                releaseWhateverIsHeld(checkoutId, email);
            }
            if (properties.getWhenInventoryIsUnavailable() == WhenInventoryIsUnavailable.REFUSE) {
                throw unavailable;
            }
            log.warn("checkout {} step 2/4 inventory: NOT AVAILABLE ({}), the order goes on without a reservation",
                    checkoutId, unavailable.getMessage());
            attempts.record(email, "DEGRADED", "no reservation: " + unavailable.getMessage());
            return StockReservation.unconfirmed(checkoutId);
        }
    }

    /** After a reservation request without an answer: the stock may be held, and only the reference names it. */
    private void releaseWhateverIsHeld(String checkoutId, String email) {
        try {
            inventory.releaseByReference(checkoutId);
            log.warn("checkout {}: the reservation request got no answer; whatever was held under the reference "
                    + "is released", checkoutId);
        } catch (RuntimeException failure) {
            log.error("checkout {}: the reservation request got no answer and the release by reference failed "
                    + "too ({}): stock may still be held under reference {}", checkoutId, failure.getMessage(),
                    checkoutId);
            attempts.record(email, "STRANDED", "stock may still be held under reference " + checkoutId);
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
