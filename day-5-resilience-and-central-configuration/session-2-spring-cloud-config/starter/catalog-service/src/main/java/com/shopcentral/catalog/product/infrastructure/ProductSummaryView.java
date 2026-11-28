package com.shopcentral.catalog.product.infrastructure;

/**
 * A projection: Spring Data implements this interface and selects only these three columns, instead of loading
 * whole entities to throw most of them away.
 */
public interface ProductSummaryView {

    String getProductKey();

    String getName();

    String getBrand();
}
