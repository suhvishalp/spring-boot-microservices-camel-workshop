package com.shopcentral.order.order.domain;

import java.time.Instant;

/**
 * One line of the audit trail: somebody tried to place an order, and this is how it ended.
 *
 * @param requestId the id of the request that wrote the entry ({@code X-Request-Id}); {@code null} for entries
 *                  from before D6-S2
 */
public record OrderAttempt(String email, String outcome, String detail, Instant at, String requestId) {
}
