package com.shopcentral.catalog.store.domain;

/** A storefront for one country: it decides the currency a shopper pays in. */
public record Store(String key, String name, String countryCode, String currencyCode) {
}
