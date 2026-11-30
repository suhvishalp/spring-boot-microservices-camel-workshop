package com.shopcentral.inventory.reservation.domain;

public enum ReservationStatus {
    /** The units are held for the order. */
    HELD,
    /** The units were given back: the checkout did not complete. */
    RELEASED
}
