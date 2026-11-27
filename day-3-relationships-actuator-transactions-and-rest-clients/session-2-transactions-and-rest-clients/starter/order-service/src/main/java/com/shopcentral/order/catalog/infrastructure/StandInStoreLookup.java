package com.shopcentral.order.catalog.infrastructure;

import java.util.Map;

import com.shopcentral.order.catalog.domain.StoreInfo;
import com.shopcentral.order.catalog.domain.StoreLookup;
import com.shopcentral.shared.domain.NotFoundException;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * <strong>A STAND-IN, not a client.</strong> It answers for catalog-service from two fixed values and sends no
 * request, so that order-service can start while the real client is not written yet. Lab 3 deletes this class
 * and makes {@link RestTemplateStoreLookup} the {@link StoreLookup} bean.
 */
@Component
public class StandInStoreLookup implements StoreLookup {

    private static final Map<String, StoreInfo> STORES = Map.of(
            "in", new StoreInfo("in", "INR"),
            "uk", new StoreInfo("uk", "GBP"));

    public StandInStoreLookup() {
        LoggerFactory.getLogger(StandInStoreLookup.class)
                .warn("STAND-IN: stores are answered from fixed values, catalog-service is not asked (until Lab 3)");
    }

    @Override
    public StoreInfo find(String storeKey) {
        StoreInfo store = STORES.get(storeKey);
        if (store == null) {
            throw new NotFoundException("Store", storeKey);
        }
        return store;
    }
}
