package com.shopcentral.order.checkout.domain;

import java.util.List;

/**
 * The way to a preview of a checkout. Two flows stand behind it (D8-S2): one whose steps are fixed before it
 * starts, one that decides after every step where to go next.
 */
public interface CheckoutPreviewer {

    /** The steps are listed up front, per store, and all of them are visited. */
    CheckoutPreview preview(String storeKey, String email, List<CheckoutPreview.Item> items);

    /** The next step is chosen after each one; the flow ends as soon as the answer is known. */
    CheckoutPreview adaptivePreview(String storeKey, String email, List<CheckoutPreview.Item> items);
}
