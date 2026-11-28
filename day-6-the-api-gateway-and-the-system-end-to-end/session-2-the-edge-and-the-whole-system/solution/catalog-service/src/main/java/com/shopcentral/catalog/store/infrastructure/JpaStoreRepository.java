package com.shopcentral.catalog.store.infrastructure;

import java.util.List;
import java.util.Optional;

import com.shopcentral.catalog.store.domain.Store;
import com.shopcentral.catalog.store.domain.StoreRepository;
import org.springframework.stereotype.Repository;

@Repository
public class JpaStoreRepository implements StoreRepository {

    private final StoreJpaRepository jpa;

    public JpaStoreRepository(StoreJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public List<Store> findAll() {
        return jpa.findAllByOrderByIdAsc().stream().map(JpaStoreRepository::toDomain).toList();
    }

    @Override
    public Optional<Store> findByKey(String key) {
        return jpa.findByStoreKey(key).map(JpaStoreRepository::toDomain);
    }

    private static Store toDomain(StoreEntity entity) {
        return new Store(entity.getStoreKey(), entity.getName(), entity.getCountryCode(), entity.getCurrencyCode());
    }
}
