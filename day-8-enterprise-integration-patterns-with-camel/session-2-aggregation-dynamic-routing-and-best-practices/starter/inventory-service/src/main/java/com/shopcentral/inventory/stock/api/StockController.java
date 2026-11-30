package com.shopcentral.inventory.stock.api;

import com.shopcentral.inventory.stock.application.StockService;
import com.shopcentral.inventory.stock.domain.StockLevel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory/stock")
public class StockController {

    /** The stock of a SKU as the API shows it, with what is left to promise worked out. */
    public record StockResponse(String sku, int onHand, int reserved, int available) {
    }

    private final StockService stock;

    public StockController(StockService stock) {
        this.stock = stock;
    }

    @GetMapping("/{sku}")
    public StockResponse get(@PathVariable String sku) {
        StockLevel level = stock.get(sku);
        return new StockResponse(level.sku(), level.onHand(), level.reserved(), level.available());
    }
}
