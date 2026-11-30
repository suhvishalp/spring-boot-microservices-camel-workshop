package com.shopcentral.order.cart.api;

import java.net.URI;

import com.shopcentral.order.cart.application.CartService;
import com.shopcentral.order.cart.domain.Cart;
import com.shopcentral.order.order.application.OrderService;
import com.shopcentral.order.order.domain.Order;
import com.shopcentral.order.order.domain.OrderRejectedException;
import com.shopcentral.shared.domain.ConflictException;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The cart resource. The cart's {@code version} travels to the client in every answer and back in every change. */
@RestController
@RequestMapping("/api/carts")
public class CartController {

    public record CreateCartRequest(@NotBlank String storeKey) {
    }

    /**
     * @param quantity 0 takes the line out of the cart
     * @param version  the version of the cart this change is based on
     */
    public record SetLineRequest(@Min(0) int quantity, @NotNull @Min(0) Long version) {
    }

    public record CheckoutRequest(@NotBlank @Email String email) {
    }

    private final CartService carts;
    private final OrderService orders;

    public CartController(CartService carts, OrderService orders) {
        this.carts = carts;
        this.orders = orders;
    }

    @PostMapping
    public ResponseEntity<Cart> create(@Valid @RequestBody CreateCartRequest request) {
        Cart cart = carts.create(request.storeKey());
        return ResponseEntity.created(URI.create("/api/carts/" + cart.id())).body(cart);
    }

    @GetMapping("/{id}")
    public Cart get(@PathVariable String id) {
        return carts.get(id);
    }

    /** PUT on one line: the quantity is set, not added to, so the request can be repeated. A stale version is 409. */
    @PutMapping("/{id}/lines/{sku}")
    public Cart setLine(@PathVariable String id, @PathVariable String sku,
                        @Valid @RequestBody SetLineRequest request) {
        return carts.setLine(id, sku, request.quantity(), request.version());
    }

    /** The cart becomes an order: 201, and {@code Location} points at the order. */
    @PostMapping("/{id}/checkout")
    @RateLimiter(name = "checkout")     // D5-S1 Lab 5: so many checkouts a second and no more; then 429
    public ResponseEntity<Order> checkout(@PathVariable String id, @Valid @RequestBody CheckoutRequest request) {
        try {
            Order order = orders.checkout(id, request.email());
            return ResponseEntity.created(URI.create("/api/orders/" + order.orderNumber())).body(order);
        } catch (OrderRejectedException e) {
            throw new ConflictException(e.getMessage());
        }
    }
}
