package com.shopcentral.notification.confirmation.infrastructure;

import org.apache.camel.Exchange;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What both receiver routes do with a message they give up on (D8-S2 Lab 4), just before it is sent to the
 * dead letters: the reason goes into the header {@code deadLetterReason}, where whoever looks at the dead-letter
 * queue in the broker's console finds it, and one line into the log. No stack trace: the reason is known.
 */
final class OrderPlacedDeadLetters {

    static final String REASON = "deadLetterReason";

    private static final Logger log = LoggerFactory.getLogger("order-confirmations");

    private OrderPlacedDeadLetters() {
    }

    static void explain(Exchange exchange) {
        Exception failure = exchange.getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class);
        String message = failure == null ? "unknown" : failure.getMessage() == null
                ? failure.getClass().getSimpleName() : failure.getMessage().lines().findFirst().orElse("");
        exchange.getMessage().setHeader(REASON, message.length() > 200 ? message.substring(0, 200) : message);
        log.warn("An order-placed message could not be handled and goes to the dead letters: {}", message);
    }
}
