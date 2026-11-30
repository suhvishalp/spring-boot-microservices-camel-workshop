package com.shopcentral.inventory.stock.infrastructure;

import java.util.Optional;

import com.shopcentral.inventory.stock.domain.StockLevel;
import com.shopcentral.inventory.stock.domain.StockRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class JpaStockRepository implements StockRepository {

    private final StockJpaRepository jpa;

    public JpaStockRepository(StockJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StockLevel> find(String sku) {
        return jpa.findById(sku).map(row -> new StockLevel(row.getSku(), row.getOnHand(), row.getReserved()));
    }

    @Override
    public void reserve(String sku, int quantity) {
        StockEntity row = jpa.findById(sku).orElseThrow();
        row.reserve(quantity);
        jpa.saveAndFlush(row);
    }
}
