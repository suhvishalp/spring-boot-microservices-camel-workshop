package com.shopcentral.order.inventory.domain;

import java.util.List;

/** The way to inventory. */
public interface Inventory {

    record Item(String sku, int quantity) {
    }

    /**
     * Holds the stock for a checkout.
     *
     * @param reference our name for the checkout; asking twice with the same reference reserves once
     * @throws com.shopcentral.shared.domain.ConflictException when there is not enough stock
     */
    StockReservation reserve(String reference, List<Item> items);

    /** Gives the stock back: the compensation for {@link #reserve}. Safe to repeat. */
    void release(String reservationId);
}
