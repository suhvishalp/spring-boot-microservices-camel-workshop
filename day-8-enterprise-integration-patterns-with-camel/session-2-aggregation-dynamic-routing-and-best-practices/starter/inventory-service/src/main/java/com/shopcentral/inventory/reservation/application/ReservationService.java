package com.shopcentral.inventory.reservation.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.shopcentral.inventory.reservation.domain.Reservation;
import com.shopcentral.inventory.reservation.domain.ReservationRepository;
import com.shopcentral.inventory.reservation.domain.ReservationStatus;
import com.shopcentral.inventory.stock.domain.StockLevel;
import com.shopcentral.inventory.stock.domain.StockRepository;
import com.shopcentral.shared.domain.ConflictException;
import com.shopcentral.shared.domain.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reserving and releasing stock. Each use case is one local transaction in the {@code inventory} database:
 * every line of a reservation is held, or none is. What happens in the other services' databases is not, and
 * cannot be, part of it.
 */
@Service
@Transactional
public class ReservationService {

    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);

    private final ReservationRepository reservations;
    private final StockRepository stock;

    public ReservationService(ReservationRepository reservations, StockRepository stock) {
        this.reservations = reservations;
        this.stock = stock;
    }

    /** What {@link #reserve} did: a reservation, and whether this call made it. */
    public record Outcome(Reservation reservation, boolean created) {
    }

    /**
     * Holds the lines for {@code reference}. Asked again with the same reference, it answers the reservation
     * that is already there and holds nothing twice: the caller may repeat the request when it did not get
     * the first answer.
     */
    public Outcome reserve(String reference, List<Reservation.Line> lines) {
        Optional<Reservation> existing = reservations.findByReference(reference);
        if (existing.isPresent()) {
            return new Outcome(existing.get(), false);
        }
        for (Reservation.Line line : lines) {
            StockLevel level = stock.find(line.sku())
                    .orElseThrow(() -> new NotFoundException("Stock for SKU", line.sku()));
            if (level.available() < line.quantity()) {
                // Thrown inside the transaction: the lines held so far in this loop are rolled back.
                throw new ConflictException("Only " + level.available() + " of " + line.sku()
                        + " available, " + line.quantity() + " wanted");
            }
            stock.reserve(line.sku(), line.quantity());
        }
        Reservation reservation = new Reservation(UUID.randomUUID().toString(), reference,
                ReservationStatus.HELD, lines);
        reservations.save(reservation);
        log.info("Reserved {} for {}: {}", reservation.id(), reference, lines);
        return new Outcome(reservation, true);
    }

    @Transactional(readOnly = true)
    public Reservation get(String id) {
        return reservations.find(id).orElseThrow(() -> new NotFoundException("Reservation", id));
    }

    /** Gives the units back. Releasing a released reservation changes nothing: the request can be repeated. */
    public void release(String id) {
        Reservation reservation = get(id);
        if (reservation.status() == ReservationStatus.RELEASED) {
            return;
        }
        for (Reservation.Line line : reservation.lines()) {
            stock.reserve(line.sku(), -line.quantity());
        }
        reservations.save(reservation.released());
        log.info("Released {} of {}", id, reservation.reference());
    }

    /**
     * The same, for a caller that never learned the id: it sent a reservation request, got no answer, and does
     * not know whether stock is held. It knows the reference it chose, so it can say "whatever you hold under
     * this name, let go of it". Nothing held under it is not an error: then the request never arrived.
     *
     * @return whether there was a reservation under that reference
     */
    public boolean releaseByReference(String reference) {
        Optional<Reservation> reservation = reservations.findByReference(reference);
        reservation.ifPresent(found -> release(found.id()));
        if (reservation.isEmpty()) {
            log.info("Nothing is held under {}: nothing to release", reference);
        }
        return reservation.isPresent();
    }
}
