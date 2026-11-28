package com.shopcentral.pricing.price.infrastructure;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PriceJpaRepository extends JpaRepository<PriceEntity, Long> {

    Optional<PriceEntity> findBySkuAndCurrencyCode(String sku, String currencyCode);
}
