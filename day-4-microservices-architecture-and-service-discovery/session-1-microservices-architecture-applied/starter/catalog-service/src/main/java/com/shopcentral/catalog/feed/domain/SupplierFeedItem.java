package com.shopcentral.catalog.feed.domain;

/** One line of a supplier's feed: a SKU, and the product it belongs to. */
public record SupplierFeedItem(String productKey, String name, String brand, String categoryKey, String sku,
                               String variantName) {
}
