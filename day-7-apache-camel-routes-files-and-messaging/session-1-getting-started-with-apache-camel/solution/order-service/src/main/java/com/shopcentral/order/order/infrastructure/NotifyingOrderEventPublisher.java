package com.shopcentral.order.order.infrastructure;

import com.shopcentral.order.order.domain.OrderEventPublisher;
import com.shopcentral.order.order.domain.OrderPlaced;
import com.shopcentral.order.shared.infrastructure.ClientProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/**
 * Tells notification-service that an order was placed, with one HTTP request, and passes the event on to the
 * next publisher. It is one more adapter of the port {@link OrderEventPublisher}; nothing in the checkout knows
 * that it exists.
 *
 * <p><strong>This class is the stand-in for Day 7.</strong> The order is stored and committed when the event is
 * published, so nothing that goes wrong here may fail the order: a notification-service that is down, slow or
 * answers with an error costs a warning in the log, and the confirmation is never sent. Nobody tries again.
 * That is the weakness of telling another service synchronously about something that has already happened, and
 * what a queue is for: the Camel adapter that replaces this class puts the same record on a queue, and
 * notification-service takes it from there when it can. See {@code docs/camel-seams.md}.
 */
@Component
public class NotifyingOrderEventPublisher implements OrderEventPublisher {

    private static final Logger log = LoggerFactory.getLogger("order-events");

    private final NotificationHttpApi notifications;
    private final OrderEventPublisher next;

    public NotifyingOrderEventPublisher(RestClient.Builder builder, ClientProperties clients,
                                        @Qualifier("loggingOrderEventPublisher") OrderEventPublisher next) {
        RestClient restClient = builder
                .baseUrl(clients.notification().baseUrl())
                .requestFactory(clients.requestFactory(clients.notification()))
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
                    throw new IllegalStateException("notification-service answered with status "
                            + response.getStatusCode().value());
                })
                .build();
        this.notifications = HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
                .createClient(NotificationHttpApi.class);
        this.next = next;
    }

    @Override
    public void publish(OrderPlaced event) {
        next.publish(event);
        try {
            notifications.orderPlaced(event);
        } catch (RuntimeException failure) {
            // Not rethrown: the order exists. And not retried: there is nowhere to keep the event until later.
            log.warn("OrderPlaced orderNumber={} did not reach notification-service ({}): no confirmation will be "
                    + "sent", event.orderNumber(), failure.getMessage());
        }
    }
}
