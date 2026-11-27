package com.shopcentral.order.order.api;

import com.shopcentral.order.order.application.OrderService;
import com.shopcentral.order.order.application.PlaceOrderCommand;
import com.shopcentral.order.order.domain.Order;
import com.shopcentral.shared.http.HttpApi;
import com.shopcentral.shared.http.Response;
import com.shopcentral.shared.http.Routes;
import org.springframework.stereotype.Component;

@Component
public final class OrderRoutes implements Routes {

    private final OrderService orders;

    public OrderRoutes(OrderService orders) {
        this.orders = orders;
    }

    @Override
    public void register(HttpApi api) {
        api.post("/api/orders", request -> {
            Order order = orders.place(request.body(PlaceOrderCommand.class));
            return Response.created("/api/orders/" + order.orderNumber(), order);
        });
        api.get("/api/orders/{number}", request -> Response.ok(orders.get(request.pathParam("number"))));
        api.get("/api/order-events", request -> Response.ok(orders.publishedEvents()));
    }
}
