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
        // TODO(lab-2.2): the route every receiver ends in. From ENDPOINT, with the id ROUTE_ID: the bean
        //  "check" (method checked), a processor that puts the order number into the header orderNumber, the
        //  bean "confirmations" (method orderPlaced), and one log line.
        // TODO(lab-5.3): between the processor and the confirmation: enrich the notice from
        //  direct:store-of-order, with WithStoreName as the strategy, also when the call failed.

        // TODO(lab-5.1): the route store-of-order, an HTTP call from a route. From direct:store-of-order,
        //  with the id STORE_ROUTE_ID and no error handler of Camel's: GET
        //  {{shopcentral.notification.catalog-url}}/api/stores/<the notice's store key>, with the request id
        //  and nothing else of the message, and the answer unmarshalled into CatalogueStore.
    }
}
