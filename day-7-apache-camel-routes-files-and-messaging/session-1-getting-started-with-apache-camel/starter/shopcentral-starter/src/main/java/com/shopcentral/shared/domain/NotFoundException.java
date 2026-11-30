package com.shopcentral.shared.domain;

/** Something asked for by its key does not exist. The HTTP layer answers 404. */
public class NotFoundException extends RuntimeException {

    /** With the words of somebody else: the detail of another service's 404. */
    public NotFoundException(String message) {
        super(message);
    }

    public NotFoundException(String what, String key) {
        super(what + " '" + key + "' was not found");
    }
}
