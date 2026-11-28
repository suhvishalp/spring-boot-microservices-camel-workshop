package com.shopcentral.pricing.price.domain;

import java.util.Optional;

public interface PriceRepository {

    Optional<Price> find(String sku, String currencyCode);
}
