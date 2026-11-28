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
    // TODO(lab-3.4) a field for the retry
    // TODO(lab-4.3) a field for the circuit breaker
    // TODO(lab-5.1) a field for the bulkhead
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
                // TODO(lab-2.2) ask for the timeouts of this service, not for the defaults
                .requestFactory(clients.requestFactory())
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
                    throw UpstreamErrors.ofResponse(SERVICE, response);
                })
                .build();
        this.inventory = HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
                .createClient(InventoryHttpApi.class);
        // TODO(lab-3.4) ask the registry of retries for the one named NAME
        // TODO(lab-4.3) ask the factory for the circuit breaker named NAME
        // TODO(lab-5.1) ask the registry of bulkheads for the one named NAME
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
        // TODO(lab-3.5) make the call inside the retry
        // TODO(lab-4.4) ... and the retry inside the circuit breaker, with the fallback
        // TODO(lab-5.2) ... and the bulkhead between the two
        return call(() -> inventory.reserve(request));
    }

    /** The compensation. Retried (releasing is safe to repeat), and never stopped by the breaker. */
    @Override
    public void release(String reservationId) {
        // TODO(lab-3.5) inside the retry as well: releasing is safe to repeat
        call(() -> {
            inventory.release(reservationId);
            return reservationId;
        });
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

    // TODO(lab-4.5) the fallback: what reserve() answers when the circuit breaker's run() did not return a
    //   reservation. TODO(lab-5.3) adds the case of the full bulkhead to it.

    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (ResourceAccessException e) {       // no answer at all: refused, or too slow
            throw UpstreamErrors.ofFailure(SERVICE, e);
        }
    }
}
