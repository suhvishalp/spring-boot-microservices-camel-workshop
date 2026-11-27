package com.shopcentral.order.transactions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import com.shopcentral.order.order.domain.OrderRepository;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * D3-S2 Lab 1 · carts and orders: {@code @Transactional}, rollback rules, propagation. Every test looks at the
 * rows that are in MySQL afterwards: what a transaction did is what it left behind.
 */
@Disabled("enable in Lab 1")
@OrderServiceTest
class TransactionsTest {

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    OrderRepository orders;
    Http http;
    String email;

    @BeforeEach
    void client() {
        http = new Http(port);
        email = "tx-" + UUID.randomUUID() + "@example.com";     // a shopper of this test's own
        Upstreams.reset();
        Upstreams.standardQuote();
    }

    @Test
    void theOrderItsLinesAndTheClosedCartAreWrittenInOneTransaction() {
        String cartId = cartWithThreeKurtas();

        Http.Answer order = http.post("/api/carts/" + cartId + "/checkout", "{\"email\": \"" + email + "\"}");

        assertThat(order.status()).isEqualTo(201);
        String number = order.body().get("orderNumber").asString();
        assertThat(count("orders WHERE order_number = ?", number)).isEqualTo(1);
        assertThat(count("order_lines l JOIN orders o ON o.id = l.order_id WHERE o.order_number = ?", number))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM carts WHERE id = ?", String.class, cartId))
                .isEqualTo("CHECKED_OUT");
    }

    /** The daily limit is 3 in tests. The fourth order is refused after its rows were written. */
    @Test
    void whenTheOrderIsRejectedNothingOfItStaysNotEvenTheClosedCart() {
        for (int i = 0; i < 3; i++) {
            assertThat(http.post("/api/orders", order(email)).status()).isEqualTo(201);
        }
        String cartId = cartWithThreeKurtas();
        long lastNumber = lastOrderNumber();

        Http.Answer rejected = http.post("/api/carts/" + cartId + "/checkout", "{\"email\": \"" + email + "\"}");

        assertThat(rejected.status()).isEqualTo(409);
        assertThat(rejected.body().get("detail").asString()).startsWith("More than 3 orders in 24 hours");
        // rollbackFor = OrderRejectedException.class: the checked exception rolled everything back.
        assertThat(count("orders WHERE email = ?", email)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT status FROM carts WHERE id = ?", String.class, cartId))
                .isEqualTo("OPEN");
        assertThat(lastOrderNumber()).isEqualTo(lastNumber);        // the number went back too
    }

    /** REQUIRES_NEW: the audit trail committed in a transaction of its own, before the order's rolled back. */
    @Test
    void theAttemptIsRecordedAlthoughTheOrderWasRolledBack() {
        for (int i = 0; i < 3; i++) {
            http.post("/api/orders", order(email));
        }

        assertThat(http.post("/api/orders", order(email)).status()).isEqualTo(409);

        assertThat(jdbc.queryForList("SELECT outcome FROM order_attempts WHERE email = ? ORDER BY id",
                String.class, email)).containsExactly("PLACED", "PLACED", "PLACED", "REJECTED");
        assertThat(http.get("/api/order-attempts").body().get(0).get("outcome").asString()).isEqualTo("REJECTED");
    }

    /** MANDATORY: the method joins a transaction, and refuses to run without one. */
    @Test
    void theOrderNumberCanOnlyBeTakenInsideATransaction() {
        assertThatThrownBy(() -> orders.nextOrderNumber()).isInstanceOf(IllegalTransactionStateException.class)
                .hasMessageContaining("mandatory");

        long before = lastOrderNumber();
        String number = new TransactionTemplate(transactionManager).execute(status -> {
            status.setRollbackOnly();
            return orders.nextOrderNumber();
        });

        assertThat(number).isEqualTo("SC-" + (before + 1));
        assertThat(lastOrderNumber()).isEqualTo(before);            // rolled back: nobody got that number
    }

    // ---- The rules themselves, on a class small enough to read: what @Transactional does with an exception.

    /** Writes one row into the audit trail and then fails, in four ways. */
    public static class Probe {

        private final JdbcTemplate jdbc;

        Probe(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Transactional
        public void failUnchecked(String marker) {
            insert(marker);
            throw new IllegalStateException("unchecked");
        }

        @Transactional
        public void failChecked(String marker) throws Exception {
            insert(marker);
            throw new Exception("checked");
        }

        @Transactional(rollbackFor = Exception.class)
        public void failCheckedWithARule(String marker) throws Exception {
            insert(marker);
            throw new Exception("checked");
        }

        @Transactional(noRollbackFor = IllegalStateException.class)
        public void failUncheckedWithAnException(String marker) {
            insert(marker);
            throw new IllegalStateException("unchecked, but exempt");
        }

        /** Not transactional itself; calls a method that is, on {@code this}. */
        public boolean callsItsOwnTransactionalMethod() {
            return this.isInATransaction();
        }

        @Transactional
        public boolean isInATransaction() {
            return TransactionSynchronizationManager.isActualTransactionActive();
        }

        private void insert(String marker) {
            jdbc.update("INSERT INTO order_attempts (email, outcome, detail, created_at) "
                    + "VALUES (?, 'PROBE', NULL, UTC_TIMESTAMP(6))", marker);
        }
    }

    /** What Spring does for every bean with {@code @Transactional}: a proxy with the transaction interceptor. */
    private Probe probe() {
        ProxyFactory factory = new ProxyFactory(new Probe(jdbc));
        factory.addAdvice(new TransactionInterceptor(transactionManager, new AnnotationTransactionAttributeSource()));
        return (Probe) factory.getProxy();
    }

    @Test
    void anUncheckedExceptionRollsBack() {
        assertThatThrownBy(() -> probe().failUnchecked(email)).isInstanceOf(IllegalStateException.class);

        assertThat(count("order_attempts WHERE email = ?", email)).isZero();
    }

    @Test
    void aCheckedExceptionCommitsUnlessARuleSaysOtherwise() {
        assertThatThrownBy(() -> probe().failChecked(email)).hasMessage("checked");

        assertThat(count("order_attempts WHERE email = ?", email)).isEqualTo(1);      // committed!

        assertThatThrownBy(() -> probe().failCheckedWithARule(email + ".rule")).hasMessage("checked");

        assertThat(count("order_attempts WHERE email = ?", email + ".rule")).isZero();
    }

    @Test
    void noRollbackForKeepsTheWorkAlthoughTheExceptionIsUnchecked() {
        assertThatThrownBy(() -> probe().failUncheckedWithAnException(email))
                .isInstanceOf(IllegalStateException.class);

        assertThat(count("order_attempts WHERE email = ?", email)).isEqualTo(1);
    }

    /** The transaction is in the proxy. A call on {@code this} does not pass the proxy. */
    @Test
    void aTransactionalMethodCalledFromItsOwnClassRunsWithoutATransaction() {
        Probe probe = probe();

        assertThat(probe.isInATransaction()).isTrue();
        assertThat(probe.callsItsOwnTransactionalMethod()).isFalse();
    }

    private String cartWithThreeKurtas() {
        String cartId = http.post("/api/carts", "{\"storeKey\": \"in\"}").body().get("id").asString();
        http.put("/api/carts/" + cartId + "/lines/KURTA-M", "{\"quantity\": 3, \"version\": 0}");
        http.put("/api/carts/" + cartId + "/lines/SPEAKER-BLK", "{\"quantity\": 1, \"version\": 1}");
        return cartId;
    }

    private static String order(String email) {
        return """
                {"storeKey": "in", "email": "%s",
                 "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}"""
                .formatted(email);
    }

    private int count(String fromAndWhere, Object... arguments) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + fromAndWhere, Integer.class, arguments);
    }

    private long lastOrderNumber() {
        return jdbc.queryForObject("SELECT last_number FROM order_numbers WHERE id = 1", Long.class);
    }
}
