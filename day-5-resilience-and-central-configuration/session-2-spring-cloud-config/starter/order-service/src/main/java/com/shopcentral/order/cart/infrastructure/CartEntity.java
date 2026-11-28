package com.shopcentral.order.cart.infrastructure;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import com.shopcentral.order.cart.domain.CartStatus;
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
import jakarta.persistence.Version;

/** A row of {@code orders.carts}, with its lines in {@code cart_lines}. */
@Entity
@Table(name = "carts")
public class CartEntity {

    /** A UUID, made by us: a cart's address must not be guessable, and nobody has to ask the database for it. */
    @Id
    @Column(length = 36, updatable = false)
    private String id;

    @Column(name = "store_key", nullable = false, updatable = false, length = 32)
    private String storeKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private CartStatus status = CartStatus.OPEN;

    /**
     * Optimistic locking. Hibernate adds the version to every update,
     * {@code update carts set ..., version = 4 where id = ? and version = 3}, and counts the rows: one row, fine;
     * no row, somebody else was faster, and the answer is an {@code OptimisticLockingFailureException}. Nobody
     * waits and nothing is locked while a shopper thinks; the conflict is noticed when it happens.
     *
     * <p>Never set by our code. A change to {@link #lines} counts as a change to the cart.
     */
    @Version
    private long version;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** SKU and quantity. Not entities: values that belong to the cart, kept in a table of their own. */
    @ElementCollection
    @CollectionTable(name = "cart_lines", joinColumns = @JoinColumn(name = "cart_id"))
    @MapKeyColumn(name = "sku", length = 64)
    @Column(name = "quantity", nullable = false)
    private Map<String, Integer> lines = new LinkedHashMap<>();

    protected CartEntity() {
    }

    public CartEntity(String id, String storeKey, Instant now) {
        this.id = id;
        this.storeKey = storeKey;
        this.updatedAt = now;
    }

    /** Brings the row in line with what the cart should be now. */
    public void change(CartStatus status, Map<String, Integer> wanted, Instant now) {
        this.status = status;
        lines.keySet().retainAll(wanted.keySet());
        lines.putAll(wanted);
        this.updatedAt = now;
    }

    public void setLine(String sku, int quantity, Instant now) {
        lines.put(sku, quantity);
        this.updatedAt = now;
    }

    public String getId() {
        return id;
    }

    public String getStoreKey() {
        return storeKey;
    }

    public CartStatus getStatus() {
        return status;
    }

    public long getVersion() {
        return version;
    }

    public Map<String, Integer> getLines() {
        return lines;
    }
}
