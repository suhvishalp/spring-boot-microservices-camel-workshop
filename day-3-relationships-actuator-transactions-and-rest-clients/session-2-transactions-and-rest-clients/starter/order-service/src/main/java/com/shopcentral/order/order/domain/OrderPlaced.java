package com.shopcentral.order.order.domain;

import java.time.Instant;

import com.shopcentral.shared.domain.Money;

/** The fact other parts of ShopCentral want to hear about: an order was placed. */
public record OrderPlaced(String orderNumber, String storeKey, String email, Money total, Instant placedAt) {
}
