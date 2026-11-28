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
@Component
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
        this.pricing = builder
                .baseUrl(clients.pricing().baseUrl())
                // Without this there is no read timeout at all: one slow service holds our threads for ever.
                // TODO(lab-2.2) ask for the timeouts of this service, not for the defaults
                .requestFactory(clients.requestFactory())
                .build();
    }

    @Override
    public PriceQuote quote(String currencyCode, List<Item> items) {
        try {
            return pricing.post()
                    .uri("/api/pricing/quotes")
                    .contentType(MediaType.APPLICATION_JSON)     // Content-Type: what we send
                    .accept(MediaType.APPLICATION_JSON)          // Accept: what we can read
                    .body(new QuoteRequest(currencyCode, items))
                    .retrieve()
                    // Without a status handler a 404 is an HttpClientErrorException, and our caller gets a 500.
                    .onStatus(HttpStatusCode::isError, (request, response) -> {
                        throw UpstreamErrors.ofResponse(SERVICE, response);
                    })
                    .body(PriceQuote.class);
        } catch (ResourceAccessException e) {       // no answer at all: refused, or too slow
            throw UpstreamErrors.ofFailure(SERVICE, e);
        }
    }
}
