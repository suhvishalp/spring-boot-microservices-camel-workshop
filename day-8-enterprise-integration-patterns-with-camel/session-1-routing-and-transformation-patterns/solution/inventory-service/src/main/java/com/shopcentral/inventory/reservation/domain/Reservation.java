package com.shopcentral.inventory.reservation.domain;

import java.util.List;

/**
 * Units held for one checkout.
 *
 * @param reference the caller's name for what it is reserving for; one reservation per reference
 */
public record Reservation(String id, String reference, ReservationStatus status, List<Line> lines) {

    public record Line(String sku, int quantity) {
    }

    public Reservation {
        lines = List.copyOf(lines);
    }

    public Reservation released() {
        return new Reservation(id, reference, ReservationStatus.RELEASED, lines);
    }
}
