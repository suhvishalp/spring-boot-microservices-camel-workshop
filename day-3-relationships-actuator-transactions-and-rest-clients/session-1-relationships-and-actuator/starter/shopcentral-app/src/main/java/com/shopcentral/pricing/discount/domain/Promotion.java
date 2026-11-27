package com.shopcentral.pricing.discount.domain;

/** A percentage off one SKU, with the name the shopper sees. */
public record Promotion(String sku, int percent, String name) {
}
