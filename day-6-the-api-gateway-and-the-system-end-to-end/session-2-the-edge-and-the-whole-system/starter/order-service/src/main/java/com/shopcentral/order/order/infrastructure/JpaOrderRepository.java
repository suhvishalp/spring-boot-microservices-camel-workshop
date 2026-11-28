package com.shopcentral.order.order.infrastructure;

import java.time.Instant;
import java.util.Optional;

import com.shopcentral.order.order.domain.Order;
import com.shopcentral.order.order.domain.OrderLine;
import com.shopcentral.order.order.domain.OrderRepository;
import com.shopcentral.shared.domain.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The domain's {@link OrderRepository}, kept by JPA in the {@code orders} database. */
@Repository
@Transactional
public class JpaOrderRepository implements OrderRepository {

    private final OrderJpaRepository jpa;
    private final JdbcTemplate jdbc;

    public JpaOrderRepository(OrderJpaRepository jpa, JdbcTemplate jdbc) {
        this.jpa = jpa;
        this.jdbc = jdbc;
    }

    /**
     * MANDATORY: there must be a transaction already, and this method joins it; without one it throws. Two
     * reasons. The two statements have to run on the same connection ({@code LAST_INSERT_ID()} is per
     * connection), and a transaction is what pins one. And the number must go back if the order is not stored:
     * it does, because the update is rolled back with everything else.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public String nextOrderNumber() {
        jdbc.update("UPDATE order_numbers SET last_number = LAST_INSERT_ID(last_number + 1) WHERE id = 1");
        return "SC-" + jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    @Override
    public void save(Order order) {
        OrderEntity entity = new OrderEntity(order.orderNumber(), order.storeKey(), order.email(),
                order.total().currencyCode(), order.subtotal().centAmount(), order.discountTotal().centAmount(),
                order.total().centAmount(), order.status(), order.placedAt(), order.reservationId());
        for (OrderLine line : order.lines()) {
            entity.addLine(line.sku(), line.name(), line.quantity(), line.unitPrice().centAmount(),
                    line.lineTotal().centAmount());
        }
        jpa.saveAndFlush(entity);       // one insert for the order, one per line, now
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Order> findByNumber(String orderNumber) {
        return jpa.findByOrderNumber(orderNumber).map(JpaOrderRepository::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public long countByEmailSince(String email, Instant since) {
        return jpa.countByEmailAndPlacedAtAfter(email, since);
    }

    private static Order toDomain(OrderEntity entity) {
        String currency = entity.getCurrencyCode();
        return new Order(entity.getOrderNumber(), entity.getStoreKey(), entity.getEmail(),
                entity.getLines().stream().map(line -> new OrderLine(line.getSku(), line.getName(),
                        line.getQuantity(), Money.of(currency, line.getUnitPrice()),
                        Money.of(currency, line.getLineTotal()))).toList(),
                Money.of(currency, entity.getSubtotal()), Money.of(currency, entity.getDiscountTotal()),
                Money.of(currency, entity.getTotal()), entity.getStatus(), entity.getPlacedAt(),
                entity.getReservationId());
    }
}
