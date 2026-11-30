package com.shopcentral.order.inventory.infrastructure;

import java.util.List;
import java.util.function.Supplier;

import com.shopcentral.order.inventory.domain.Inventory;
import com.shopcentral.order.inventory.domain.StockReservation;
import com.shopcentral.order.shared.infrastructure.ClientProperties;
import com.shopcentral.order.shared.infrastructure.ResilienceErrors;
import com.shopcentral.order.shared.infrastructure.UpstreamErrors;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/**
 * The {@link Inventory} port, answered by inventory-service, and the place where order-service protects itself
 * from it. Four things stand between the checkout and the HTTP call, from the outside in:
 *
 * <pre>
 * circuit breaker "inventory"   has it failed so often lately that asking is pointless?  then do not ask at all
 *   bulkhead "inventory"        are too many of our requests already waiting for it?     then do not queue up
 *     retry "inventory"         did the attempt fail in a way that may pass?             then ask again, later
 *       timeout                 the read timeout of the HTTP client (shopcentral.clients.inventory)
 *         the HTTP call
 * </pre>
 *
 * The order is a decision. The breaker is outermost, so three attempts of one checkout count as <em>one</em>
 * failure, and an open breaker stops the retries too. The retry is innermost, so every attempt has the timeout
 * of its own.
 *
 * <p>Everything is configured by name in {@code application.yml} under {@code resilience4j.*}; nothing about
 * thresholds or waiting times is in this class.
 */
@Component
public class HttpExchangeInventory implements Inventory {

    static final String SERVICE = "inventory-service";
    /** The name of the breaker, the bulkhead and the retry in the configuration and in Actuator. */
    static final String NAME = "inventory";

    private static final Logger log = LoggerFactory.getLogger(HttpExchangeInventory.class);

    private final InventoryHttpApi inventory;
    private final CircuitBreaker breaker;
    private final Bulkhead bulkhead;
    private final Retry retry;
    private final ResilienceErrors errors;

    /**
     * {@code CircuitBreakerFactory} is Spring Cloud CircuitBreaker: an abstraction with one method that
     * matters, {@code run(call, fallback)}. Resilience4j is the implementation behind it here.
     */
    public HttpExchangeInventory(RestClient.Builder builder, ClientProperties clients,
                                 CircuitBreakerFactory<?, ?> breakers, BulkheadRegistry bulkheads,
                                 RetryRegistry retries, ResilienceErrors errors) {
        RestClient restClient = builder
                .baseUrl(clients.inventory().baseUrl())
                .requestFactory(clients.requestFactory(clients.inventory()))
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
                    throw UpstreamErrors.ofResponse(SERVICE, response);
                })
                .build();
        this.inventory = HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
                .createClient(InventoryHttpApi.class);
        this.breaker = breakers.create(NAME);
        this.bulkhead = bulkheads.bulkhead(NAME);
        this.retry = retries.retry(NAME);
        this.errors = errors;
    }

    /**
     * A POST, and still retried: the {@code reference} is an idempotency key. inventory-service answers a
     * second request with the same reference with the reservation the first one made. Without the key, a retry
     * after a lost answer would hold the stock twice.
     */
    @Override
    public StockReservation reserve(String reference, List<Item> items) {
        InventoryHttpApi.ReserveRequest request = new InventoryHttpApi.ReserveRequest(reference, items);
        return breaker.run(
                () -> bulkhead.executeSupplier(
                        () -> retry.executeSupplier(
                                () -> call(() -> inventory.reserve(request)))),
                this::fallback);
    }

    /** The compensation. Retried (releasing is safe to repeat), and never stopped by the breaker. */
    @Override
    public void release(String reservationId) {
        retry.executeSupplier(() -> call(() -> {
            inventory.release(reservationId);
            return reservationId;
        }));
    }

    /**
     * One attempt, no retry: this is called when inventory-service has just failed to answer three times. A
     * fourth, fifth and sixth wait would keep the shopper waiting for a clean-up they cannot see.
     */
    @Override
    public void releaseByReference(String reference) {
        call(() -> {
            inventory.releaseByReference(reference);
            return reference;
        });
    }

    /**
     * What {@code run} calls instead of returning when the call did not succeed: with the breaker open (the
     * call was never made), the bulkhead full, or the last attempt failed. It has no reservation to offer in
     * the place of the real one, so it answers with an exception: but one the error contract knows, and one that
     * tells the checkout whether stock may be held all the same. What to do then is the checkout's decision
     * ({@code CheckoutFlow}), not this adapter's.
     */
    private StockReservation fallback(Throwable failure) {
        if (failure instanceof CallNotPermittedException open) {
            log.warn("reserve: the circuit breaker '{}' is open, {} was not asked", NAME, SERVICE);
            throw errors.notAsked(SERVICE, open);
        }
        if (failure instanceof BulkheadFullException full) {
            log.warn("reserve: the bulkhead '{}' is full, {} was not asked", NAME, SERVICE);
            throw errors.tooBusy(SERVICE, full);
        }
        if (failure instanceof RuntimeException alreadyOurs) {
            throw alreadyOurs;      // not enough stock (409), or an UpstreamException after the last attempt
        }
        throw new IllegalStateException(failure);
    }

    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (ResourceAccessException e) {       // no answer at all: refused, or too slow
            throw UpstreamErrors.ofFailure(SERVICE, e);
        }
    }
}
