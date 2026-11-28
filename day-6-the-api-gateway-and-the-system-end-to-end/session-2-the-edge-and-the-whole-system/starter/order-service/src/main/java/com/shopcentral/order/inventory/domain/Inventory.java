package com.shopcentral.order.inventory.domain;

import java.util.List;

/** The way to inventory. */
public interface Inventory {

    record Item(String sku, int quantity) {
    }

    /**
     * Holds the stock for a checkout.
     *
     * @param reference our name for the checkout, chosen before the request is sent: the idempotency key.
     *                  Asking twice with the same reference reserves once, so the request may be repeated
     * @throws com.shopcentral.shared.domain.ConflictException when there is not enough stock
     * @throws com.shopcentral.shared.domain.UpstreamException when inventory could not be asked, or did not
     *                                                         answer; {@code outcomeUnknown()} says whether stock may be held all the same
     */
    StockReservation reserve(String reference, List<Item> items);

    /** Gives the stock back: the compensation for {@link #reserve}. Safe to repeat. */
    void release(String reservationId);

    /**
     * Gives back whatever is held under a reference, if anything is. For the checkout whose reservation request
     * got no answer: it has no id, but it knows the reference it chose. Safe to repeat.
     */
    void releaseByReference(String reference);
}
