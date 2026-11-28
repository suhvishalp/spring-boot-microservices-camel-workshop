package com.shopcentral.catalog.store.infrastructure;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface StoreJpaRepository extends JpaRepository<StoreEntity, Long> {

    List<StoreEntity> findAllByOrderByIdAsc();

    Optional<StoreEntity> findByStoreKey(String storeKey);
}
