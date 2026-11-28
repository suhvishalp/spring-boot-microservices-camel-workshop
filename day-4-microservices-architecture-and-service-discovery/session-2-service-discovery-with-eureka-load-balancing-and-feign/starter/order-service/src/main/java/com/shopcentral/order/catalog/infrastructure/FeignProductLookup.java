package com.shopcentral.order.catalog.infrastructure;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;

import com.shopcentral.order.catalog.domain.ProductLookup;
import com.shopcentral.order.catalog.domain.SkuInfo;
import com.shopcentral.shared.domain.UpstreamException;
import feign.RetryableException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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
    public SkuInfo bySku(String sku) {
        // TODO(lab-4.3) call the Feign client; a RetryableException (Feign's "no answer at all") becomes
        // UpstreamException.timeout or UpstreamException.unreachable
        throw new UnsupportedOperationException("TODO(lab-4.3)");
    }
}
