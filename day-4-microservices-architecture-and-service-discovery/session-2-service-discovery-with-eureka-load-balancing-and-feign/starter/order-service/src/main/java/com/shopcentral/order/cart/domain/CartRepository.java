package com.shopcentral.order.cart.domain;

import java.util.Optional;

public interface CartRepository {

    /** A new, empty, open cart at version 0. */
    Cart create(String storeKey);

    Optional<Cart> find(String id);

    /**
     * Stores the cart if nobody changed it since {@link Cart#version()}, and answers it with its new version.
     *
     * @throws org.springframework.dao.OptimisticLockingFailureException when somebody did
     */
    Cart save(Cart cart);
}
