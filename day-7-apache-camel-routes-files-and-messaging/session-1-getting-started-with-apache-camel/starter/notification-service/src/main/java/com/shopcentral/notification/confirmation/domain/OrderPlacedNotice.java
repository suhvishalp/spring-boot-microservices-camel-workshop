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
 * Whatever carries the message (HTTP today, a queue on Day 7), this is its content.
 */
public record OrderPlacedNotice(String orderNumber, String storeKey, String email, Money total, Instant placedAt) {
}
