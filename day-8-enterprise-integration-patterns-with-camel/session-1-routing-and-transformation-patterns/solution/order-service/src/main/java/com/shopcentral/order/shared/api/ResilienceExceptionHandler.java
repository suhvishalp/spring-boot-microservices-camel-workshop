package com.shopcentral.order.shared.api;

import com.shopcentral.order.shared.infrastructure.ResilienceErrors;
import com.shopcentral.shared.api.ApiExceptionHandler;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

/**
 * The safety net under {@link ResilienceErrors}: a Resilience4j exception that reaches Spring MVC untranslated
 * (thrown by an annotation's aspect, or by a call nobody wrapped) still leaves as a problem document with the
 * right status, never as a 500.
 *
 * <p>It only translates and then hands over to the one error contract of {@code shopcentral-starter}.
 * {@code @Order}: asked before that handler, whose catch-all for {@code Exception} would otherwise win.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ResilienceExceptionHandler {

    private final ApiExceptionHandler contract;
    private final ResilienceErrors errors;

    public ResilienceExceptionHandler(ApiExceptionHandler contract, ResilienceErrors errors) {
        this.contract = contract;
        this.errors = errors;
    }

    @ExceptionHandler(CallNotPermittedException.class)
    ResponseEntity<Object> breakerOpen(CallNotPermittedException open, WebRequest request) {
        return contract.upstream(errors.notAsked(open.getCausingCircuitBreakerName(), open), request);
    }

    @ExceptionHandler(BulkheadFullException.class)
    ResponseEntity<Object> bulkheadFull(BulkheadFullException full, WebRequest request) {
        return contract.upstream(errors.tooBusy("another service", full), request);
    }

    /** The rate limiter in front of the checkout routes ({@code @RateLimiter(name = "checkout")}). */
    @ExceptionHandler(RequestNotPermitted.class)
    ResponseEntity<Object> rateLimited(RequestNotPermitted refused, WebRequest request) {
        return contract.tooManyRequests(errors.tooManyRequests(refused, "checkout"), request);
    }
}
