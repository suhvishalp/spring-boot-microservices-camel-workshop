package com.shopcentral.inventory.reservation.infrastructure;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import com.shopcentral.inventory.reservation.domain.Reservation;
import com.shopcentral.inventory.reservation.domain.ReservationRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class JpaReservationRepository implements ReservationRepository {

    private final ReservationJpaRepository jpa;
    private final Clock clock;

    public JpaReservationRepository(ReservationJpaRepository jpa, Clock clock) {
        this.jpa = jpa;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Reservation> find(String id) {
        return jpa.findById(id).map(JpaReservationRepository::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Reservation> findByReference(String reference) {
        return jpa.findByReference(reference).map(JpaReservationRepository::toDomain);
    }

    @Override
    public void save(Reservation reservation) {
        ReservationEntity entity = jpa.findById(reservation.id()).orElse(null);
        if (entity == null) {
            Map<String, Integer> lines = new LinkedHashMap<>();
            reservation.lines().forEach(line -> lines.merge(line.sku(), line.quantity(), Integer::sum));
            entity = new ReservationEntity(reservation.id(), reservation.reference(), reservation.status(), lines,
                    clock.instant());
        } else {
            entity.setStatus(reservation.status());
        }
        jpa.saveAndFlush(entity);
    }

    private static Reservation toDomain(ReservationEntity entity) {
        return new Reservation(entity.getId(), entity.getReference(), entity.getStatus(),
                entity.getLines().entrySet().stream()
                        .map(line -> new Reservation.Line(line.getKey(), line.getValue())).toList());
    }
}
