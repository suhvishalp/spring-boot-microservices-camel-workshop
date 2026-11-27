package com.shopcentral.order.order.domain;

import java.time.Instant;
import java.util.List;

import com.shopcentral.shared.domain.Money;

public record Order(String orderNumber, String storeKey, String email, List<OrderLine> lines, Money subtotal,
                    Money discountTotal, Money total, OrderStatus status, Instant placedAt) {

    public Order {
        lines = List.copyOf(lines);
    }
}
