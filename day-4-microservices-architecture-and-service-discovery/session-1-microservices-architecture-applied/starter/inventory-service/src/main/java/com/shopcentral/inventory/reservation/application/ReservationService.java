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
        // TODO(lab-2.2) one local transaction: answer the reservation that already exists for this reference;
        //   otherwise check and hold every line (stock.find, stock.reserve), save the reservation, log it.
        //   A line that cannot be held throws, and the transaction takes back the lines held before it.
        throw new UnsupportedOperationException("TODO(lab-2.2)");
    }

    @Transactional(readOnly = true)
    public Reservation get(String id) {
        return reservations.find(id).orElseThrow(() -> new NotFoundException("Reservation", id));
    }

    /** Gives the units back. Releasing a released reservation changes nothing: the request can be repeated. */
    public void release(String id) {
        // TODO(lab-2.3) give the units of every line back and save the reservation as released;
        //   a reservation that is already released is left as it is.
        throw new UnsupportedOperationException("TODO(lab-2.3)");
    }
}
