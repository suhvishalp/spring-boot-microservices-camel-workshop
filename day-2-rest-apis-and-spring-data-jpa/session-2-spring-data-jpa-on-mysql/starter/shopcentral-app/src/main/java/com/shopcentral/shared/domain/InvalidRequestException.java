package com.shopcentral.shared.domain;

/** The caller sent something that cannot be accepted. The HTTP layer answers 400. */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }
}
