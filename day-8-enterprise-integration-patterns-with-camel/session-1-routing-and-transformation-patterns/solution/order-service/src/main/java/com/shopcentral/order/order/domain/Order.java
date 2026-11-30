package com.shopcentral.order.order.domain;

import java.time.Instant;
import java.util.List;

import com.shopcentral.shared.domain.Money;

/**
 * @param reservationId the reservation in inventory-service that holds this order's stock; an id, not a
 *                      foreign key: the reservation lives in another service's database
 */
public record Order(String orderNumber, String storeKey, String email, List<OrderLine> lines, Money subtotal,
                    Money discountTotal, Money total, OrderStatus status, Instant placedAt, String reservationId) {

    public Order {
        lines = List.copyOf(lines);
    }
}
