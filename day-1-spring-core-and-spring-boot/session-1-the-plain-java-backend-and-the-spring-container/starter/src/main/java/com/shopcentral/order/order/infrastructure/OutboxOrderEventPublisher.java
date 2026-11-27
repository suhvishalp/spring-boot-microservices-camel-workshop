package com.shopcentral.order.order.infrastructure;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.shopcentral.order.order.domain.OrderEventLog;
import com.shopcentral.order.order.domain.OrderEventPublisher;
import com.shopcentral.order.order.domain.OrderPlaced;

/** Keeps every event, then passes it on to the next publisher. */
// TODO(lab-3.1): @Component
// TODO(lab-3.2): @Primary
public final class OutboxOrderEventPublisher implements OrderEventPublisher, OrderEventLog {

    private final OrderEventPublisher next;
    private final List<OrderPlaced> published = new CopyOnWriteArrayList<>();

    // TODO(lab-3.2): @Qualifier("loggingOrderEventPublisher") on the parameter
    public OutboxOrderEventPublisher(OrderEventPublisher next) {
        this.next = next;
    }

    @Override
    public void publish(OrderPlaced event) {
        published.add(event);
        next.publish(event);
    }

    @Override
    public List<OrderPlaced> published() {
        return List.copyOf(published);
    }

    // TODO(lab-5.4): a @PreDestroy method that logs how many events were published in this run
}
