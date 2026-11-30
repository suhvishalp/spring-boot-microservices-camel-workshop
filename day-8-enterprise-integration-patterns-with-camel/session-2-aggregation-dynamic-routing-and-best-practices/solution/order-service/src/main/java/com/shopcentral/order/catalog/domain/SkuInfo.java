package com.shopcentral.order.catalog.domain;

/** What order-service needs to know of a SKU: the names for the order line, and whether it is on sale. */
public record SkuInfo(String sku, String name, String productKey, String productName, String status) {

    public boolean onSale() {
        return "PUBLISHED".equals(status);
    }

    /** The name on an order line: "Cotton Kurta, Size M". */
    public String lineName() {
        return productName + ", " + name;
    }
}
