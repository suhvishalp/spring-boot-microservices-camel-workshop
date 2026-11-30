package com.shopcentral.order.catalog.infrastructure;

import com.shopcentral.order.catalog.domain.ProductLookup;
import com.shopcentral.order.catalog.domain.SkuInfo;
import com.shopcentral.order.shared.infrastructure.UpstreamErrors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;

/**
 * The {@link ProductLookup} port, answered by catalog-service through the {@code @HttpExchange} client. Active
 * when {@code shopcentral.clients.catalog.client} is {@code http-exchange}; {@link FeignProductLookup} is the
 * other choice.
 */
@Component
@ConditionalOnProperty(name = "shopcentral.clients.catalog.client", havingValue = "http-exchange",
        matchIfMissing = true)
public class HttpExchangeProductLookup implements ProductLookup {

    private final CatalogHttpApi catalog;

    public HttpExchangeProductLookup(CatalogHttpApi catalog) {
        this.catalog = catalog;
    }

    @Override
    @Retry(name = "catalog")     // a GET: asking twice is as good as asking once (D5-S1 Lab 3)
    public SkuInfo bySku(String sku) {
        try {
            return catalog.variant(sku);
        } catch (ResourceAccessException e) {       // no answer at all: refused, or too slow
            throw UpstreamErrors.ofFailure(CatalogClientConfiguration.SERVICE, e);
        }
    }
}
