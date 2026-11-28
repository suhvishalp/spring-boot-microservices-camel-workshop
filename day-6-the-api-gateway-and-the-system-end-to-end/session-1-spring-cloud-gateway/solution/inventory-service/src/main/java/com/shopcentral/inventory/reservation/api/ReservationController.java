package com.shopcentral.inventory.reservation.api;

import java.net.URI;
import java.util.List;

import com.shopcentral.inventory.reservation.application.ReservationService;
import com.shopcentral.inventory.reservation.domain.Reservation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Reservations: {@code POST} holds stock, {@code DELETE} gives it back. */
@RestController
@RequestMapping("/api/inventory/reservations")
public class ReservationController {

    public record ReserveRequest(@NotBlank String reference, @NotEmpty List<@Valid Line> lines) {

        public record Line(@NotBlank String sku, @Min(1) int quantity) {
        }
    }

    private final ReservationService reservations;

    public ReservationController(ReservationService reservations) {
        this.reservations = reservations;
    }

    /** 201 for a new reservation; 200 with the existing one when the reference was used before. */
    @PostMapping
    public ResponseEntity<Reservation> reserve(@Valid @RequestBody ReserveRequest request) {
        ReservationService.Outcome outcome = reservations.reserve(request.reference(), request.lines().stream()
                .map(line -> new Reservation.Line(line.sku(), line.quantity())).toList());
        Reservation reservation = outcome.reservation();
        return outcome.created()
                ? ResponseEntity.created(URI.create("/api/inventory/reservations/" + reservation.id()))
                        .body(reservation)
                : ResponseEntity.ok(reservation);
    }

    @GetMapping("/{id}")
    public Reservation get(@PathVariable String id) {
        return reservations.get(id);
    }

    /** Releases the reservation: 204, the first time and every time after. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> release(@PathVariable String id) {
        reservations.release(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Releases whatever is held under a reference: 204 whether there was something or not. For the caller whose
     * reservation request timed out, so that it has no id to release by.
     */
    @DeleteMapping
    public ResponseEntity<Void> releaseByReference(@RequestParam @NotBlank String reference) {
        reservations.releaseByReference(reference);
        return ResponseEntity.noContent().build();
    }
}
