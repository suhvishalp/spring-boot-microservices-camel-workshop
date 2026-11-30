package com.shopcentral.order.checkout.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code shopcentral.checkout.*}. A class with setters, not a record: these are settings somebody may want to
 * change while the service runs, and a bean with setters can be bound again.
 */
@ConfigurationProperties("shopcentral.checkout")
public class CheckoutProperties {

    /** What the checkout does when inventory-service cannot be asked for a reservation. */
    public enum WhenInventoryIsUnavailable {
        /**
         * Take the order without a reservation, with the status AWAITING_STOCK. The shopper is not turned away
         * because of a service they cannot see; the price is that an order may turn out to have no stock.
         */
        ACCEPT,
        /** Refuse the checkout with a 503 and a {@code Retry-After}. Nothing is sold that may not be there. */
        REFUSE
    }

    private boolean faultInjection;
    private WhenInventoryIsUnavailable whenInventoryIsUnavailable = WhenInventoryIsUnavailable.ACCEPT;

    public boolean isFaultInjection() {
        return faultInjection;
    }

    public void setFaultInjection(boolean faultInjection) {
        this.faultInjection = faultInjection;
    }

    public WhenInventoryIsUnavailable getWhenInventoryIsUnavailable() {
        return whenInventoryIsUnavailable;
    }

    public void setWhenInventoryIsUnavailable(WhenInventoryIsUnavailable whenInventoryIsUnavailable) {
        this.whenInventoryIsUnavailable = whenInventoryIsUnavailable;
    }
}
