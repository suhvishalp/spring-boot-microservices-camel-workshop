package com.shopcentral.shared.domain;

/** The request is fine, but it does not fit the current state: the key is already taken. HTTP answers 409. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
