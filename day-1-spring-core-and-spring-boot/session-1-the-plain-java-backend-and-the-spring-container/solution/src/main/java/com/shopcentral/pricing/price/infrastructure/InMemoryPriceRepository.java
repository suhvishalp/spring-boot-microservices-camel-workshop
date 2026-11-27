package com.shopcentral.pricing.price.infrastructure;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import com.shopcentral.pricing.price.domain.Price;
import com.shopcentral.pricing.price.domain.PriceRepository;
import com.shopcentral.shared.domain.Money;
import com.shopcentral.shared.infrastructure.SeedFile;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.stereotype.Repository;

@Repository
public final class InMemoryPriceRepository implements PriceRepository {

    /** One row of {@code seed/prices.json}. */
    record PriceRow(String sku, String currencyCode, long centAmount) {
    }

    private final Map<String, Price> prices = new HashMap<>();

    public InMemoryPriceRepository(JsonMapper json) {
        for (PriceRow row : SeedFile.read(json, "prices.json", PriceRow.class)) {
            prices.put(row.sku() + "/" + row.currencyCode(),
                    new Price(row.sku(), Money.of(row.currencyCode(), row.centAmount())));
        }
    }

    @Override
    public Optional<Price> find(String sku, String currencyCode) {
        return Optional.ofNullable(prices.get(sku + "/" + currencyCode));
    }
}
