package com.shopcentral.order.inventory.domain;

/**
 * A reservation as order-service sees it: the id to release it by.
 *
 * @param id {@code null} when inventory could not be asked and the checkout went on without it
 */
public record StockReservation(String id, String reference, String status) {

    /** Not a reservation: the place of one, when the order is taken although inventory is unavailable. */
    public static StockReservation unconfirmed(String reference) {
        return new StockReservation(null, reference, "UNCONFIRMED");
    }

    /** Whether inventory really holds the stock. */
    public boolean confirmed() {
        return id != null;
    }
}
