package com.shopcentral.inventory.stock.domain;

import java.util.Optional;

public interface StockRepository {

    Optional<StockLevel> find(String sku);

    /**
     * Holds {@code quantity} more units of the SKU ({@code quantity} below zero gives them back).
     *
     * @throws org.springframework.dao.OptimisticLockingFailureException when somebody else changed the same
     *         stock at the same moment
     */
    void reserve(String sku, int quantity);
}
