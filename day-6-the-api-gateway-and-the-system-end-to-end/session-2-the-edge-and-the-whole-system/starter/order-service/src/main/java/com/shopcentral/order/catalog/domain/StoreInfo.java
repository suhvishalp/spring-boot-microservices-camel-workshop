package com.shopcentral.order.catalog.domain;

/** What order-service needs to know of a store: that it exists, and its currency. Its own type, not catalog's. */
public record StoreInfo(String key, String currencyCode) {
}
