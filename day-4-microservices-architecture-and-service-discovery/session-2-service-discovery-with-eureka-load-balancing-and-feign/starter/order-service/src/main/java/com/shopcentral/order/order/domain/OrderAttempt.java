package com.shopcentral.order.order.domain;

import java.time.Instant;

/** One line of the audit trail: somebody tried to place an order, and this is how it ended. */
public record OrderAttempt(String email, String outcome, String detail, Instant at) {
}
