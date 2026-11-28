package com.shopcentral.inventory.reservation.infrastructure;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ReservationJpaRepository extends JpaRepository<ReservationEntity, String> {

    Optional<ReservationEntity> findByReference(String reference);
}
