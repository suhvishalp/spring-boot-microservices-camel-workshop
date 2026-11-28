package com.shopcentral.catalog.store.api;

import java.util.List;

import com.shopcentral.catalog.store.application.StoreService;
import com.shopcentral.catalog.store.domain.Store;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/stores")
public class StoreController {

    private final StoreService stores;

    public StoreController(StoreService stores) {
        this.stores = stores;
    }

    @GetMapping
    public List<Store> list() {
        return stores.list();
    }

    @GetMapping("/{key}")
    public Store get(@PathVariable String key) {
        return stores.get(key);
    }
}
