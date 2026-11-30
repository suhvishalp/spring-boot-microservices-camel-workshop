package com.shopcentral.notification.confirmation.infrastructure;

import java.time.Duration;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.springframework.beans.factory.annotation.Value;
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

    /** Where a message goes that could not be handled: the dead-letter queue. */
    static final String DEAD_LETTERS = "activemq6:queue:{{shopcentral.order-events.dead-letter}}?jmsMessageType=Text";

    private final int redeliveries;
    private final Duration redeliveryDelay;

    public ActiveMqOrderPlacedRoute(@Value("${shopcentral.order-events.redeliveries:3}") int redeliveries,
            @Value("${shopcentral.order-events.redelivery-delay:1s}") Duration redeliveryDelay) {
        this.redeliveries = redeliveries;
        this.redeliveryDelay = redeliveryDelay;
    }

    @Override
    public void configure() {
        // ---- D8-S2 Lab 4: error handling --------------------------------------------------------------------
        // On Day 7 a message whose route threw was logged with a stack trace and was gone: the consumer had
        // taken it from the broker. Now a failure is tried again (the database may be back in a moment), and
        // a message that still fails is put on a dead-letter queue, as it arrived, with the reason in a header.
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

        // A consumer on a queue: the broker hands each message to ONE of the consumers that are connected, and
        // keeps it while there is none. A second instance of this service is a second consumer of the same
        // queue, and the two share the work.
        from("activemq6:queue:{{shopcentral.order-events.queue}}")
                .routeId(ROUTE_ID)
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
