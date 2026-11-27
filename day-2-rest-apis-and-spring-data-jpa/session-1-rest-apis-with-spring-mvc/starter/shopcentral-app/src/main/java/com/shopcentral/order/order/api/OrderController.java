package com.shopcentral.order.order.api;

import java.net.URI;
import java.util.List;

import com.shopcentral.order.order.application.OrderService;
import com.shopcentral.order.order.application.PlaceOrderCommand;
import com.shopcentral.order.order.domain.Order;
import com.shopcentral.order.order.domain.OrderPlaced;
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

    // TODO(lab-4.3): validate the body. The constraints are on PlaceOrderCommand already; read them.
    @PostMapping("/orders")
    public ResponseEntity<Order> place(@RequestBody PlaceOrderCommand command) {
        Order order = orders.place(command);
        return ResponseEntity.created(URI.create("/api/orders/" + order.orderNumber())).body(order);
    }

    @GetMapping("/orders/{number}")
    public Order get(@PathVariable String number) {
        return orders.get(number);
    }

    @GetMapping("/order-events")
    public List<OrderPlaced> events() {
        return orders.publishedEvents();
    }
}
