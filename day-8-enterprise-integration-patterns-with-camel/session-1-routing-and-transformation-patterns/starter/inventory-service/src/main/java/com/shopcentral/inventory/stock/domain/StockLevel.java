package com.shopcentral.inventory.stock.domain;

/**
 * The stock of one SKU. A SKU is a value here: inventory does not ask the catalogue whether it exists.
 *
 * @param onHand   units in the warehouse
 * @param reserved units of those that are held for orders
 */
public record StockLevel(String sku, int onHand, int reserved) {

    /** What can still be promised to a shopper. */
    public int available() {
        return onHand - reserved;
    }
}
