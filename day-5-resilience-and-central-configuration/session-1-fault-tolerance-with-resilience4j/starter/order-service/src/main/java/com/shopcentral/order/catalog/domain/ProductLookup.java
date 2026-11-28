package com.shopcentral.order.catalog.domain;

/** The way to the catalogue's products, by SKU. */
public interface ProductLookup {

    /** @throws com.shopcentral.shared.domain.NotFoundException when no product sells this SKU */
    SkuInfo bySku(String sku);
}
