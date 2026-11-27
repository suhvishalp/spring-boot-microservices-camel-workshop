package com.shopcentral.pricing.discount.api;

import com.shopcentral.pricing.discount.application.DiscountRuleDirectory;
import com.shopcentral.pricing.discount.application.PricingService;
import com.shopcentral.pricing.discount.application.QuoteRequest;
import com.shopcentral.shared.domain.InvalidRequestException;
import com.shopcentral.shared.http.HttpApi;
import com.shopcentral.shared.http.Response;
import com.shopcentral.shared.http.Routes;
import org.springframework.stereotype.Component;

@Component
public final class PricingRoutes implements Routes {

    private final PricingService pricing;
    private final DiscountRuleDirectory rules;

    public PricingRoutes(PricingService pricing, DiscountRuleDirectory rules) {
        this.pricing = pricing;
        this.rules = rules;
    }

    @Override
    public void register(HttpApi api) {
        api.get("/api/pricing/prices/{sku}", request -> {
            String currency = request.queryParam("currency")
                    .orElseThrow(() -> new InvalidRequestException("The query parameter 'currency' is required"));
            return Response.ok(pricing.price(request.pathParam("sku"), currency));
        });
        api.get("/api/pricing/discount-rules", request -> Response.ok(rules.inChainOrder()));
        api.post("/api/pricing/quotes", request -> Response.ok(pricing.quote(request.body(QuoteRequest.class))));
    }
}
