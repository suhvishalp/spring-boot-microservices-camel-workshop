package com.shopcentral.order.order.infrastructure;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.shopcentral.order.order.domain.OrderEventLog;
import com.shopcentral.order.order.domain.OrderEventPublisher;
import com.shopcentral.order.order.domain.OrderPlaced;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * Keeps every event, then passes it on to the next publisher. There are several {@link OrderEventPublisher}
 * beans; {@code @Primary} makes this one the answer when somebody asks for "the" publisher, and this bean
 * itself asks for the next one by name. The chain, from D7-S2: this one, then
 * {@code CamelOrderEventPublisher} (hands the event to a Camel route, which sends it to a queue or a topic), then
 * {@code LoggingOrderEventPublisher}. Until D6-S2 the second was an HTTP request to notification-service.
 */
@Component
@Primary
public final class OutboxOrderEventPublisher implements OrderEventPublisher, OrderEventLog {

    private static final Logger log = LoggerFactory.getLogger(OutboxOrderEventPublisher.class);

    private final OrderEventPublisher next;
    private final List<OrderPlaced> published = new CopyOnWriteArrayList<>();

    // TODO(lab-1.4): the next publisher is camelOrderEventPublisher. Until then the chain skips it, and an
    //  order event ends in the log.
    public OutboxOrderEventPublisher(@Qualifier("loggingOrderEventPublisher") OrderEventPublisher next) {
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

    /** Called by the container on shutdown, before the publisher this one depends on is destroyed. */
    @PreDestroy
    void reportOnShutdown() {
        log.info("{} order events were published in this run", published.size());
    }
}
