package com.shopcentral.order.catalog.infrastructure;

import com.shopcentral.order.catalog.domain.ProductLookup;
import com.shopcentral.order.catalog.domain.SkuInfo;
import com.shopcentral.order.shared.infrastructure.UpstreamErrors;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;

/** The {@link ProductLookup} port, answered by catalog-service through the declarative client. */
// TODO(lab-4.1) delete StandInProductLookup, then make this class the ProductLookup bean: @Component
public class HttpExchangeProductLookup implements ProductLookup {

    private final CatalogHttpApi catalog;

    public HttpExchangeProductLookup(CatalogHttpApi catalog) {
        this.catalog = catalog;
    }

    @Override
    public SkuInfo bySku(String sku) {
        // TODO(lab-4.4) ask the catalogue through the interface; "no answer at all" becomes an UpstreamException
        throw new UnsupportedOperationException("TODO(lab-4.4)");
    }
}
