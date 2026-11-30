package com.shopcentral.order.order.application;

import java.util.List;

import com.shopcentral.order.order.domain.OrderLine;
import com.shopcentral.shared.domain.Money;

/** An order that is checked and priced but not stored: everything the other services had to say about it. */
public record OrderDraft(String storeKey, String email, List<OrderLine> lines, Money subtotal, Money discountTotal,
                         Money total, String reservationId) {
}
