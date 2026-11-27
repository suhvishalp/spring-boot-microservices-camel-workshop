package com.shopcentral.order.order.application;

import java.util.List;

import com.shopcentral.order.cart.domain.Cart;
import com.shopcentral.order.cart.domain.CartRepository;
import com.shopcentral.order.checkout.application.CheckoutFlow;
import com.shopcentral.order.order.domain.Order;
import com.shopcentral.order.order.domain.OrderAttempt;
import com.shopcentral.order.order.domain.OrderAttemptLog;
import com.shopcentral.order.order.domain.OrderEventLog;
import com.shopcentral.order.order.domain.OrderEventPublisher;
import com.shopcentral.order.order.domain.OrderPlaced;
import com.shopcentral.order.order.domain.OrderRejectedException;
import com.shopcentral.order.order.domain.OrderRepository;
import com.shopcentral.order.pricing.domain.Pricing;
import com.shopcentral.shared.domain.ConflictException;
import com.shopcentral.shared.domain.InvalidRequestException;
import com.shopcentral.shared.domain.NotFoundException;
import org.springframework.stereotype.Service;

/**
 * Places an order, from a list of lines or from a cart. Both are a checkout: {@link CheckoutFlow} asks the
 * other services in a fixed order and stores the order in one local transaction at the end.
 *
 * <p><strong>Not {@code @Transactional}.</strong> A database transaction holds a connection for as long as it
 * is open, and a request to another service can take seconds. The remote calls run without a transaction; the
 * writing is one short transaction ({@code OrderRecorder.record}).
 */
@Service
public class OrderService {

    private final CheckoutFlow checkout;
    private final CartRepository carts;
    private final OrderRepository orders;
    private final OrderAttemptLog attempts;
    private final OrderEventPublisher events;
    private final OrderEventLog eventLog;

    public OrderService(CheckoutFlow checkout, CartRepository carts, OrderRepository orders,
                        OrderAttemptLog attempts, OrderEventPublisher events, OrderEventLog eventLog) {
        this.checkout = checkout;
        this.carts = carts;
        this.orders = orders;
        this.attempts = attempts;
        this.events = events;
        this.eventLog = eventLog;
    }

    /** An order from a list of lines. The command was validated where it came in (the controller's {@code @Valid}). */
    public Order place(PlaceOrderCommand command) throws OrderRejectedException {
        List<Pricing.Item> items = command.lines().stream()
                .map(line -> new Pricing.Item(line.sku(), line.quantity())).toList();
        return complete(command.storeKey(), command.email(), items, null);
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
        return complete(cart.storeKey(), email, items, cart);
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

    /** The checkout across the services, and the event only once the order's transaction has committed. */
    private Order complete(String storeKey, String email, List<Pricing.Item> items, Cart cart)
            throws OrderRejectedException {
        Order order = checkout.run(storeKey, email, items, cart);
        events.publish(new OrderPlaced(order.orderNumber(), order.storeKey(), order.email(), order.total(),
                order.placedAt()));
        return order;
    }
}
