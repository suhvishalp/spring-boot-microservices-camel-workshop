package com.shopcentral.pricing.price.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A row of {@code pricing.prices}: what one unit of a SKU costs in one currency, in minor units. */
@Entity
@Table(name = "prices")
public class PriceEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false, length = 64)
    private String sku;

    @Column(name = "currency_code", nullable = false, updatable = false, length = 3)
    private String currencyCode;

    @Column(name = "cent_amount", nullable = false)
    private long centAmount;

    protected PriceEntity() {
    }

    public String getSku() {
        return sku;
    }

    public String getCurrencyCode() {
        return currencyCode;
    }

    public long getCentAmount() {
        return centAmount;
    }
}
