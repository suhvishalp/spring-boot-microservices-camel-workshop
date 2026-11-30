package com.shopcentral.notification.confirmation.infrastructure;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Pattern;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;

/**
 * The request id on the receiving side of a queue or a topic. order-service put the id of the shopper's request
 * into the message header {@code requestId}; this processor, the first step of a receiving route, makes sure
 * the header is there and usable. A message without it (one sent by hand from the broker's console) gets the
 * JMS correlation id, if the sender filled that in, or a new id {@code msg-…}.
 *
 * <p>From the header the id reaches the logging context (MDC) of the consuming thread, so that every log line
 * of this service carries it and {@code ConfirmationService} stores it with the confirmation, exactly as for an
 * HTTP request. On Day 7 this class did that itself ({@code MDC.put} here, {@code MDC.remove} in the route's
 * {@code onCompletion}); from D8-S2 Camel does it, around every step and on every thread: {@code camel-mdc}
 * with {@code camel.mdc.custom-exchange-headers: requestId} in the configuration repository.
 */
public class MessageRequestId implements Processor {

    /** The message header the id travels in. The name is valid as a JMS property and as a Kafka header. */
    public static final String HEADER = "requestId";

    private static final Pattern USABLE = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    @Override
    public void process(Exchange exchange) {
        String id = text(exchange.getMessage().getHeader(HEADER));
        if (id == null) {
            id = text(exchange.getMessage().getHeader("JMSCorrelationID"));
        }
        if (id == null) {
            id = "msg-" + UUID.randomUUID().toString().substring(0, 8);
        }
        exchange.getMessage().setHeader(HEADER, id);
    }

    /** A JMS property is a String; a Kafka header is bytes. */
    private static String text(Object header) {
        String text = header instanceof byte[] bytes ? new String(bytes, StandardCharsets.UTF_8)
                : header instanceof String string ? string : null;
        return text != null && USABLE.matcher(text).matches() ? text : null;
    }
}
