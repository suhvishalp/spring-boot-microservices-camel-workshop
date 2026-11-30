package com.shopcentral.order.shared.infrastructure;

import java.time.Duration;

import com.shopcentral.shared.domain.TooManyRequestsException;
import com.shopcentral.shared.domain.UpstreamException;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import org.springframework.stereotype.Component;

/**
 * Resilience4j says "no" with exceptions of its own. Like an HTTP client's exceptions (see
 * {@link UpstreamErrors}) they must not travel up into the use cases, where they would end as a 500. Here they
 * become what the error contract knows:
 *
 * <pre>
 * CallNotPermittedException  the circuit breaker is open: not asked  UpstreamException 503, Retry-After: the
 *                                                                    time the breaker stays open
 * BulkheadFullException      too many of our calls already wait      UpstreamException 503, Retry-After: 1
 * RequestNotPermitted        our own rate limit is used up           TooManyRequestsException 429, Retry-After:
 *                                                                    the limiter's refresh period
 * </pre>
 *
 * The Resilience4j types stay in this service; {@code shopcentral-starter} does not know them.
 */
@Component
public class ResilienceErrors {

    private final CircuitBreakerRegistry breakers;
    private final RateLimiterRegistry limiters;

    public ResilienceErrors(CircuitBreakerRegistry breakers, RateLimiterRegistry limiters) {
        this.breakers = breakers;
        this.limiters = limiters;
    }

    /** The open breaker, as a 503 that says how long the breaker stays open. */
    public UpstreamException notAsked(String service, CallNotPermittedException open) {
        long millis = breakers.circuitBreaker(open.getCausingCircuitBreakerName()).getCircuitBreakerConfig()
                .getWaitIntervalFunctionInOpenState().apply(1);
        return UpstreamException.notAsked(service, Duration.ofMillis(millis));
    }

    public UpstreamException tooBusy(String service, BulkheadFullException full) {
        return UpstreamException.tooBusy(service, Duration.ofSeconds(1));
    }

    public TooManyRequestsException tooManyRequests(RequestNotPermitted refused, String limiter) {
        Duration period = limiters.rateLimiter(limiter).getRateLimiterConfig().getLimitRefreshPeriod();
        return new TooManyRequestsException("Too many requests; try again shortly", period);
    }
}
