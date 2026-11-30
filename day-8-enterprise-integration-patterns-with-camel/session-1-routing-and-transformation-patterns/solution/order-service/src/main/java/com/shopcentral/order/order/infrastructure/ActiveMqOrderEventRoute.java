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
@Component
@ConditionalOnProperty(name = "shopcentral.order-events.transport", havingValue = "activemq",
        matchIfMissing = true)
public class ActiveMqOrderEventRoute extends RouteBuilder {

    public static final String ROUTE_ID = "order-events-to-activemq";

    @Override
    public void configure() {
        from(CamelOrderEventPublisher.ENDPOINT)
                .routeId(ROUTE_ID)
                // No error handler of Camel's here: a failure goes straight back to the caller, the publisher,
                // which knows what it means (the order stands, a warning).
                .errorHandler(noErrorHandler())
                // Read from the body while it still is a record: a header for the log line below, and, as a
                // property of the JMS message, something to look at in the broker's console.
                .setHeader("orderNumber", simple("${body.orderNumber}"))
                .marshal(OrderEventJson.dataFormat())
                // activemq6: the component, queue: the kind of destination, then its name. The component knows
                // the broker (camel.component.activemq6.* in the configuration repository).
                // jmsMessageType=Text: marshal produced bytes, and a text message can be read in the console.
                .to("activemq6:queue:{{shopcentral.order-events.queue}}?jmsMessageType=Text")
                .log("OrderPlaced ${header.orderNumber} sent to the queue {{shopcentral.order-events.queue}}");
    }
}
