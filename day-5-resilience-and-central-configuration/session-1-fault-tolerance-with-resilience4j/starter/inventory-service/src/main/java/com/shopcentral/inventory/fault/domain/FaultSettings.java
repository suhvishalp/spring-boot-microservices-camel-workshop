package com.shopcentral.inventory.fault.domain;

/**
 * What is done to the requests of {@code /api/inventory/**} on purpose. A teaching aid: it makes this service
 * slow or failing without touching its code, so that its callers can be watched coping with it.
 *
 * @param delayMs     milliseconds every request is held back; 0 for none
 * @param delayAt     {@code before} the work (the request waits, then is done) or {@code after} it (the work is
 *                    done and committed, the answer is late: the caller gives up on something that happened)
 * @param failureRate how many requests in a hundred are answered with a 500 without doing anything; 100 for all
 * @param requests    how many more requests are affected before the switch turns itself off; {@code null} for
 *                    "until somebody switches it off"
 */
public record FaultSettings(int delayMs, String delayAt, int failureRate, Integer requests) {

    public static final String BEFORE = "before";
    public static final String AFTER = "after";

    public FaultSettings {
        if (delayMs < 0 || delayMs > 60_000) {
            throw new IllegalArgumentException("delayMs must be between 0 and 60000");
        }
        if (failureRate < 0 || failureRate > 100) {
            throw new IllegalArgumentException("failureRate must be between 0 and 100");
        }
        if (!BEFORE.equals(delayAt) && !AFTER.equals(delayAt)) {
            throw new IllegalArgumentException("delayAt must be 'before' or 'after'");
        }
        if (requests != null && requests < 1) {
            throw new IllegalArgumentException("requests must be at least 1");
        }
    }

    /** Nothing is injected: the state the service starts in. */
    public static FaultSettings off() {
        return new FaultSettings(0, BEFORE, 0, null);
    }

    public boolean active() {
        return delayMs > 0 || failureRate > 0;
    }

    public boolean delaysAfterTheWork() {
        return delayMs > 0 && AFTER.equals(delayAt);
    }

    public boolean delaysBeforeTheWork() {
        return delayMs > 0 && BEFORE.equals(delayAt);
    }
}
