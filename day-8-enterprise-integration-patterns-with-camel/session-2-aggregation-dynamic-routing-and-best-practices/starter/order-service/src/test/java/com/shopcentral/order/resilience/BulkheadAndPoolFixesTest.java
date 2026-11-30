package com.shopcentral.order.resilience;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Properties;
import java.util.concurrent.TimeUnit;

import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.zaxxer.hikari.HikariDataSource;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;

/**
 * Two fixes made after D6-S2, found while the Day 5 sessions were written.
 */
@OrderServiceTest
class BulkheadAndPoolFixesTest {

    @Autowired
    CircuitBreakerRegistry breakers;
    @Autowired
    BulkheadRegistry bulkheads;
    @Autowired
    HikariDataSource dataSource;

    @BeforeEach
    void closedBreakers() {
        Upstreams.reset();
    }

    /**
     * A call the bulkhead refused never reached inventory-service, so it is no evidence about its health:
     * however many are refused, the breaker stays closed and counts nothing.
     */
    @Test
    void aCallRefusedByTheBulkheadIsNotAFailureForTheCircuitBreaker() {
        CircuitBreaker breaker = breakers.circuitBreaker("inventory");
        BulkheadFullException refused = BulkheadFullException
                .createBulkheadFullException(bulkheads.bulkhead("inventory"));

        for (int call = 0; call < 8; call++) {
            breaker.onError(1, TimeUnit.MILLISECONDS, refused);
        }

        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).isZero();
        // ... while a real failure still counts.
        breaker.onError(1, TimeUnit.MILLISECONDS, new IllegalStateException("inventory-service answered 500"));
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).isEqualTo(1);
    }

    /**
     * Every checkout the rate limiter lets in may hold two connections at once (the order's transaction and
     * the audit entry's own): the pool has room for twice the limit of the configuration repository.
     */
    @Test
    void theConnectionPoolHasRoomForTwoConnectionsPerCheckoutTheRateLimiterLetsIn() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource("../config-repo/order-service.yml"));
        Properties configured = yaml.getObject();
        int checkoutsPerSecond = Integer.parseInt(configured.getProperty(
                "resilience4j.ratelimiter.instances.checkout.limit-for-period"));

        assertThat(dataSource.getMaximumPoolSize()).isGreaterThanOrEqualTo(2 * checkoutsPerSecond);
        assertThat(configured.getProperty("spring.datasource.hikari.maximum-pool-size"))
                .isEqualTo(String.valueOf(dataSource.getMaximumPoolSize()));
    }
}
