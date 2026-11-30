package com.shopcentral.order.order.infrastructure;

import com.shopcentral.order.order.domain.OrderEventPublisher;
import com.shopcentral.order.order.domain.OrderPlaced;
import com.shopcentral.starter.RequestIdFilter;
import org.apache.camel.ProducerTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * The adapter of the port {@link OrderEventPublisher} that hands the event to Camel (D7-S2 Lab 1). It stands
 * where {@code NotifyingOrderEventPublisher} stood until D6-S2: second in the chain, behind the outbox and in
 * front of the log. {@code OrderService} and the checkout did not change by a line.
 *
 * <p>It is the bridge from ordinary code into a route: a {@link ProducerTemplate} sends the record to the
 * endpoint {@code direct:order-placed}, and the route that starts there (to ActiveMQ, or to Kafka) does the
 * rest. {@code direct:} is a method call: the route runs on this thread, and when {@code sendBody} returns
 * the broker has the message, or an exception says it has not.
 *
 * <p>The request id travels as a header of the message. On the other side of a queue there is no HTTP
 * request and no filter: whoever consumes the message has to put the id back into its logging context.
 *
 * <p>The order is stored and committed when this runs, so nothing here may fail it: a broker that is down
 * costs a warning. What was gained over the HTTP stand-in: when <em>notification-service</em> is down the
 * message waits in the broker. What is still open: when the <em>broker</em> is down the event is lost, as
 * before. Closing that needs a real outbox table; see {@code docs/camel-seams.md}.
 */
@Component
public class CamelOrderEventPublisher implements OrderEventPublisher {

    /** Where the sending route starts. */
    public static final String ENDPOINT = "direct:order-placed";

    /** The message header the request id travels in. A name that is valid in JMS and in Kafka. */
    public static final String REQUEST_ID = "requestId";

    private static final Logger log = LoggerFactory.getLogger("order-events");

    private final ProducerTemplate camel;
    private final OrderEventPublisher next;

    public CamelOrderEventPublisher(ProducerTemplate camel,
                                    @Qualifier("loggingOrderEventPublisher") OrderEventPublisher next) {
        this.camel = camel;
        this.next = next;
    }

    @Override
    public void publish(OrderPlaced event) {
        next.publish(event);
        try {
            camel.sendBodyAndHeader(ENDPOINT, event, REQUEST_ID, MDC.get(RequestIdFilter.MDC_KEY));
        } catch (RuntimeException failure) {
            // Not rethrown: the order exists.
            log.warn("OrderPlaced orderNumber={} was not sent ({}): no confirmation will be sent",
                    event.orderNumber(), rootCause(failure).getMessage());
        }
    }

    private static Throwable rootCause(Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }
}
