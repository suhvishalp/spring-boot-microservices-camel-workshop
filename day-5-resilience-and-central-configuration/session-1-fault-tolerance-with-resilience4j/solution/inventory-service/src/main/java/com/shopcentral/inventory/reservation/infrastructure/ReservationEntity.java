package com.shopcentral.inventory.reservation.infrastructure;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import com.shopcentral.inventory.reservation.domain.ReservationStatus;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;

/** A row of {@code inventory.reservations}, with its lines in {@code reservation_lines}. */
@Entity
@Table(name = "reservations")
public class ReservationEntity {

    @Id
    @Column(length = 36, updatable = false)
    private String id;

    /** What the caller reserved for. Unique: the database refuses a second reservation for the same checkout. */
    @Column(nullable = false, unique = true, updatable = false, length = 64)
    private String reference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ReservationStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @ElementCollection
    @CollectionTable(name = "reservation_lines", joinColumns = @JoinColumn(name = "reservation_id"))
    @MapKeyColumn(name = "sku", length = 64)
    @Column(name = "quantity", nullable = false)
    private Map<String, Integer> lines = new LinkedHashMap<>();

    protected ReservationEntity() {
    }

    public ReservationEntity(String id, String reference, ReservationStatus status, Map<String, Integer> lines,
                             Instant createdAt) {
        this.id = id;
        this.reference = reference;
        this.status = status;
        this.lines.putAll(lines);
        this.createdAt = createdAt;
    }

    public void setStatus(ReservationStatus status) {
        this.status = status;
    }

    public String getId() {
        return id;
    }

    public String getReference() {
        return reference;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public Map<String, Integer> getLines() {
        return lines;
    }
}
