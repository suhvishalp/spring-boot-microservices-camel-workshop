package com.shopcentral.order.resilience;

import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.shopcentral.order.checkout.application.CheckoutProperties;
import com.shopcentral.order.checkout.application.CheckoutProperties.WhenInventoryIsUnavailable;
import com.shopcentral.order.testing.Checkouts;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.testing.Http;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * D5-S1 Lab 5 · Bulkheads and rate limiters. Two limits of our own making: how many of our requests may wait
 * for inventory-service at once (so that a slow inventory cannot take every thread of order-service), and how
 * many checkouts order-service accepts per second (so that it is not the one that drowns the others).
 */
@Disabled("enable in Lab 5")
@OrderServiceTest
class BulkheadAndRateLimiterTest {

    static final String RESERVATIONS = "/api/inventory/reservations";

    @LocalServerPort
    int port;
    @Autowired
    CheckoutProperties checkout;
    @Autowired
    RateLimiterRegistry limiters;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
        Upstreams.reset();
        Upstreams.standardQuote();
        checkout.setWhenInventoryIsUnavailable(WhenInventoryIsUnavailable.REFUSE);
    }

    /**
     * inventory-service is slow (not too slow: under the read timeout). Eight checkouts arrive together; the
     * bulkhead lets five wait for it, and tells the other three at once that there is no room.
     */
    @Test
    void theBulkheadLetsFiveCheckoutsWaitForInventoryAndRefusesTheRestAtOnce() throws Exception {
        Upstreams.INVENTORY.stubFor(post(urlEqualTo(RESERVATIONS)).willReturn(Upstreams.json("""
                {"id": "%s", "reference": "a-checkout", "status": "HELD", "lines": []}"""
                .formatted(Upstreams.RESERVATION)).withStatus(201).withFixedDelay(400)));

        List<Http.Answer> answers = together(8, () -> http.post("/api/orders", Checkouts.order(Checkouts.newEmail())));

        assertThat(answers).filteredOn(answer -> answer.status() == 201).hasSize(5);
        List<Http.Answer> refused = answers.stream().filter(answer -> answer.status() == 503).toList();
        assertThat(refused).hasSize(3).allSatisfy(answer -> {
            assertThat(answer.header("Retry-After")).isEqualTo("1");
            assertThat(answer.body().get("type").asString()).endsWith("/problems/upstream-failure");
            assertThat(answer.body().get("detail").asString())
                    .isEqualTo("Too many requests are waiting for inventory-service");
        });
        // The three were never sent: that is the point.
        Upstreams.INVENTORY.verify(5, postRequestedFor(urlEqualTo(RESERVATIONS)));
        assertThat(http.get("/actuator/bulkheads").body().get("bulkheads").toString()).contains("inventory");
    }

    /** Two checkouts per second are allowed in this test (ten in application.yml); the others get a 429. */
    @Test
    void theRateLimiterAnswers429WithRetryAfterWhenThePeriodIsUsedUp() throws Exception {
        RateLimiter limiter = limiters.rateLimiter("checkout");
        limiter.changeLimitForPeriod(2);
        try {
            Thread.sleep(1100);        // the new limit counts from the next period on

            List<Http.Answer> answers = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                answers.add(http.post("/api/orders", Checkouts.order(Checkouts.newEmail())));
            }

            List<Http.Answer> limited = answers.stream().filter(answer -> answer.status() == 429).toList();
            // Two pass and four do not; when a new period begins in between, up to two more pass.
            assertThat(limited.size()).isBetween(2, 4);
            assertThat(answers).filteredOn(answer -> answer.status() == 201).hasSize(6 - limited.size());
            assertThat(limited).allSatisfy(answer -> {
                assertThat(answer.header("Retry-After")).isEqualTo("1");
                assertThat(answer.header("Content-Type")).isEqualTo("application/problem+json");
                assertThat(answer.body().get("type").asString()).endsWith("/problems/too-many-requests");
                assertThat(answer.body().get("requestId").asString()).isNotBlank();
            });
            // Only the checkout routes are limited: reading is not.
            assertThat(http.get("/api/order-attempts").status()).isEqualTo(200);
            assertThat(http.get("/actuator/ratelimiters").body().get("rateLimiters").toString()).contains("checkout");
        } finally {
            limiter.changeLimitForPeriod(1000);
            Thread.sleep(1100);
        }
    }

    private static <T> List<T> together(int count, Callable<T> action) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(pool.submit(action));
            }
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
