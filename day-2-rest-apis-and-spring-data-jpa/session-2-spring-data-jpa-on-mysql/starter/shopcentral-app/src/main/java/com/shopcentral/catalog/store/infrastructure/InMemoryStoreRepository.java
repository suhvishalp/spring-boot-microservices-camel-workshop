package com.shopcentral.catalog.store.infrastructure;

import java.util.List;
import java.util.Optional;

import com.shopcentral.catalog.store.domain.Store;
import com.shopcentral.catalog.store.domain.StoreRepository;
import com.shopcentral.shared.infrastructure.SeedFile;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.stereotype.Repository;

/**
 * TODO(lab-4.1): delete this class. A copy for the tests that need no database is in
 * {@code src/test/java/com/shopcentral/testing/fake}.
 */
@Repository
public class InMemoryStoreRepository implements StoreRepository {

    private final List<Store> stores;

    public InMemoryStoreRepository(JsonMapper json) {
        this.stores = SeedFile.read(json, "stores.json", Store.class);
    }

    @Override
    public List<Store> findAll() {
        return stores;
    }

    @Override
    public Optional<Store> findByKey(String key) {
        return stores.stream().filter(store -> store.key().equals(key)).findFirst();
    }
}
