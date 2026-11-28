package com.shopcentral.pricing.price.infrastructure;

import java.util.Optional;

import com.shopcentral.pricing.price.domain.Price;
import com.shopcentral.pricing.price.domain.PriceRepository;
import com.shopcentral.shared.domain.Money;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** The domain's {@link PriceRepository}, kept by JPA in the {@code pricing} database. */
@Repository
public class JpaPriceRepository implements PriceRepository {

    private final PriceJpaRepository jpa;

    public JpaPriceRepository(PriceJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Price> find(String sku, String currencyCode) {
        return jpa.findBySkuAndCurrencyCode(sku, currencyCode)
                .map(row -> new Price(row.getSku(), Money.of(row.getCurrencyCode(), row.getCentAmount())));
    }
}
