package com.shopcentral.notification.confirmation.domain;

import java.time.Instant;

import com.shopcentral.shared.domain.Money;

/**
 * What this service is told when an order was placed: its own view of order-service's {@code OrderPlaced}
 * event. The two are not one shared class; they agree on the JSON:
 *
 * <pre>
 * {"orderNumber": "SC-1001", "storeKey": "in", "email": "asha@example.com",
 *  "total": {"currencyCode": "INR", "centAmount": 789412}, "placedAt": "2026-12-08T09:30:00Z"}
 * </pre>
 *
 * Whatever carries the message (HTTP until D6-S2, a queue or a topic from D7-S2), this is its content.
 *
 * @param storeName the store's name, when whoever brings the notice knows it; not part of the message. The
 *                  receiving route asks the catalogue for it (D7-S2 Lab 5); {@code null} otherwise
 */
public record OrderPlacedNotice(String orderNumber, String storeKey, String email, Money total, Instant placedAt,
                                String storeName) {

    /** The notice as it arrives: the five fields of the message. */
    public OrderPlacedNotice(String orderNumber, String storeKey, String email, Money total, Instant placedAt) {
        this(orderNumber, storeKey, email, total, placedAt, null);
    }

    public OrderPlacedNotice withEmail(String email) {
        return new OrderPlacedNotice(orderNumber, storeKey, email, total, placedAt, storeName);
    }

    public OrderPlacedNotice withStoreName(String storeName) {
        return new OrderPlacedNotice(orderNumber, storeKey, email, total, placedAt, storeName);
    }
}
