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

    /**
     * Two checks, for two different races.
     *
     * <p>The first is ours: the version the caller saw, which went to a browser and came back, against the row as
     * it is now. That catches the second tab, minutes later.
     *
     * <p>The second is Hibernate's, in the {@code update ... where version = ?} that the flush sends. That catches
     * two requests in the same millisecond, which both passed the first check.
     */
    @Override
    public Cart save(Cart cart) {
        CartEntity entity = jpa.findById(cart.id()).orElseThrow();
        if (entity.getVersion() != cart.version()) {
            throw new ObjectOptimisticLockingFailureException(CartEntity.class, cart.id());
        }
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
