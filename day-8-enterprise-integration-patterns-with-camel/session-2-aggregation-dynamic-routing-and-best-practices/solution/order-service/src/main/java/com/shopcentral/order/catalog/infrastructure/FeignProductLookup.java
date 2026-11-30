package com.shopcentral.order.catalog.infrastructure;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;

import com.shopcentral.order.catalog.domain.ProductLookup;
import com.shopcentral.order.catalog.domain.SkuInfo;
import com.shopcentral.shared.domain.UpstreamException;
import feign.RetryableException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.stereotype.Component;

/**
 * The {@link ProductLookup} port, answered by catalog-service through the Feign client. Active when
 * {@code shopcentral.clients.catalog.client} is {@code feign}. The checkout does not know which of the two
 * adapters it talks to: both are behind the same port.
 */
@Component
@ConditionalOnProperty(name = "shopcentral.clients.catalog.client", havingValue = "feign")
public class FeignProductLookup implements ProductLookup {

    private final CatalogFeignClient catalog;

    public FeignProductLookup(CatalogFeignClient catalog) {
        this.catalog = catalog;
    }

    @Override
    @Retry(name = "catalog")     // a GET: asking twice is as good as asking once (D5-S1 Lab 3)
    public SkuInfo bySku(String sku) {
        try {
            return catalog.variant(sku);
        } catch (RetryableException e) {        // Feign's name for "no answer at all": refused, or too slow
            boolean tooSlow = e.getCause() instanceof SocketTimeoutException
                    || e.getCause() instanceof HttpTimeoutException;
            throw tooSlow ? UpstreamException.timeout(CatalogClientConfiguration.SERVICE, e)
                    : UpstreamException.unreachable(CatalogClientConfiguration.SERVICE, e);
        }
    }
}
