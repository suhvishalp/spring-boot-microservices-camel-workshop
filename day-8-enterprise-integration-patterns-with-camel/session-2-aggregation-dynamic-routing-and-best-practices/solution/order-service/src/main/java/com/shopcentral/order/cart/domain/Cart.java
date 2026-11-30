package com.shopcentral.order.cart.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * A shopper's cart. Immutable: a change makes a new cart.
 *
 * @param version how often the stored cart was changed. Whoever changes a cart says which version they saw;
 *                if the stored cart has moved on, the change is refused instead of silently overwriting it
 */
public record Cart(String id, String storeKey, CartStatus status, long version, List<CartLine> lines) {

    public Cart {
        lines = List.copyOf(lines);
    }

    public boolean stillOpen() {
        return status == CartStatus.OPEN;
    }

    /** This cart with {@code quantity} of the SKU; 0 takes the line out. */
    public Cart withLine(String sku, int quantity) {
        List<CartLine> changed = new ArrayList<>(lines);
        changed.removeIf(line -> line.sku().equals(sku));
        if (quantity > 0) {
            changed.add(new CartLine(sku, quantity));
        }
        return new Cart(id, storeKey, status, version, changed);
    }

    /** The same cart as somebody saw it at {@code seenVersion}. */
    public Cart asSeenAt(long seenVersion) {
        return new Cart(id, storeKey, status, seenVersion, lines);
    }

    public Cart checkedOut() {
        return new Cart(id, storeKey, CartStatus.CHECKED_OUT, version, lines);
    }
}
