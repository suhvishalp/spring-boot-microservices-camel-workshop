package com.shopcentral.inventory.reservation.domain;

import java.util.Optional;

public interface ReservationRepository {

    Optional<Reservation> find(String id);

    Optional<Reservation> findByReference(String reference);

    void save(Reservation reservation);
}
