package com.shopcentral.catalog.store.application;

import java.util.List;

import com.shopcentral.catalog.store.domain.Store;
import com.shopcentral.catalog.store.domain.StoreRepository;
import com.shopcentral.shared.domain.NotFoundException;
import org.springframework.stereotype.Service;

@Service
public final class StoreService {

    private final StoreRepository stores;

    public StoreService(StoreRepository stores) {
        this.stores = stores;
    }

    public List<Store> list() {
        return stores.findAll();
    }

    public Store get(String key) {
        return stores.findByKey(key).orElseThrow(() -> new NotFoundException("Store", key));
    }
}
