package com.shopcentral.notification.confirmation.infrastructure;

import org.apache.camel.builder.RouteBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * The receiver route for ActiveMQ (D7-S2 Labs 2 and 3): it consumes the queue {@code shopcentral.orders.placed},
 * unmarshals the message into an {@code OrderPlacedNotice} and hands the bean on to {@link OrderPlacedNoticeRoute}.
 *
 * <p>Two senders use the queue. order-service sends JSON. A second one sends the same message as XML
 * ({@code messages/order-placed.xml}); the route tells them apart by the first character and picks the data
 * format. That is a {@code choice}, Camel's content-based router, used here in its smallest form; Day 8 takes
 * it apart.
 *
 * <p>The bean exists while {@code shopcentral.order-events.transport} is {@code activemq} (or not set).
 */
// TODO(lab-4.1): this route only while shopcentral.order-events.transport is activemq (or not set):
//  @ConditionalOnProperty.
@Component
public class ActiveMqOrderPlacedRoute extends RouteBuilder {

    public static final String ROUTE_ID = "order-placed-from-activemq";

    @Override
    public void configure() {
        // TODO(lab-2.1): the receiver route. From the queue, with the id ROUTE_ID: the request id first
        //  (MessageRequestId, and its clear in onCompletion), the body as a String, a log line, unmarshal with
        //  OrderPlacedFormats.json(), and on to OrderPlacedNoticeRoute.ENDPOINT.
        // TODO(lab-3.2): a choice in place of the one unmarshal: XML when the body starts with "<", JSON
        //  otherwise.
    }
}
