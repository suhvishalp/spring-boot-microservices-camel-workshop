package com.shopcentral.order.order.application;

import java.util.ArrayList;
import java.util.List;

import com.shopcentral.order.cart.domain.Cart;
import com.shopcentral.order.cart.domain.CartRepository;
import com.shopcentral.order.catalog.domain.ProductLookup;
import com.shopcentral.order.catalog.domain.SkuInfo;
import com.shopcentral.order.catalog.domain.StoreInfo;
import com.shopcentral.order.catalog.domain.StoreLookup;
import com.shopcentral.order.order.domain.Order;
import com.shopcentral.order.order.domain.OrderAttempt;
import com.shopcentral.order.order.domain.OrderAttemptLog;
import com.shopcentral.order.order.domain.OrderEventLog;
import com.shopcentral.order.order.domain.OrderEventPublisher;
import com.shopcentral.order.order.domain.OrderLine;
import com.shopcentral.order.order.domain.OrderPlaced;
import com.shopcentral.order.order.domain.OrderRejectedException;
import com.shopcentral.order.order.domain.OrderRepository;
import com.shopcentral.order.pricing.domain.PriceQuote;
import com.shopcentral.order.pricing.domain.Pricing;
import com.shopcentral.shared.domain.ConflictException;
import com.shopcentral.shared.domain.InvalidRequestException;
import com.shopcentral.shared.domain.NotFoundException;
import org.springframework.stereotype.Service;

/**
 * Places an order, from a list of lines or from a cart. It needs three things from two other services: the
 * store's currency and the product names from catalog-service, the quote from pricing-service. Inside one
 * application these were three method calls; they are three HTTP requests now, behind the same kind of interface.
 *
 * <p><strong>Not {@code @Transactional}.</strong> A database transaction holds a connection for as long as it
 * is open, and a request to another service can take seconds. The remote calls come first, without a
 * transaction; the writing is one short transaction at the end ({@link OrderRecorder#record}).
 */
@Service
public class OrderService {

    private final StoreLookup stores;
    private final ProductLookup products;
    private final Pricing pricing;
    private final CartRepository carts;
    private final OrderRecorder recorder;
    private final OrderRepository orders;
    private final OrderAttemptLog attempts;
    private final OrderEventPublisher events;
    private final OrderEventLog eventLog;

    public OrderService(StoreLookup stores, ProductLookup products, Pricing pricing, CartRepository carts,
                        OrderRecorder recorder, OrderRepository orders, OrderAttemptLog attempts,
                        OrderEventPublisher events, OrderEventLog eventLog) {
        this.stores = stores;
        this.products = products;
        this.pricing = pricing;
        this.carts = carts;
        this.recorder = recorder;
        this.orders = orders;
        this.attempts = attempts;
        this.events = events;
        this.eventLog = eventLog;
    }

    /** An order from a list of lines. The command was validated where it came in (the controller's {@code @Valid}). */
    public Order place(PlaceOrderCommand command) throws OrderRejectedException {
        List<Pricing.Item> items = command.lines().stream()
                .map(line -> new Pricing.Item(line.sku(), line.quantity())).toList();
        return complete(prepare(command.storeKey(), command.email(), items), null);
    }

    /** An order from a cart; the cart is closed in the same transaction that stores the order. */
    public Order checkout(String cartId, String email) throws OrderRejectedException {
        Cart cart = carts.find(cartId).orElseThrow(() -> new NotFoundException("Cart", cartId));
        if (!cart.stillOpen()) {
            throw new ConflictException("Cart '" + cartId + "' is already checked out");
        }
        if (cart.lines().isEmpty()) {
            throw new InvalidRequestException("Cart '" + cartId + "' is empty");
        }
        List<Pricing.Item> items = cart.lines().stream()
                .map(line -> new Pricing.Item(line.sku(), line.quantity())).toList();
        return complete(prepare(cart.storeKey(), email, items), cart);
    }

    public Order get(String orderNumber) {
        return orders.findByNumber(orderNumber).orElseThrow(() -> new NotFoundException("Order", orderNumber));
    }

    public List<OrderPlaced> publishedEvents() {
        return eventLog.published();
    }

    public List<OrderAttempt> latestAttempts() {
        return attempts.latest(20);
    }

    /** The remote part: no transaction is open while the other services are asked. */
    private OrderDraft prepare(String storeKey, String email, List<Pricing.Item> items) {
        StoreInfo store = stores.find(storeKey);                                   // catalog-service
        List<SkuInfo> skus = new ArrayList<>();
        for (Pricing.Item item : items) {
            SkuInfo sku = products.bySku(item.sku());                              // catalog-service
            if (!sku.onSale()) {
                throw new InvalidRequestException("'" + sku.lineName() + "' is not on sale");
            }
            skus.add(sku);
        }
        PriceQuote quote = pricing.quote(store.currencyCode(), items);             // pricing-service
        List<OrderLine> lines = new ArrayList<>();
        for (PriceQuote.Line line : quote.lines()) {
            String name = skus.stream().filter(sku -> sku.sku().equals(line.sku())).findFirst().orElseThrow()
                    .lineName();
            lines.add(new OrderLine(line.sku(), name, line.quantity(), line.unitPrice(), line.lineTotal()));
        }
        return new OrderDraft(store.key(), email, lines, quote.subtotal(), quote.discountTotal(), quote.total());
    }

    /** The local part: one transaction, and the event only once it has committed. */
    private Order complete(OrderDraft draft, Cart cart) throws OrderRejectedException {
        Order order = recorder.record(draft, cart);
        events.publish(new OrderPlaced(order.orderNumber(), order.storeKey(), order.email(), order.total(),
                order.placedAt()));
        return order;
    }
}
