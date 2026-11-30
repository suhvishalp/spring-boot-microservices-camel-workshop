package com.shopcentral.inventory.stock.application;

import com.shopcentral.inventory.stock.domain.StockLevel;
import com.shopcentral.inventory.stock.domain.StockRepository;
import com.shopcentral.shared.domain.NotFoundException;
import org.springframework.stereotype.Service;

@Service
public class StockService {

    private final StockRepository stock;

    public StockService(StockRepository stock) {
        this.stock = stock;
    }

    public StockLevel get(String sku) {
        return stock.find(sku).orElseThrow(() -> new NotFoundException("Stock for SKU", sku));
    }
}
