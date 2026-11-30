package com.shopcentral.order.checkout.infrastructure;

import com.shopcentral.order.checkout.application.CheckoutPreviewProperties;
import com.shopcentral.order.checkout.domain.CheckoutPreview;
import org.springframework.stereotype.Component;

/**
 * The dynamic router of the adaptive checkout preview (D8-S2 Lab 3). Camel asks {@link #next} before the first
 * step and again after every step, each time with the message as the last step left it; the answer is the
 * endpoint to go to, or {@code null}: finished.
 *
 * <p>The difference to the routing slip is when the way is known. The slip is written before the trip. Here
 * every answer can depend on what the trip has found so far: a preview that was refused goes nowhere else, and
 * the daily limit is only asked for an order that is worth asking for.
 */
@Component
public class PreviewNavigator {

    private final CheckoutPreviewProperties properties;

    public PreviewNavigator(CheckoutPreviewProperties properties) {
        this.properties = properties;
    }

    public String next(CheckoutPreview preview) {
        if (!preview.orderable()) {
            // Refused: say so once, and stop. No step after this could change the answer.
            return preview.went("refused") ? null : CheckoutPreviewRoutes.STEP + "refused";
        }
        if (!preview.went("store")) {
            return CheckoutPreviewRoutes.STEP + "store";
        }
        if (!preview.went("catalog")) {
            return CheckoutPreviewRoutes.STEP + "catalog";
        }
        if (!preview.went("pricing")) {
            return CheckoutPreviewRoutes.STEP + "pricing";
        }
        // Decided by the result of a step: only now is the total known.
        if (!preview.went("limit") && preview.email() != null && preview.total() != null
                && preview.total().centAmount() > properties.limitAbove()) {
            return CheckoutPreviewRoutes.STEP + "limit";
        }
        return null;
    }
}
