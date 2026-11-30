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
        // TODO(lab-4.2): the sender route for Kafka. As the ActiveMQ route, and: the order number as the
        //  record's key (KafkaConstants.KEY), the body as a String, and the topic with short timeouts and
        //  synchronous=true.
    }
}
