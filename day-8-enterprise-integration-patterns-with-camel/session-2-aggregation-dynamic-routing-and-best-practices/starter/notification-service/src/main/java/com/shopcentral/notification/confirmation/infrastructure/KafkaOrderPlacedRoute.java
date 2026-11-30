package com.shopcentral.notification.confirmation.infrastructure;

import java.time.Duration;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.springframework.beans.factory.annotation.Value;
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

    /** Where a message goes that could not be handled: the dead-letter topic. */
    static final String DEAD_LETTERS = "kafka:{{shopcentral.order-events.dead-letter}}";

    private final int redeliveries;
    private final Duration redeliveryDelay;

    public KafkaOrderPlacedRoute(@Value("${shopcentral.order-events.redeliveries:3}") int redeliveries,
            @Value("${shopcentral.order-events.redelivery-delay:1s}") Duration redeliveryDelay) {
        this.redeliveries = redeliveries;
        this.redeliveryDelay = redeliveryDelay;
    }

    @Override
    public void configure() {
        // ---- D8-S2 Lab 4: error handling --------------------------------------------------------------------
        // On Day 7 a message whose route threw was logged with a stack trace and was gone: the consumer had
        // taken it from the broker. Now a failure is tried again (the database may be back in a moment), and
        // a message that still fails is put on a dead-letter topic, as it arrived, with the reason in a header.
        errorHandler(deadLetterChannel(DEAD_LETTERS)
                .maximumRedeliveries(redeliveries)
                .redeliveryDelay(redeliveryDelay.toMillis())
                .useExponentialBackOff().backOffMultiplier(2)
                .retryAttemptedLogLevel(LoggingLevel.WARN)
                .useOriginalMessage()
                .logExhausted(false)
                .onPrepareFailure(OrderPlacedDeadLetters::explain));

        // A message that cannot be unmarshalled, or is not a usable notice, will not get better: no
        // redelivery, straight to the dead letters, one warning.
        onException(JsonProcessingException.class, IllegalArgumentException.class)
                .maximumRedeliveries(0)
                .logRetryAttempted(false)
                .logExhausted(false)
                .useOriginalMessage()
                .handled(true)
                // (onPrepareFailure above has already put the reason into the header and the log.)
                .to(DEAD_LETTERS);

        from("kafka:{{shopcentral.order-events.topic}}?groupId={{shopcentral.order-events.group}}"
                + "&autoOffsetReset=earliest")
                .routeId(ROUTE_ID)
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
