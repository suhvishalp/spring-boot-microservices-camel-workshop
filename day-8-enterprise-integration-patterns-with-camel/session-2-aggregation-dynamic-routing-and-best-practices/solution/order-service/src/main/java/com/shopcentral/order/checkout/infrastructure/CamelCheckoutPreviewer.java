package com.shopcentral.order.checkout.infrastructure;

import java.util.List;

import com.shopcentral.order.checkout.domain.CheckoutPreview;
import com.shopcentral.order.checkout.domain.CheckoutPreviewer;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.ProducerTemplate;
import org.springframework.stereotype.Component;

/**
 * The adapter of {@link CheckoutPreviewer}: it asks one of the two preview routes and waits for the answer
 * ({@code requestBody}: request and reply, where the order events' {@code sendBody} only sends).
 *
 * <p>An exception in a route comes back wrapped in a {@code CamelExecutionException}. The wrapping is taken off
 * here, so that the error contract sees what it knows: an {@code UpstreamException} is a 502, not a 500.
 */
@Component
public class CamelCheckoutPreviewer implements CheckoutPreviewer {

    private final ProducerTemplate camel;

    public CamelCheckoutPreviewer(ProducerTemplate camel) {
        this.camel = camel;
    }

    @Override
    public CheckoutPreview preview(String storeKey, String email, List<CheckoutPreview.Item> items) {
        return ask(CheckoutPreviewRoutes.SLIP, CheckoutPreview.of(storeKey, email, items));
    }

    @Override
    public CheckoutPreview adaptivePreview(String storeKey, String email, List<CheckoutPreview.Item> items) {
        return ask(CheckoutPreviewRoutes.ADAPTIVE, CheckoutPreview.of(storeKey, email, items));
    }

    private CheckoutPreview ask(String endpoint, CheckoutPreview preview) {
        try {
            return camel.requestBody(endpoint, preview, CheckoutPreview.class);
        } catch (CamelExecutionException failure) {
            if (failure.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw failure;
        }
    }
}
