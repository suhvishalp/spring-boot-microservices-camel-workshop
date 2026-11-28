package com.shopcentral.order.order.infrastructure;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.shopcentral.order.order.domain.OrderStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

/** A row of {@code orders.orders}. Amounts are minor units of {@code currencyCode}. */
@Entity
@Table(name = "orders")
public class OrderEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_number", nullable = false, unique = true, updatable = false, length = 16)
    private String orderNumber;

    @Column(name = "store_key", nullable = false, length = 32)
    private String storeKey;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(name = "currency_code", nullable = false, length = 3)
    private String currencyCode;

    @Column(nullable = false)
    private long subtotal;

    @Column(name = "discount_total", nullable = false)
    private long discountTotal;

    @Column(nullable = false)
    private long total;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private OrderStatus status;

    @Column(name = "placed_at", nullable = false)
    private Instant placedAt;

    @Column(name = "reservation_id", length = 36)
    private String reservationId;

    /** The lines are part of the order: saved with it (cascade), and never without it. */
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<OrderLineEntity> lines = new ArrayList<>();

    protected OrderEntity() {
    }

    public OrderEntity(String orderNumber, String storeKey, String email, String currencyCode, long subtotal,
                       long discountTotal, long total, OrderStatus status, Instant placedAt, String reservationId) {
        this.orderNumber = orderNumber;
        this.storeKey = storeKey;
        this.email = email;
        this.currencyCode = currencyCode;
        this.subtotal = subtotal;
        this.discountTotal = discountTotal;
        this.total = total;
        this.status = status;
        this.placedAt = placedAt;
        this.reservationId = reservationId;
    }

    public void addLine(String sku, String name, int quantity, long unitPrice, long lineTotal) {
        lines.add(new OrderLineEntity(this, sku, name, quantity, unitPrice, lineTotal));
    }

    public String getOrderNumber() {
        return orderNumber;
    }

    public String getStoreKey() {
        return storeKey;
    }

    public String getEmail() {
        return email;
    }

    public String getCurrencyCode() {
        return currencyCode;
    }

    public long getSubtotal() {
        return subtotal;
    }

    public long getDiscountTotal() {
        return discountTotal;
    }

    public long getTotal() {
        return total;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public Instant getPlacedAt() {
        return placedAt;
    }

    public String getReservationId() {
        return reservationId;
    }

    public List<OrderLineEntity> getLines() {
        return lines;
    }
}
