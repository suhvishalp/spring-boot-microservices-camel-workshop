package com.shopcentral.order.catalog.infrastructure;

import java.util.Map;

import com.shopcentral.order.catalog.domain.ProductLookup;
import com.shopcentral.order.catalog.domain.SkuInfo;
import com.shopcentral.shared.domain.NotFoundException;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * <strong>A STAND-IN, not a client.</strong> It knows four SKUs by heart and sends no request, so that
 * order-service can start while the real client is not written yet. Lab 4 deletes this class and makes
 * {@link HttpExchangeProductLookup} the {@link ProductLookup} bean.
 */
@Component
public class StandInProductLookup implements ProductLookup {

    private static final Map<String, SkuInfo> SKUS = Map.of(
            "KURTA-M", new SkuInfo("KURTA-M", "Size M", "cotton-kurta", "Cotton Kurta", "PUBLISHED"),
            "SPEAKER-BLK", new SkuInfo("SPEAKER-BLK", "Black", "boom-speaker", "Boom Speaker", "PUBLISHED"),
            "BOOK-JAVA-PB", new SkuInfo("BOOK-JAVA-PB", "Paperback", "java-handbook", "The Java Handbook", "PUBLISHED"),
            "RAINCOAT-M", new SkuInfo("RAINCOAT-M", "Size M", "rain-jacket", "Rain Jacket", "DRAFT"));

    public StandInProductLookup() {
        LoggerFactory.getLogger(StandInProductLookup.class)
                .warn("STAND-IN: four SKUs are answered from fixed values, catalog-service is not asked (until Lab 4)");
    }

    @Override
    public SkuInfo bySku(String sku) {
        SkuInfo info = SKUS.get(sku);
        if (info == null) {
            throw new NotFoundException("SKU", sku);
        }
        return info;
    }
}
