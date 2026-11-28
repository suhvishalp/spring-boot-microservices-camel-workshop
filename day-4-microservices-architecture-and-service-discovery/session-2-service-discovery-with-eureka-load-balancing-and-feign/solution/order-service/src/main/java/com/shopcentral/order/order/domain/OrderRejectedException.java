package com.shopcentral.order.order.domain;

/**
 * A business rule refuses the order. A <strong>checked</strong> exception, on purpose: Spring rolls a transaction
 * back for a {@code RuntimeException} or an {@code Error}, and <em>commits</em> it when a checked exception
 * leaves the method, unless {@code rollbackFor} says otherwise. See {@code OrderRecorder.record}.
 */
public class OrderRejectedException extends Exception {

    public OrderRejectedException(String message) {
        super(message);
    }
}
