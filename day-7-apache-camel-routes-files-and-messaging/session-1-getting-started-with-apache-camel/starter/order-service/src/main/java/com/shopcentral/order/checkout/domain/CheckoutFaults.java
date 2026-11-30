package com.shopcentral.order.checkout.domain;

/** A place in the checkout where a failure can be asked for, to see what the checkout does about it. */
public interface CheckoutFaults {

    /**
     * Does nothing, unless a failure at this step was asked for.
     *
     * @param step 1 to 4
     * @param name what the step talks to: catalog, inventory, pricing, order
     */
    void at(int step, String name);
}
