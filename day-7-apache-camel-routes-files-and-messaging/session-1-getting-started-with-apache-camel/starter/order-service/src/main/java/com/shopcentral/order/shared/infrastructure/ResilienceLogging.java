package com.shopcentral.order.shared.infrastructure;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.core.registry.EntryAddedEvent;
import io.github.resilience4j.core.registry.EntryRemovedEvent;
import io.github.resilience4j.core.registry.EntryReplacedEvent;
import io.github.resilience4j.core.registry.RegistryEventConsumer;
import io.github.resilience4j.retry.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Makes the fault tolerance visible in the log: one line when a retry waits before its next attempt, one when a
 * circuit breaker changes state. Both are events Resilience4j publishes anyway; a {@code RegistryEventConsumer}
 * bean is told about every retry and breaker the registry creates, and subscribes to them.
 */
@Configuration
public class ResilienceLogging {

    private static final Logger log = LoggerFactory.getLogger("resilience");

    @Bean
    RegistryEventConsumer<Retry> retryLogging() {
        return new OnAdded<>() {
            @Override
            public void onEntryAddedEvent(EntryAddedEvent<Retry> added) {
                added.getAddedEntry().getEventPublisher()
                        .onRetry(event -> log.warn("retry '{}': attempt {} failed ({}), next attempt in {} ms",
                                event.getName(), event.getNumberOfRetryAttempts(),
                                event.getLastThrowable().getMessage(), event.getWaitInterval().toMillis()))
                        .onError(event -> log.warn("retry '{}': gave up after {} attempts ({})", event.getName(),
                                event.getNumberOfRetryAttempts(), event.getLastThrowable().getMessage()));
            }
        };
    }

    @Bean
    RegistryEventConsumer<CircuitBreaker> circuitBreakerLogging() {
        return new OnAdded<>() {
            @Override
            public void onEntryAddedEvent(EntryAddedEvent<CircuitBreaker> added) {
                added.getAddedEntry().getEventPublisher()
                        .onStateTransition(event -> log.warn("circuit breaker '{}': {} -> {}",
                                event.getCircuitBreakerName(), event.getStateTransition().getFromState(),
                                event.getStateTransition().getToState()))
                        .onCallNotPermitted(event -> log.info("circuit breaker '{}' is open: call not made",
                                event.getCircuitBreakerName()));
            }
        };
    }

    /** Only "added" matters here. */
    private abstract static class OnAdded<T> implements RegistryEventConsumer<T> {

        @Override
        public void onEntryRemovedEvent(EntryRemovedEvent<T> removed) {
        }

        @Override
        public void onEntryReplacedEvent(EntryReplacedEvent<T> replaced) {
        }
    }
}
