package com.shopcentral.order.order.api;

import java.net.URI;
import java.util.List;

import com.shopcentral.order.order.application.OrderService;
import com.shopcentral.order.order.application.PlaceOrderCommand;
import com.shopcentral.order.order.domain.Order;
import com.shopcentral.order.order.domain.OrderAttempt;
import com.shopcentral.order.order.domain.OrderPlaced;
import com.shopcentral.order.order.domain.OrderRejectedException;
import com.shopcentral.shared.domain.ConflictException;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class OrderController {

    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @PostMapping("/orders")
    @RateLimiter(name = "checkout")     // D5-S1 Lab 5: so many checkouts a second and no more; then 429
    public ResponseEntity<Order> place(@Valid @RequestBody PlaceOrderCommand command) {
        try {
            Order order = orders.place(command);
            return ResponseEntity.created(URI.create("/api/orders/" + order.orderNumber())).body(order);
        } catch (OrderRejectedException e) {
            // The checked exception ends here: the error contract knows a conflict, and answers 409.
            throw new ConflictException(e.getMessage());
        }
    }

    @GetMapping("/orders/{number}")
    public Order get(@PathVariable String number) {
        return orders.get(number);
    }

    @GetMapping("/order-events")
    public List<OrderPlaced> events() {
        return orders.publishedEvents();
    }

    /** The audit trail: every attempt, placed or rejected, newest first. */
    @GetMapping("/order-attempts")
    public List<OrderAttempt> attempts() {
        return orders.latestAttempts();
    }
}
