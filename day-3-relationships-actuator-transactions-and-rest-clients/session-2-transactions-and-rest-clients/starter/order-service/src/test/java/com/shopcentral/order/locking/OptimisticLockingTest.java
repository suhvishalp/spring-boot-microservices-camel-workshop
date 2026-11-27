package com.shopcentral.order.locking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.shopcentral.order.cart.infrastructure.CartEntity;
import com.shopcentral.order.cart.infrastructure.CartJpaRepository;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** D3-S2 Lab 2 · two tabs, one cart: optimistic locking with {@code @Version}. */
@Disabled("enable in Lab 2")
@OrderServiceTest
class OptimisticLockingTest {

    @LocalServerPort
    int port;
    @Autowired
    CartJpaRepository carts;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PlatformTransactionManager transactionManager;
    Http http;
    String cartId;

    @BeforeEach
    void aNewCart() {
        http = new Http(port);
        Upstreams.reset();
        cartId = http.post("/api/carts", "{\"storeKey\": \"in\"}").body().get("id").asString();
    }

    @Test
    void everyChangeCountsTheVersionUp() {
        assertThat(http.get("/api/carts/" + cartId).body().get("version").asLong()).isZero();

        Http.Answer first = setLine("KURTA-M", 1, 0);
        Http.Answer second = setLine("KURTA-M", 2, 1);

        assertThat(first.body().get("version").asLong()).isEqualTo(1);
        assertThat(second.body().get("version").asLong()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT version FROM carts WHERE id = ?", Long.class, cartId)).isEqualTo(2);
    }

    /** Two tabs read the cart at version 0. The first change wins; the second is told, and overwrites nothing. */
    @Test
    void theSecondTabWithTheStaleVersionGets409AndTheFirstChangeStays() {
        Http.Answer tabOne = setLine("KURTA-M", 2, 0);
        Http.Answer tabTwo = setLine("SPEAKER-BLK", 1, 0);

        assertThat(tabOne.status()).isEqualTo(200);
        assertThat(tabTwo.status()).isEqualTo(409);
        assertThat(tabTwo.header("Content-Type")).isEqualTo("application/problem+json");
        assertThat(tabTwo.body().get("type").asString()).endsWith("/problems/concurrent-update");
        assertThat(http.get("/api/carts/" + cartId).body().get("lines").findValuesAsString("sku"))
                .containsExactly("KURTA-M");

        // Read again, repeat the change on the version that is there now.
        long current = http.get("/api/carts/" + cartId).body().get("version").asLong();
        assertThat(setLine("SPEAKER-BLK", 1, current).status()).isEqualTo(200);
    }

    /**
     * The real race: two transactions that both read version 0 before either writes. The barrier holds each
     * writer after its read until the other has read too. Hibernate sends
     * {@code update carts set ... version=1 where id=? and version=0} twice; the second one changes no row.
     */
    @Test
    void twoWritersInTheSameMomentOneCommitsAndOneFails() throws Exception {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        CyclicBarrier bothHaveRead = new CyclicBarrier(2);
        Callable<String> writer = () -> {
            String name = Thread.currentThread().getName();
            try {
                transaction.executeWithoutResult(status -> {
                    CartEntity cart = carts.findById(cartId).orElseThrow();
                    await(bothHaveRead);
                    cart.setLine("KURTA-M", name.endsWith("1") ? 1 : 5, Instant.now());
                });
                return "committed";
            } catch (OptimisticLockingFailureException e) {
                return "failed: " + e.getClass().getSimpleName();
            }
        };

        ExecutorService twoTabs = Executors.newFixedThreadPool(2);
        List<Future<String>> results = new ArrayList<>(twoTabs.invokeAll(List.of(writer, writer)));
        twoTabs.shutdown();

        assertThat(List.of(results.get(0).get(), results.get(1).get()))
                .containsExactlyInAnyOrder("committed", "failed: ObjectOptimisticLockingFailureException");
        assertThat(jdbc.queryForObject("SELECT version FROM carts WHERE id = ?", Long.class, cartId)).isEqualTo(1);
    }

    /** The same race written the way it goes wrong: no version in the WHERE clause, and one change is lost. */
    @Test
    void withoutAVersionCheckTheLastWriterSilentlyWins() {
        setLine("KURTA-M", 1, 0);
        String read = "SELECT quantity FROM cart_lines WHERE cart_id = ? AND sku = 'KURTA-M'";
        int seenByTabOne = jdbc.queryForObject(read, Integer.class, cartId);
        int seenByTabTwo = jdbc.queryForObject(read, Integer.class, cartId);

        String write = "UPDATE cart_lines SET quantity = ? WHERE cart_id = ? AND sku = 'KURTA-M'";
        jdbc.update(write, seenByTabOne + 1, cartId);       // tab one adds one
        jdbc.update(write, seenByTabTwo + 5, cartId);       // tab two adds five, to what it saw

        assertThat(jdbc.queryForObject(read, Integer.class, cartId)).isEqualTo(6);    // 7 were put in the cart
    }

    @Test
    void aCheckedOutCartCannotBeChangedAndCannotBeCheckedOutTwice() {
        Upstreams.quote("INR", 0, new Upstreams.Line("KURTA-M", 1, 149_900));
        setLine("KURTA-M", 1, 0);
        String checkout = "{\"email\": \"lock-" + cartId + "@example.com\"}";

        assertThat(http.post("/api/carts/" + cartId + "/checkout", checkout).status()).isEqualTo(201);
        assertThat(http.post("/api/carts/" + cartId + "/checkout", checkout).status()).isEqualTo(409);
        assertThat(setLine("KURTA-M", 2, 2).status()).isEqualTo(409);
    }

    private Http.Answer setLine(String sku, int quantity, long version) {
        return http.put("/api/carts/" + cartId + "/lines/" + sku,
                "{\"quantity\": " + quantity + ", \"version\": " + version + "}");
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
