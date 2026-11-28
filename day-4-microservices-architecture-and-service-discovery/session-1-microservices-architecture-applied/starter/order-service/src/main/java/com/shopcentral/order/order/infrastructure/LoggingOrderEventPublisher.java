package com.shopcentral.order.order.infrastructure;

import com.shopcentral.order.order.domain.OrderEventPublisher;
import com.shopcentral.order.order.domain.OrderPlaced;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Publishes an event by writing one log line. */
@Component
public final class LoggingOrderEventPublisher implements OrderEventPublisher {

    private static final Logger log = LoggerFactory.getLogger("order-events");

    @Override
    public void publish(OrderPlaced event) {
        log.info("OrderPlaced orderNumber={} store={} email={} total={} {}", event.orderNumber(), event.storeKey(),
                event.email(), event.total().centAmount(), event.total().currencyCode());
    }
}
