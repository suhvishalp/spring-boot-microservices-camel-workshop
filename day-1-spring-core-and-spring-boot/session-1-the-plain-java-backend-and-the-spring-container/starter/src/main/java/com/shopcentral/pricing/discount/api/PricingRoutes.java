package com.shopcentral.pricing.discount.api;

import com.shopcentral.pricing.discount.application.PricingService;
import com.shopcentral.pricing.discount.application.QuoteRequest;
import com.shopcentral.shared.domain.InvalidRequestException;
import com.shopcentral.shared.http.HttpApi;
import com.shopcentral.shared.http.Response;
import com.shopcentral.shared.http.Routes;

// TODO(lab-2.7): @Component
public final class PricingRoutes implements Routes {

    private final PricingService pricing;

    // TODO(lab-3.6): take the DiscountRuleDirectory as a second constructor parameter and keep it in a field
    public PricingRoutes(PricingService pricing) {
        this.pricing = pricing;
    }

    @Override
    public void register(HttpApi api) {
        api.get("/api/pricing/prices/{sku}", request -> {
            String currency = request.queryParam("currency")
                    .orElseThrow(() -> new InvalidRequestException("The query parameter 'currency' is required"));
            return Response.ok(pricing.price(request.pathParam("sku"), currency));
        });
        // TODO(lab-3.6): GET /api/pricing/discount-rules answers with rules.inChainOrder()
        api.post("/api/pricing/quotes", request -> Response.ok(pricing.quote(request.body(QuoteRequest.class))));
    }
}
