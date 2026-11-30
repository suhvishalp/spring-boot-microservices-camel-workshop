package com.shopcentral.order.checkout.infrastructure;

import com.shopcentral.order.checkout.application.CheckoutPreviewSteps;
import org.apache.camel.builder.RouteBuilder;
import org.springframework.stereotype.Component;

/**
 * A checkout preview as two Camel flows (D8-S2 Labs 2 and 3): "what would this order cost, and would it be
 * taken?", answered without reserving or storing anything.
 *
 * <pre>
 * direct:checkout-preview            routing slip:    the itinerary is fixed up front, per store (PreviewItinerary)
 * direct:checkout-preview-adaptive   dynamic router:  the next step is chosen after each one (PreviewNavigator)
 *
 * both send the message to the same step routes:
 *   direct:preview-store, -catalog, -limit, -pricing, -refused   each one bean call on CheckoutPreviewSteps
 * </pre>
 *
 * <strong>Beside {@code CheckoutFlow}, not instead of it.</strong> The real checkout is four steps in plain Java
 * with what a list of endpoints does not have: a compensation when a later step fails (the reservation is
 * released), a decision about what to do when inventory cannot be asked, and one local transaction at the end.
 * A routing slip visits endpoints in order and has no word for "undo step two". Rebuilding those guarantees on
 * top of it would mean error handlers and compensation routes around every step: more code than the class it
 * replaces, and the resilience tests of Day 5 would be testing something else. The preview has no side effect,
 * so it has nothing to undo, and it is where the two patterns fit.
 */
@Component
public class CheckoutPreviewRoutes extends RouteBuilder {

    public static final String SLIP = "direct:checkout-preview";
    public static final String ADAPTIVE = "direct:checkout-preview-adaptive";

    /** The prefix of the step endpoints: {@code direct:preview-store}, ... */
    public static final String STEP = "direct:preview-";

    private final CheckoutPreviewSteps steps;
    private final PreviewItinerary itinerary;
    private final PreviewNavigator navigator;

    public CheckoutPreviewRoutes(CheckoutPreviewSteps steps, PreviewItinerary itinerary,
                                 PreviewNavigator navigator) {
        this.steps = steps;
        this.itinerary = itinerary;
        this.navigator = navigator;
    }

    @Override
    public void configure() {
        // The caller is a controller on a request's thread: an exception goes straight back to it, where the
        // error contract turns it into a problem document. No error handler of Camel's in between.
        errorHandler(noErrorHandler());

        // ---- Lab 2: the routing slip ------------------------------------------------------------------------
        // The expression is evaluated ONCE, when the message arrives: a comma-separated list of endpoints. The
        // message then visits them in that order, each getting what the one before returned.
        from(SLIP)
                .routeId("checkout-preview")
                .setHeader("previewSlip", method(itinerary, "slipFor"))
                .log("Preview for store ${body.storeKey}: the slip is ${header.previewSlip}")
                .routingSlip(header("previewSlip"));

        // ---- Lab 3: the dynamic router ----------------------------------------------------------------------
        // The method is called AGAIN after every step, with the message as it is then, until it returns null.
        from(ADAPTIVE)
                .routeId("checkout-preview-adaptive")
                .dynamicRouter(method(navigator, "next"))
                .log("Adaptive preview for store ${body.storeKey} went ${body.steps}");

        // ---- the steps: reusable endpoints, one bean call each ----------------------------------------------
        for (String step : new String[] {"store", "catalog", "limit", "pricing", "refused"}) {
            from(STEP + step)
                    .routeId("preview-" + step)
                    .bean(steps, step);
        }
    }
}
