package com.shopcentral.notification.confirmation.domain;

import java.time.Instant;

import com.shopcentral.shared.domain.Money;

/**
 * A confirmation that was sent for an order.
 *
 * @param requestId the request id under which the notice arrived: the same id the shopper's request had at
 *                  the gateway, so this row can be found from a line in any service's log
 * @param storeName the store's name, when the notice brought it (D7-S2 Lab 5); {@code null} otherwise
 */
public record OrderConfirmation(String orderNumber, String storeKey, String email, Money total, Instant placedAt,
                                Instant sentAt, String requestId, String storeName) {
}
