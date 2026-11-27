package com.shopcentral.catalog.store.domain;

import java.util.List;
import java.util.Optional;

public interface StoreRepository {

    List<Store> findAll();

    Optional<Store> findByKey(String key);
}
