package com.shopcentral.order.order.infrastructure;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.kafka.KafkaConstants;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * The sender route for Kafka (D7-S2 Lab 4): the same record from the same endpoint, to the topic
 * {@code shopcentral.orders.placed}. It exists while {@code shopcentral.order-events.transport} is
 * {@code kafka}.
 *
 * <p>What differs from the queue: a record has a <em>key</em>. Records with the same key go to the same
 * partition and keep their order; the order number is the key. And nobody takes a record away: it stays in the
 * topic, and every consumer group reads it at its own pace.
 */
@Component
@ConditionalOnProperty(name = "shopcentral.order-events.transport", havingValue = "kafka")
public class KafkaOrderEventRoute extends RouteBuilder {

    public static final String ROUTE_ID = "order-events-to-kafka";

    @Override
    public void configure() {
        from(CamelOrderEventPublisher.ENDPOINT)
                .routeId(ROUTE_ID)
                .errorHandler(noErrorHandler())
                .setHeader("orderNumber", simple("${body.orderNumber}"))
                .setHeader(KafkaConstants.KEY, simple("${body.orderNumber}"))
                .marshal(OrderEventJson.dataFormat())
                .convertBodyTo(String.class)
                // Kafka's client waits a minute for a broker that is not there, and two more for a record it
                // could not deliver. The shopper's request is waiting behind this line: a few seconds, no more.
                // synchronous=true: the producer answers on a thread of its own, and without this the rest of
                // the route would run there, where the logging context has no request id.
                .to("kafka:{{shopcentral.order-events.topic}}?maxBlockMs=3000&requestTimeoutMs=3000"
                        + "&deliveryTimeoutMs=4000&lingerMs=0&synchronous=true")
                .log("OrderPlaced ${header.orderNumber} sent to the topic {{shopcentral.order-events.topic}}");
    }
}
