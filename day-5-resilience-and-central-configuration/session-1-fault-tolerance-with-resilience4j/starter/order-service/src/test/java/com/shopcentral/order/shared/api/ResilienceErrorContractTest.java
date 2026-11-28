package com.shopcentral.order.shared.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.shopcentral.order.testing.OrderServiceTest;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

/**
 * D5-S1 Labs 4 and 5 · the safety net. A Resilience4j exception that reaches Spring MVC untranslated is still a
 * problem document with a status that tells the caller what to do: 503 or 429 with {@code Retry-After}, never
 * a 500.
 */
@Disabled("enable in Lab 4")
@OrderServiceTest
class ResilienceErrorContractTest {

    @Autowired
    ResilienceExceptionHandler handler;
    @Autowired
    CircuitBreakerRegistry breakers;
    @Autowired
    BulkheadRegistry bulkheads;
    @Autowired
    RateLimiterRegistry limiters;

    ServletWebRequest request = new ServletWebRequest(new MockHttpServletRequest("POST", "/api/orders"));

    @Test
    void anOpenCircuitBreakerIsA503ThatSaysHowLongItStaysOpen() {
        ResponseEntity<Object> response = handler.breakerOpen(
                CallNotPermittedException.createCallNotPermittedException(breakers.circuitBreaker("inventory")),
                request);

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        // One second in tests; ten in application.yml.
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("1");
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getType().toString()).endsWith("/problems/upstream-failure");
        assertThat(problem.getInstance().toString()).isEqualTo("/api/orders");
    }

    @Test
    void aFullBulkheadIsA503ToTryAgainInASecond() {
        ResponseEntity<Object> response = handler.bulkheadFull(
                BulkheadFullException.createBulkheadFullException(bulkheads.bulkhead("inventory")), request);

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("1");
    }

    @Test
    void aUsedUpRateLimitIsA429ThatSaysWhenThePeriodIsOver() {
        ResponseEntity<Object> response = handler.rateLimited(
                RequestNotPermitted.createRequestNotPermitted(limiters.rateLimiter("checkout")), request);

        assertThat(response.getStatusCode().value()).isEqualTo(429);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("1");
        assertThat(((ProblemDetail) response.getBody()).getType().toString()).endsWith("/problems/too-many-requests");
    }
}
