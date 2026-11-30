package com.shopcentral.catalog.product.domain;

/** One sellable version of a product, identified by its SKU: the kurta in size M. */
public record Variant(String sku, String name) {
}
