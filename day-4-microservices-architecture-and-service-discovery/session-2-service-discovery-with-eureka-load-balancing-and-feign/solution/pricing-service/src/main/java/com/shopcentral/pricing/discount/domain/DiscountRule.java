package com.shopcentral.pricing.discount.domain;

import java.util.List;

/** One link of the discount chain. A rule that does not apply answers with an empty list. */
public interface DiscountRule {

    /** A stable name, shown on the quote: {@code bulk-quantity}. */
    String key();

    String description();

    List<Discount> apply(Basket basket);
}
