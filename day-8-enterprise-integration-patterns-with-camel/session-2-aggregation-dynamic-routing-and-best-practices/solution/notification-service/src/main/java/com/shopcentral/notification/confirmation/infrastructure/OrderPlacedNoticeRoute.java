package com.shopcentral.notification.confirmation.infrastructure;

import com.shopcentral.notification.confirmation.application.ConfirmationService;
import com.shopcentral.notification.confirmation.domain.OrderPlacedNotice;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.springframework.stereotype.Component;

/**
 * What happens to an order-placed notice once it is a bean, whichever broker it came from: both receiver
 * routes end in {@code direct:order-placed-notice}, and this route starts there.
 *
 * <pre>
 * order-placed-from-activemq --.
 *                              +--&gt; direct:order-placed-notice: check and tidy (Lab 2)
 * order-placed-from-kafka -----'        --&gt; enrich with the store's name, over HTTP (Lab 5)
 *                                       --&gt; ConfirmationService.orderPlaced   THE SEAM
 * </pre>
 *
 * The last step is the method {@code POST /api/notifications/order-placed} ends in too. It sends one
 * confirmation per order number however often it is called, so a message that is delivered twice does no harm.
 */
@Component
public class OrderPlacedNoticeRoute extends RouteBuilder {

    public static final String ENDPOINT = "direct:order-placed-notice";
    public static final String ROUTE_ID = "order-placed-notice";
    public static final String STORE_ROUTE_ID = "store-of-order";

    private final OrderPlacedNoticeCheck check;
    private final ConfirmationService confirmations;

    public OrderPlacedNoticeRoute(OrderPlacedNoticeCheck check, ConfirmationService confirmations) {
        this.check = check;
        this.confirmations = confirmations;
    }

    @Override
    public void configure() {
        from(ENDPOINT)
                .routeId(ROUTE_ID)
                // D8-S2 Lab 4: no error handler here. A failure goes back to the receiver route that called,
                // and that route's error handler decides: again, or to the dead letters.
                .errorHandler(noErrorHandler())
                // Lab 2: transformation and processing after unmarshalling. A Spring bean checks and tidies
                // the notice; a processor (here a lambda) notes the order number in a header for the log.
                .bean(check, "checked")
                .process(exchange -> exchange.getMessage().setHeader("orderNumber",
                        exchange.getMessage().getBody(OrderPlacedNotice.class).orderNumber()))
                // Lab 5: the Content Enricher. The notice goes to the route below as a copy; WithStoreName
                // merges what comes back into the notice that travels on. true: the strategy is asked even when
                // the call failed, and decides that the confirmation goes out without the name.
                .enrich("direct:store-of-order", new WithStoreName(), true)
                // The seam. The answer, ConfirmationService.Outcome, is the new body.
                .bean(confirmations, "orderPlaced")
                .log("OrderPlaced ${header.orderNumber} handled: confirmation sent by this message = ${body.sent}");

        // Lab 5: an HTTP call from a route. GET {catalogue}/api/stores/{storeKey}, and its JSON as a bean.
        from("direct:store-of-order")
                .routeId(STORE_ROUTE_ID)
                // A failure goes back to the enrich above, which has an answer to it; Camel's own error
                // handler would only log the same failure once more.
                .errorHandler(noErrorHandler())
                .setProperty("storeKey", simple("${body.storeKey}"))
                // The http component sends the headers of the message as HTTP headers and the body as the
                // request's body. Neither the broker's headers nor the notice are the catalogue's business:
                // everything goes but the request id, which travels on under its HTTP name.
                .setHeader("X-Request-Id", header(MessageRequestId.HEADER))
                .removeHeaders("*", "X-Request-Id")
                .setHeader("Accept", constant("application/json"))
                .setHeader(Exchange.HTTP_METHOD, constant("GET"))
                .setBody(constant(null))
                // toD: a "dynamic to", its URI is computed per message. to(...) is fixed when the route is
                // built. The base URL is a property; a route does not resolve service names in the registry.
                .toD("{{shopcentral.notification.catalog-url}}/api/stores/${exchangeProperty.storeKey}")
                .unmarshal(OrderPlacedFormats.json(CatalogueStore.class));
    }
}
