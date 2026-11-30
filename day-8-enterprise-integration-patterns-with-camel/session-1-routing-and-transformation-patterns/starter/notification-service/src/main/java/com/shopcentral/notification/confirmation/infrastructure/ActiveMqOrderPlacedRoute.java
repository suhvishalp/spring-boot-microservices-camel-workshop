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
@Component
@ConditionalOnProperty(name = "shopcentral.order-events.transport", havingValue = "activemq",
        matchIfMissing = true)
public class ActiveMqOrderPlacedRoute extends RouteBuilder {

    public static final String ROUTE_ID = "order-placed-from-activemq";

    @Override
    public void configure() {
        // A consumer on a queue: the broker hands each message to ONE of the consumers that are connected, and
        // keeps it while there is none. A second instance of this service is a second consumer of the same
        // queue, and the two share the work.
        from("activemq6:queue:{{shopcentral.order-events.queue}}")
                .routeId(ROUTE_ID)
                .onCompletion().process(MessageRequestId::clear).end()
                .process(new MessageRequestId())
                // A text message arrives as a String; one that was sent as bytes becomes one here.
                .convertBodyTo(String.class)
                .log("Message ${header.JMSMessageID} taken from the queue {{shopcentral.order-events.queue}}")
                .choice()
                    .when(body().startsWith("<"))
                        // Lab 3: the XML message, into the same bean.
                        .unmarshal(OrderPlacedFormats.xml())
                    .otherwise()
                        // Lab 2: the JSON message.
                        .unmarshal(OrderPlacedFormats.json())
                .end()
                .to(OrderPlacedNoticeRoute.ENDPOINT);
    }
}
