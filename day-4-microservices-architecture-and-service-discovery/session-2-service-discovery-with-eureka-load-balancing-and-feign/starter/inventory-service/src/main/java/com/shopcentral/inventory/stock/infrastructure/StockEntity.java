package com.shopcentral.inventory.stock.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** A row of {@code inventory.stock}. */
@Entity
@Table(name = "stock")
public class StockEntity {

    /** The SKU is the key. It is the same text as in the catalogue, and nothing in a database ties the two. */
    @Id
    @Column(length = 64, updatable = false)
    private String sku;

    @Column(name = "on_hand", nullable = false)
    private int onHand;

    @Column(nullable = false)
    private int reserved;

    /** Two checkouts that reserve the last unit at the same moment: one of the two updates finds no row. */
    @Version
    private long version;

    protected StockEntity() {
    }

    public void reserve(int quantity) {
        this.reserved += quantity;
    }

    public String getSku() {
        return sku;
    }

    public int getOnHand() {
        return onHand;
    }

    public int getReserved() {
        return reserved;
    }
}
