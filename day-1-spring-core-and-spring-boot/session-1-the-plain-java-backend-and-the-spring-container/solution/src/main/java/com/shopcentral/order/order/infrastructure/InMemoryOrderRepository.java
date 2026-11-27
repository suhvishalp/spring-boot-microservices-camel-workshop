package com.shopcentral.order.order.infrastructure;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.shopcentral.order.order.domain.Order;
import com.shopcentral.order.order.domain.OrderRepository;
import org.springframework.stereotype.Repository;

@Repository
public final class InMemoryOrderRepository implements OrderRepository {

    private final Map<String, Order> orders = new ConcurrentHashMap<>();
    private final AtomicInteger lastNumber = new AtomicInteger(1000);

    @Override
    public String nextOrderNumber() {
        return "SC-" + lastNumber.incrementAndGet();
    }

    @Override
    public void save(Order order) {
        orders.put(order.orderNumber(), order);
    }

    @Override
    public Optional<Order> findByNumber(String orderNumber) {
        return Optional.ofNullable(orders.get(orderNumber));
    }
}
