package com.shopcentral.shared.domain;

import org.springframework.http.HttpStatus;

/**
 * A service we depend on failed us. The HTTP layer answers 502 (it answered with an error), 503 (it could not be
 * reached) or 504 (it did not answer in time): our caller must be able to tell "you sent something wrong" from
 * "something behind me is broken".
 */
public class UpstreamException extends RuntimeException {

    private final String service;
    private final HttpStatus status;

    public UpstreamException(String service, HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.service = service;
        this.status = status;
    }

    /** The service answered, with a status that is its fault (5xx) or that we cannot interpret. */
    public static UpstreamException badAnswer(String service, int upstreamStatus) {
        return new UpstreamException(service, HttpStatus.BAD_GATEWAY,
                service + " answered with status " + upstreamStatus, null);
    }

    /** No answer within the read timeout. */
    public static UpstreamException timeout(String service, Throwable cause) {
        return new UpstreamException(service, HttpStatus.GATEWAY_TIMEOUT, service + " did not answer in time", cause);
    }

    /** No connection: the service is down, or not where we look for it. */
    public static UpstreamException unreachable(String service, Throwable cause) {
        return new UpstreamException(service, HttpStatus.SERVICE_UNAVAILABLE, service + " could not be reached",
                cause);
    }

    public String service() {
        return service;
    }

    public HttpStatus status() {
        return status;
    }
}
