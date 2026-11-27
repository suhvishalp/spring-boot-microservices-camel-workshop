package com.shopcentral.order.cart.infrastructure;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.shopcentral.order.cart.domain.Cart;
import com.shopcentral.order.cart.domain.CartLine;
import com.shopcentral.order.cart.domain.CartRepository;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** The domain's {@link CartRepository}, kept by JPA in the {@code orders} database. */
@Repository
@Transactional
public class JpaCartRepository implements CartRepository {

    private final CartJpaRepository jpa;
    private final Clock clock;

    public JpaCartRepository(CartJpaRepository jpa, Clock clock) {
        this.jpa = jpa;
        this.clock = clock;
    }

    @Override
    public Cart create(String storeKey) {
        return toDomain(jpa.saveAndFlush(new CartEntity(UUID.randomUUID().toString(), storeKey, clock.instant())));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Cart> find(String id) {
        return jpa.findById(id).map(JpaCartRepository::toDomain);
    }

    /** Brings the row in line with the cart. {@code cart.version()} is the version the caller saw. */
    @Override
    public Cart save(Cart cart) {
        CartEntity entity = jpa.findById(cart.id()).orElseThrow();
        // TODO(lab-2.2) refuse the change when the row has moved on from the version the caller saw
        Map<String, Integer> lines = new LinkedHashMap<>();
        for (CartLine line : cart.lines()) {
            lines.put(line.sku(), line.quantity());
        }
        entity.change(cart.status(), lines, clock.instant());
        // Flush now: the update is sent, the version is counted up, and a conflict surfaces here and not at commit.
        return toDomain(jpa.saveAndFlush(entity));
    }

    private static Cart toDomain(CartEntity entity) {
        return new Cart(entity.getId(), entity.getStoreKey(), entity.getStatus(), entity.getVersion(),
                entity.getLines().entrySet().stream()
                        .map(line -> new CartLine(line.getKey(), line.getValue())).toList());
    }
}
