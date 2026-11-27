package com.shopcentral.pricing.discount.api;

import java.util.List;

import com.shopcentral.pricing.discount.application.DiscountRuleDirectory;
import com.shopcentral.pricing.discount.application.PricingService;
import com.shopcentral.pricing.discount.application.QuoteRequest;
import com.shopcentral.pricing.discount.domain.Quote;
import com.shopcentral.pricing.price.domain.Price;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/pricing")
public class PricingController {

    private final PricingService pricing;
    private final DiscountRuleDirectory rules;

    public PricingController(PricingService pricing, DiscountRuleDirectory rules) {
        this.pricing = pricing;
        this.rules = rules;
    }

    @GetMapping("/prices/{sku}")
    public Price price(@PathVariable String sku, @RequestParam String currency) {
        return pricing.price(sku, currency);
    }

    @GetMapping("/discount-rules")
    public List<DiscountRuleDirectory.Entry> discountRules() {
        return rules.inChainOrder();
    }

    /** A quote is worked out, not stored: 200, not 201. */
    // TODO(lab-4.3): validate the body. The constraints are on QuoteRequest already; read them.
    @PostMapping("/quotes")
    public Quote quote(@RequestBody QuoteRequest request) {
        return pricing.quote(request);
    }
}
