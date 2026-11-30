package com.shopcentral.order.order.infrastructure;

import org.apache.camel.builder.RouteBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * The sender route for ActiveMQ (D7-S2 Lab 1): an {@code OrderPlaced} record comes in at
 * {@code direct:order-placed}, is marshalled to JSON and put on the queue {@code shopcentral.orders.placed}.
 *
 * <p>The bean exists while {@code shopcentral.order-events.transport} is {@code activemq} (or not set); with
 * {@code kafka}, {@link KafkaOrderEventRoute} is there in its place, starting at the same endpoint.
 */
// TODO(lab-4.1): this route only while shopcentral.order-events.transport is activemq (or not set):
//  @ConditionalOnProperty.
@Component
public class ActiveMqOrderEventRoute extends RouteBuilder {

    public static final String ROUTE_ID = "order-events-to-activemq";

    @Override
    public void configure() {
        // TODO(lab-1.2): the sender route. From CamelOrderEventPublisher.ENDPOINT, with the id ROUTE_ID and no
        //  error handler of Camel's: the order number into a header, marshal with OrderEventJson.dataFormat(),
        //  to the queue as a text message, and one log line.
    }
}
