package com.shopcentral.order.order.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import com.shopcentral.order.OrderProperties;
import com.shopcentral.order.cart.domain.Cart;
import com.shopcentral.order.cart.domain.CartRepository;
import com.shopcentral.order.order.domain.Order;
import com.shopcentral.order.order.domain.OrderAttemptLog;
import com.shopcentral.order.order.domain.OrderRejectedException;
import com.shopcentral.order.order.domain.OrderRepository;
import com.shopcentral.order.order.domain.OrderStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one local transaction of placing an order: everything that has to be written, written together or not
 * at all. It is a bean of its own so that {@code OrderService} calls it <em>through the proxy</em>; a
 * {@code @Transactional} method called from another method of the same class runs without a transaction.
 */
@Service
public class OrderRecorder {

    private final OrderRepository orders;
    private final CartRepository carts;
    private final OrderAttemptLog attempts;
    private final OrderProperties properties;
    private final Clock clock;

    public OrderRecorder(OrderRepository orders, CartRepository carts, OrderAttemptLog attempts,
                         OrderProperties properties, Clock clock) {
        this.orders = orders;
        this.carts = carts;
        this.attempts = attempts;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Stores the order and, when it came from a cart, closes the cart.
     *
     * <p><strong>Rollback rules.</strong> {@link OrderRejectedException} is checked. Without {@code rollbackFor}
     * the shopper would be told "rejected" while the order row and the closed cart were committed.
     *
     * <p><strong>Propagation.</strong> The repositories' own {@code @Transactional} methods (REQUIRED, the
     * default) join this transaction. {@code nextOrderNumber} is MANDATORY: it refuses to run without one.
     * {@code attempts.record} is REQUIRES_NEW: it suspends this transaction, commits in one of its own, and so
     * survives the rollback.
     *
     * @param cart the cart the order comes from, or {@code null}
     */
    @Transactional(rollbackFor = OrderRejectedException.class)
    public Order record(OrderDraft draft, Cart cart) throws OrderRejectedException {
        Instant now = clock.instant();
        if (cart != null) {
            carts.save(cart.checkedOut());      // fails with an optimistic-locking exception if the cart moved on
        }
        Order order = new Order(orders.nextOrderNumber(), draft.storeKey(), draft.email(), draft.lines(),
                draft.subtotal(), draft.discountTotal(), draft.total(),
                // Without a reservation the order is taken, not confirmed: see CheckoutFlow, step 2.
                draft.reservationId() != null ? OrderStatus.PLACED : OrderStatus.AWAITING_STOCK, now,
                draft.reservationId());
        orders.save(order);

        // Insert first, count afterwards: two orders placed at the same moment both see each other's row.
        long placedToday = orders.countByEmailSince(draft.email(), now.minus(Duration.ofHours(24)));
        if (placedToday > properties.dailyLimit()) {
            String reason = "More than " + properties.dailyLimit() + " orders in 24 hours for " + draft.email();
            attempts.record(draft.email(), "REJECTED", reason);
            throw new OrderRejectedException(reason);
        }
        attempts.record(draft.email(), "PLACED", order.orderNumber());
        return order;
    }
}
