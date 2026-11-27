package com.shopcentral.order.order.domain;

import java.util.Optional;

public interface OrderRepository {

    /** The next free order number: {@code SC-1001}, {@code SC-1002}, ... */
    String nextOrderNumber();

    void save(Order order);

    Optional<Order> findByNumber(String orderNumber);
}
