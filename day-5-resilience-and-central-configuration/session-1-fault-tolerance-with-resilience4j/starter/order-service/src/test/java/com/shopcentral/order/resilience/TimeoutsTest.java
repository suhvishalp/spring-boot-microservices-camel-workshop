package com.shopcentral.order.resilience;

import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import com.shopcentral.order.checkout.application.CheckoutProperties;
import com.shopcentral.order.checkout.application.CheckoutProperties.WhenInventoryIsUnavailable;
import com.shopcentral.order.shared.infrastructure.ClientProperties;
import com.shopcentral.order.testing.Checkouts;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.testing.Http;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.orm.jpa.JpaTransactionManager;

/**
 * D5-S1 Lab 2 · Timeouts everywhere, and why they come first. Every remote call and the database have a limit
 * that is written down; a retry or a circuit breaker without one has nothing to count.
 */
@Disabled("enable in Lab 2")
@OrderServiceTest
class TimeoutsTest {

    @LocalServerPort
    int port;
    @Autowired
    ClientProperties clients;
    @Autowired
    CheckoutProperties checkout;
    @Autowired
    Environment environment;
    @Autowired
    HikariDataSource dataSource;
    @Autowired
    JpaTransactionManager transactions;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
        Upstreams.reset();
        Upstreams.standardQuote();
    }

    @Test
    void everyClientHasAConnectAndAReadTimeoutAndNoneIsForEver() {
        for (ClientProperties.Service service : new ClientProperties.Service[] {clients.catalog(),
                clients.pricing(), clients.inventory()}) {
            assertThat(clients.connectTimeout(service)).isBetween(Duration.ofMillis(1), Duration.ofSeconds(2));
            assertThat(clients.readTimeout(service)).isBetween(Duration.ofMillis(1), Duration.ofSeconds(5));
        }
        // Feign has its own two settings; they are set as well, for all clients and for the catalogue's.
        String feign = "spring.cloud.openfeign.client.config.";
        assertThat(environment.getProperty(feign + "default.connect-timeout", Integer.class)).isEqualTo(1000);
        assertThat(environment.getProperty(feign + "default.read-timeout", Integer.class)).isEqualTo(2000);
        assertThat(environment.getProperty(feign + "catalog-service.read-timeout", Integer.class)).isPositive();
    }

    @Test
    void aServiceCanHaveATimeoutOfItsOwn() {
        // A lookup by key gets less patience than the default (300 ms in this test, 1 s in application.yml).
        assertThat(clients.readTimeout(clients.catalog())).isEqualTo(Duration.ofMillis(300));
        assertThat(clients.readTimeout(clients.pricing())).isEqualTo(clients.readTimeout());
    }

    @Test
    void theDatabaseHasTimeoutsToo() {
        // Waiting for a connection from the pool: 3 s instead of Hikari's 30.
        assertThat(dataSource.getConnectionTimeout()).isEqualTo(3000);
        // A transaction that is still open after 5 s is rolled back.
        assertThat(transactions.getDefaultTimeout()).isEqualTo(5);
    }

    /** Pricing takes three seconds; the shopper has an answer after the read timeout (500 ms in tests). */
    @Test
    void aSlowServiceCostsTheReadTimeoutNotTheTimeItTakes() {
        Upstreams.PRICING.stubFor(post(urlEqualTo("/api/pricing/quotes"))
                .willReturn(Upstreams.json("{}").withFixedDelay(3000)));

        long started = System.nanoTime();
        Http.Answer answer = http.post("/api/orders", Checkouts.order(Checkouts.newEmail()));
        long millis = (System.nanoTime() - started) / 1_000_000;

        assertThat(answer.status()).isEqualTo(504);
        assertThat(answer.body().get("detail").asString()).isEqualTo("pricing-service did not answer in time");
        assertThat(millis).isBetween(500L, 2000L);
    }

    /**
     * The same for inventory, where a timeout is worse than slow: the request was sent, so stock may be held,
     * and order-service does not know. Lab 3 deals with that; here it is only "cut off, not waited for".
     */
    @Test
    void aSlowReservationIsCutOffTooAndTheCheckoutDoesNotKnowWhatHappened() {
        checkout.setWhenInventoryIsUnavailable(WhenInventoryIsUnavailable.REFUSE);
        Upstreams.INVENTORY.stubFor(post(urlEqualTo("/api/inventory/reservations"))
                .willReturn(Upstreams.json("{}").withFixedDelay(5000)));

        long started = System.nanoTime();
        Http.Answer answer = http.post("/api/orders", Checkouts.order(Checkouts.newEmail()));
        long millis = (System.nanoTime() - started) / 1_000_000;

        assertThat(answer.status()).isEqualTo(504);
        assertThat(answer.body().get("service").asString()).isEqualTo("inventory-service");
        assertThat(millis).isLessThan(4000);
    }
}
