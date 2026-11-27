package com.shopcentral.order.order.application;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import com.shopcentral.catalog.product.application.ProductService;
import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.store.application.StoreService;
import com.shopcentral.catalog.store.domain.Store;
import com.shopcentral.order.order.domain.Order;
import com.shopcentral.order.order.domain.OrderEventLog;
import com.shopcentral.order.order.domain.OrderEventPublisher;
import com.shopcentral.order.order.domain.OrderLine;
import com.shopcentral.order.order.domain.OrderPlaced;
import com.shopcentral.order.order.domain.OrderRepository;
import com.shopcentral.order.order.domain.OrderStatus;
import com.shopcentral.pricing.discount.application.PricingService;
import com.shopcentral.pricing.discount.application.QuoteRequest;
import com.shopcentral.pricing.discount.domain.Quote;
import com.shopcentral.pricing.discount.domain.QuoteLine;
import com.shopcentral.shared.domain.InvalidRequestException;
import com.shopcentral.shared.domain.NotFoundException;
import org.springframework.stereotype.Service;

/**
 * Places an order. It needs three things from other modules, and asks their application services for them: the
 * store's currency and the product names from the catalogue, the quote from pricing.
 */
@Service
public final class OrderService {

    private final StoreService stores;
    private final ProductService products;
    private final PricingService pricing;
    private final OrderRepository orders;
    private final OrderEventPublisher events;
    private final OrderEventLog eventLog;
    private final Clock clock;

    public OrderService(StoreService stores, ProductService products, PricingService pricing,
                        OrderRepository orders, OrderEventPublisher events, OrderEventLog eventLog, Clock clock) {
        this.stores = stores;
        this.products = products;
        this.pricing = pricing;
        this.orders = orders;
        this.events = events;
        this.eventLog = eventLog;
        this.clock = clock;
    }

    // TODO(lab-4.3): delete the two hand-written checks; the controller's @Valid does them now.
    public Order place(PlaceOrderCommand command) {
        if (command.email() == null || !command.email().contains("@")) {
            throw new InvalidRequestException("An order needs the shopper's email address");
        }
        if (command.lines() == null || command.lines().isEmpty()) {
            throw new InvalidRequestException("An order needs at least one line");
        }
        Store store = stores.get(command.storeKey());
        Quote quote = pricing.quote(new QuoteRequest(store.currencyCode(), command.lines().stream()
                .map(line -> new QuoteRequest.Line(line.sku(), line.quantity())).toList()));

        List<OrderLine> lines = new ArrayList<>();
        for (QuoteLine line : quote.lines()) {
            Product product = products.bySku(line.sku());
            String name = product.name() + ", " + product.variant(line.sku()).orElseThrow().name();
            lines.add(new OrderLine(line.sku(), name, line.quantity(), line.unitPrice(), line.lineTotal()));
        }
        Order order = new Order(orders.nextOrderNumber(), store.key(), command.email(), lines, quote.subtotal(),
                quote.discountTotal(), quote.total(), OrderStatus.PLACED, clock.instant());
        orders.save(order);
        events.publish(new OrderPlaced(order.orderNumber(), order.storeKey(), order.email(), order.total(),
                order.placedAt()));
        return order;
    }

    public Order get(String orderNumber) {
        return orders.findByNumber(orderNumber).orElseThrow(() -> new NotFoundException("Order", orderNumber));
    }

    public List<OrderPlaced> publishedEvents() {
        return eventLog.published();
    }
}
