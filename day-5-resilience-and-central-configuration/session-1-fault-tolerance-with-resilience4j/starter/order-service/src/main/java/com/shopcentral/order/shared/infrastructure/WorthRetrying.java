package com.shopcentral.order.shared.infrastructure;

import java.util.function.Predicate;

import com.shopcentral.shared.domain.UpstreamException;

/**
 * Which failures a retry may answer with "again". Named in {@code application.yml} as the
 * {@code retry-exception-predicate} of every retry.
 *
 * <pre>
 * no connection, no answer in time, a 5xx   yes: the next attempt may reach a healthy instance
 * a 404, a 409, a 400                       no:  the same question gets the same answer
 * the breaker is open, the bulkhead is full no:  we were told to stop asking
 * </pre>
 */
public class WorthRetrying implements Predicate<Throwable> {

    @Override
    public boolean test(Throwable failure) {
        // TODO(lab-3.1) only a failure of another service that may be gone the next time
        return false;
    }
}
