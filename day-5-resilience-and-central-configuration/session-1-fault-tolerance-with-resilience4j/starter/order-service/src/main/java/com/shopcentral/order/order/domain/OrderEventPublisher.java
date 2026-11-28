package com.shopcentral.order.order.domain;

/**
 * The way out for order events. The order module says what happened and does not know who listens, or how the
 * event travels.
 */
public interface OrderEventPublisher {

    void publish(OrderPlaced event);
}
