package com.shopcentral.notification.confirmation.infrastructure;

import org.apache.camel.builder.RouteBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * The receiver route for Kafka (D7-S2 Lab 4): it reads the topic {@code shopcentral.orders.placed} as the
 * consumer group {@code notification-service} and hands each record, unmarshalled, to the same
 * {@link OrderPlacedNoticeRoute} as the ActiveMQ route does. It exists while
 * {@code shopcentral.order-events.transport} is {@code kafka}.
 *
 * <p>What differs from the queue: reading takes nothing away. The group remembers how far it has read (its
 * offset); {@code autoOffsetReset=earliest} says where a group that has never read starts: at the beginning, so
 * that orders placed before this service first came up are not skipped. A record can be read again, by this
 * group after a crash or by another; the confirmation is idempotent per order number for that reason.
 */
@Component
@ConditionalOnProperty(name = "shopcentral.order-events.transport", havingValue = "kafka")
public class KafkaOrderPlacedRoute extends RouteBuilder {

    public static final String ROUTE_ID = "order-placed-from-kafka";

    @Override
    public void configure() {
        from("kafka:{{shopcentral.order-events.topic}}?groupId={{shopcentral.order-events.group}}"
                + "&autoOffsetReset=earliest")
                .routeId(ROUTE_ID)
                .onCompletion().process(MessageRequestId::clear).end()
                // Kafka's headers are bytes; the processor reads the request id from them.
                .process(new MessageRequestId())
                // The consumer describes the record in headers: CamelKafkaKey, CamelKafkaTopic, ... (Camel 3 named
                // them kafka.KEY, kafka.TOPIC; material from then still does).
                .log("Record ${header.CamelKafkaKey} taken from the topic ${header.CamelKafkaTopic} "
                        + "(partition ${header.CamelKafkaPartition}, offset ${header.CamelKafkaOffset})")
                .unmarshal(OrderPlacedFormats.json())
                .to(OrderPlacedNoticeRoute.ENDPOINT);
    }
}
