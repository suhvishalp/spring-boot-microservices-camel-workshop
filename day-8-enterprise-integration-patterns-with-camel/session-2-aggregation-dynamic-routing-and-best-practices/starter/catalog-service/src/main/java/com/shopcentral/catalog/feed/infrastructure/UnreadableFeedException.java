package com.shopcentral.catalog.feed.infrastructure;

/**
 * A feed file the route cannot do anything with: a format without a data format, a feed without a supplier.
 * Trying again would not help; the route's {@code onException} puts the file aside at once.
 */
public class UnreadableFeedException extends RuntimeException {

    public UnreadableFeedException(String message) {
        super(message);
    }
}
