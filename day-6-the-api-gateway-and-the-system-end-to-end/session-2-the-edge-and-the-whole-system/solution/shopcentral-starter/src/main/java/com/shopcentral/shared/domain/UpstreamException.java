package com.shopcentral.shared.domain;

import java.time.Duration;

import org.springframework.http.HttpStatus;

/**
 * A service we depend on failed us. The HTTP layer answers 502 (it answered with an error), 503 (it could not be
 * reached, or we have stopped asking it for now) or 504 (it did not answer in time): our caller must be able to
 * tell "you sent something wrong" from "something behind me is broken".
 */
public class UpstreamException extends RuntimeException {

    private final String service;
    private final HttpStatus status;
    private final boolean worthRetrying;
    private final Duration retryAfter;

    public UpstreamException(String service, HttpStatus status, String message, Throwable cause) {
        this(service, status, message, cause, false, null);
    }

    private UpstreamException(String service, HttpStatus status, String message, Throwable cause,
                              boolean worthRetrying, Duration retryAfter) {
        super(message, cause);
        this.service = service;
        this.status = status;
        this.worthRetrying = worthRetrying;
        this.retryAfter = retryAfter;
    }

    /**
     * The service answered, with a status that is its fault (5xx) or that we cannot interpret. A 5xx may be
     * gone the next time; a 4xx means we sent something wrong, and sending it again changes nothing.
     */
    public static UpstreamException badAnswer(String service, int upstreamStatus) {
        return new UpstreamException(service, HttpStatus.BAD_GATEWAY,
                service + " answered with status " + upstreamStatus, null, upstreamStatus >= 500, null);
    }

    /** No answer within the read timeout. */
    public static UpstreamException timeout(String service, Throwable cause) {
        return new UpstreamException(service, HttpStatus.GATEWAY_TIMEOUT, service + " did not answer in time", cause,
                true, null);
    }

    /** No connection: the service is down, or not where we look for it. */
    public static UpstreamException unreachable(String service, Throwable cause) {
        return new UpstreamException(service, HttpStatus.SERVICE_UNAVAILABLE, service + " could not be reached",
                cause, true, null);
    }

    /**
     * We did not even ask: the service failed so often lately that asking is pointless for a while (an open
     * circuit breaker). The caller is told when trying again makes sense.
     *
     * <p>No cause, on purpose. Spring MVC looks for an {@code @ExceptionHandler} for an exception <em>and for
     * its causes</em>; with the circuit breaker's own exception as the cause, a handler for that type would be
     * found in the place of the one for this.
     */
    public static UpstreamException notAsked(String service, Duration retryAfter) {
        return new UpstreamException(service, HttpStatus.SERVICE_UNAVAILABLE,
                service + " is not available at the moment", null, false, retryAfter);
    }

    /** We did not ask because too many of our own requests are already waiting for that service (a full bulkhead). */
    public static UpstreamException tooBusy(String service, Duration retryAfter) {
        return new UpstreamException(service, HttpStatus.SERVICE_UNAVAILABLE,
                "Too many requests are waiting for " + service, null, false, retryAfter);
    }

    public String service() {
        return service;
    }

    public HttpStatus status() {
        return status;
    }

    /** Whether the same request might succeed if it were simply sent again. */
    public boolean worthRetrying() {
        return worthRetrying;
    }

    /** How long the caller should wait before trying again, or {@code null} when we cannot say. */
    public Duration retryAfter() {
        return retryAfter;
    }

    /**
     * Whether we cannot know what the other service did: the request was sent and no answer came in time. It may
     * have done what was asked. (A refused connection never delivered the request; an error status is an
     * answer.)
     */
    public boolean outcomeUnknown() {
        return status == HttpStatus.GATEWAY_TIMEOUT;
    }
}
