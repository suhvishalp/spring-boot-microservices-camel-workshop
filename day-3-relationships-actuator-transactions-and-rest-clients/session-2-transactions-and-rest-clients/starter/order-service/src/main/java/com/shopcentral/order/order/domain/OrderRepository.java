package com.shopcentral.order.order.domain;

import java.time.Instant;
import java.util.Optional;

public interface OrderRepository {

    /**
     * The next free order number: {@code SC-1001}, {@code SC-1002}, ... Must be called inside a transaction: the
     * number is only taken when that transaction commits.
     */
    String nextOrderNumber();

    void save(Order order);

    Optional<Order> findByNumber(String orderNumber);

    /** How many orders this e-mail address has placed since then, this transaction's own included. */
    long countByEmailSince(String email, Instant since);
}
