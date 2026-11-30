package com.shopcentral.order.checkout.infrastructure;

import java.util.stream.Collectors;

import com.shopcentral.order.checkout.application.CheckoutPreviewProperties;
import com.shopcentral.order.checkout.domain.CheckoutPreview;
import org.springframework.stereotype.Component;

/**
 * The routing slip of a checkout preview (D8-S2 Lab 2): the list of endpoints the message is to visit, worked
 * out once, before the first step, from configuration. The store decides: a store may have a list of its own
 * ({@code shopcentral.checkout.preview.store-steps.<store>}).
 */
@Component
public class PreviewItinerary {

    private final CheckoutPreviewProperties properties;

    public PreviewItinerary(CheckoutPreviewProperties properties) {
        this.properties = properties;
    }

    /** {@code "direct:preview-store,direct:preview-catalog,direct:preview-pricing"}: endpoint URIs, in order. */
    public String slipFor(CheckoutPreview preview) {
        return properties.stepsFor(preview.storeKey()).stream()
                .map(step -> CheckoutPreviewRoutes.STEP + step).collect(Collectors.joining(","));
    }
}
