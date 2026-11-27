package com.shopcentral.order.cart.application;

import com.shopcentral.order.cart.domain.Cart;
import com.shopcentral.order.cart.domain.CartRepository;
import com.shopcentral.shared.domain.ConflictException;
import com.shopcentral.shared.domain.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The cart's use cases. {@code @Transactional} on the class: every public method runs in a transaction that
 * begins when the method is entered <em>through the Spring proxy</em> and commits when it returns; a
 * {@code RuntimeException} rolls it back.
 */
@Service
@Transactional
public class CartService {

    private final CartRepository carts;

    public CartService(CartRepository carts) {
        this.carts = carts;
    }

    public Cart create(String storeKey) {
        return carts.create(storeKey);
    }

    /** {@code readOnly}: a hint to Hibernate (no dirty checking, no flush) and to the driver. */
    @Transactional(readOnly = true)
    public Cart get(String id) {
        return carts.find(id).orElseThrow(() -> new NotFoundException("Cart", id));
    }

    /**
     * Sets the quantity of one SKU. Read, change, write, in one transaction, and the write only succeeds if the
     * cart is still at the version the caller saw.
     *
     * @param seenVersion the version of the cart the caller based the change on
     */
    public Cart setLine(String id, String sku, int quantity, long seenVersion) {
        Cart cart = get(id);
        if (!cart.stillOpen()) {
            throw new ConflictException("Cart '" + id + "' is checked out and cannot be changed");
        }
        return carts.save(cart.asSeenAt(seenVersion).withLine(sku, quantity));
    }
}
