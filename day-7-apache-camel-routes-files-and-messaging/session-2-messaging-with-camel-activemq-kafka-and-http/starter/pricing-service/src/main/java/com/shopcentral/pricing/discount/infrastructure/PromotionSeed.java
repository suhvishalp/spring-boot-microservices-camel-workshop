package com.shopcentral.pricing.discount.infrastructure;

import java.util.List;

import com.shopcentral.pricing.discount.domain.Promotion;
import com.shopcentral.pricing.shared.infrastructure.SeedFile;
import tools.jackson.databind.json.JsonMapper;

/** The promotions of {@code seed/promotions.json}. */
public final class PromotionSeed {

    private PromotionSeed() {
    }

    public static List<Promotion> load(JsonMapper json) {
        return SeedFile.read(json, "promotions.json", Promotion.class);
    }
}
