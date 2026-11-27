package com.shopcentral.order.pricing.infrastructure;

import java.util.List;

import com.shopcentral.order.pricing.domain.PriceQuote;
import com.shopcentral.order.pricing.domain.Pricing;
import com.shopcentral.order.shared.infrastructure.ClientProperties;
import com.shopcentral.order.shared.infrastructure.UpstreamErrors;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * The {@link Pricing} port, answered by pricing-service through a {@code RestClient}: Spring's synchronous HTTP
 * client with a fluent API. One client object per service we call, built once and reused.
 */
// TODO(lab-3.1) delete StandInPricing, then make this class the Pricing bean: @Component
public class RestClientPricing implements Pricing {

    static final String SERVICE = "pricing-service";

    /** The body pricing-service expects for a quote. */
    record QuoteRequest(String currencyCode, List<Item> lines) {
    }

    private final RestClient pricing;

    /**
     * {@code RestClient.Builder} is injected, not {@code RestClient.builder()} called: Boot's builder carries the
     * application's JSON mapper, its metrics and every {@code RestClientCustomizer} bean. It is a prototype, so
     * what is set here stays with this client.
     */
    public RestClientPricing(RestClient.Builder builder, ClientProperties clients) {
        // TODO(lab-3.2) the base URL of pricing-service, and the request factory that has the two timeouts
        this.pricing = builder.build();
    }

    @Override
    public PriceQuote quote(String currencyCode, List<Item> items) {
        // TODO(lab-3.3) POST /api/pricing/quotes with Content-Type and Accept, and read the answer
        // TODO(lab-3.4) an error status and "no answer at all" become the exceptions of our error contract
        throw new UnsupportedOperationException("TODO(lab-3.3)");
    }
}
