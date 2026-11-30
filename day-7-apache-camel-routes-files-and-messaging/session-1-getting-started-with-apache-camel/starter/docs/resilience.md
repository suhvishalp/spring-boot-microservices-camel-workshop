# Fault tolerance in ShopCentral: what protects what, and what the shopper sees

For D5-S1. One slow or failing service must not take the checkout down with it. The service that is broken on
purpose is inventory-service; the service that copes is order-service.

## Breaking inventory-service on purpose

`/actuator/faults` in inventory-service (`fault/`), off at every start. It affects `/api/inventory/**` and
nothing else: Actuator keeps answering, so the service looks healthy while nobody can use it.

| Request | Effect |
|---|---|
| `GET /actuator/faults` | what is injected now |
| `POST /actuator/faults {"delayMs": 3000}` | every request waits three seconds, then is done |
| `POST … {"delayMs": 3000, "delayAt": "after"}` | the work is done and committed, the answer is three seconds late |
| `POST … {"failureRate": 100}` | every request is a 500 and nothing is done; `50` for every second one, at random |
| `POST … {"failureRate": 100, "requests": 4}` | the next four requests, then the switch turns itself off |
| `DELETE /actuator/faults` | off |

The switch exists only while `shopcentral.fault-injection.enabled` is `true` (it is, in `application.yml`, as a
teaching aid). It is per instance and in memory.

## The layers, from the outside in

`order-service/…/inventory/infrastructure/HttpExchangeInventory.reserve`:

```
circuit breaker "inventory"     has it failed so often lately that asking is pointless?   do not ask
  bulkhead "inventory"          are five of our requests already waiting for it?          do not queue up
    retry "inventory"           did the attempt fail in a way that may pass?              ask again, later
      read timeout 2 s          shopcentral.clients.read-timeout
        POST /api/inventory/reservations
```

The order is a decision: the breaker outside the retry counts three attempts of one checkout as one failure,
and an open breaker stops the retries too; the retry inside gives every attempt a timeout of its own.

| Pattern | Name | Where it is used | Settings (`resilience4j.*` in order-service's `application.yml`) |
|---|---|---|---|
| Timeout | | every client: `shopcentral.clients.*` (1 s to connect; 2 s to read, 1 s for the catalogue), `spring.cloud.openfeign.client.config.*`; the database: Hikari `connection-timeout` 3 s, `spring.transaction.default-timeout` 5 s | |
| Retry | `catalog` | `@Retry` on `RestTemplateStoreLookup.find`, `FeignProductLookup.bySku`, `HttpExchangeProductLookup.bySku` | 3 attempts, 200 ms doubling, spread by half at random, only failures `WorthRetrying` accepts |
| Retry | `inventory` | `reserve` and `release` in `HttpExchangeInventory` | the same |
| Circuit breaker | `inventory` | `reserve`, through Spring Cloud CircuitBreaker (`CircuitBreakerFactory.create("inventory").run(call, fallback)`) | the last 10 calls, at least 4; opens at 50% failures or 100% calls slower than 1.5 s; 10 s open; 2 trial calls |
| Bulkhead | `inventory` | `reserve` | 5 at once, no waiting |
| Rate limiter | `checkout` | `@RateLimiter` on `POST /api/orders` and `POST /api/carts/{id}/checkout` | 10 per second, no waiting |

pricing-service is not retried and has no breaker: one protected service is enough to learn the patterns on,
and the quote is where a participant can add them (`RestClientPricing`).

## Why the reservation may be retried: the idempotency key

A retry sends the same request again. For a GET that is harmless. `POST /api/inventory/reservations` holds
stock, and a second POST would hold it twice, unless the service can tell that it is the same request. It can:
the caller chooses a `reference` (the checkout's id) *before* the first attempt, and inventory-service answers
a second request with the same reference with the reservation the first one made (`200` in the place of
`201`). The reference is the idempotency key.

The case that needs it, reproducible with `{"delayMs": 3000, "delayAt": "after", "requests": 1}`: inventory
reserves, the answer is late, order-service's read timeout fires. Without the key the checkout would have to
fail and stock would stay held for an order that does not exist. With it, the second attempt gets the
reservation and the order is `PLACED`; the stock is reserved once.

When no attempt gets an answer, the checkout has no reservation id to release by. It has the key:
`DELETE /api/inventory/reservations?reference=<key>` releases whatever is held under it, and is a `204`
whether something was held or not. If that fails too, the audit trail (`GET /api/order-attempts`) gets a
`STRANDED` entry that names the reference. The release is one attempt, not three: it runs when
inventory-service has just failed to answer three times.

`POST /api/orders` itself has no idempotency key: a shopper who sends the order twice gets two orders. The
remedy is the same idea one level up (an `Idempotency-Key` header, stored with the order), and is not built.

## What the caller of order-service gets

Never a 500 for something Resilience4j did. `ResilienceErrors` translates in the adapter, and
`ResilienceExceptionHandler` catches what escapes untranslated.

| Situation | Status | `Retry-After` | `detail` |
|---|---|---|---|
| every attempt failed with a 5xx | 502 | | `inventory-service answered with status 500` |
| every attempt timed out | 504 | | `inventory-service did not answer in time` |
| no connection | 503 | | `inventory-service could not be reached` |
| the breaker is open (`CallNotPermittedException`) | 503 | the breaker's `wait-duration-in-open-state`: 10 | `inventory-service is not available at the moment` |
| the bulkhead is full (`BulkheadFullException`) | 503 | 1 | `Too many requests are waiting for inventory-service` |
| the rate limit is used up (`RequestNotPermitted`) | 429 | the limiter's refresh period: 1 | `Too many requests; try again shortly` |

All are `application/problem+json` with `type` `…/problems/upstream-failure` (and a `service` member) or
`…/problems/too-many-requests`.

## Degrading gracefully: what the shopper sees

The table above is what happens with `shopcentral.checkout.when-inventory-is-unavailable: refuse`. The setting
in `application.yml` is `accept`, and then a shopper is not turned away because of a service they cannot see
(`CheckoutFlow.reserve`):

| inventory-service | The shopper gets |
|---|---|
| answers | `201`, `"status": "PLACED"`, a `reservationId` |
| says there is not enough stock | `409` with inventory's words: still a refusal, it is an answer |
| cannot be asked, or does not answer | `201`, `"status": "AWAITING_STOCK"`, `"reservationId": null`; in the audit trail `DEGRADED`; with the breaker open in about a tenth of a second |

`AWAITING_STOCK` means: we have your order and will confirm it. Nothing in the system confirms it yet: turning
an `AWAITING_STOCK` order into a `PLACED` one (or cancelling it) when inventory is back is a job that reads
those orders and reserves for them, and is not built. Which of the two settings is right is a business
decision: `accept` may sell what is not there, `refuse` turns customers away for a fault of ours.

## Watching it

| What | Where |
|---|---|
| the breaker's state and numbers | `GET :8083/actuator/circuitbreakers`; `GET /actuator/health` under `components.circuitBreakers` (order-service stays `UP` with an open breaker) |
| its history | `GET /actuator/circuitbreakerevents/inventory`: `ERROR`, `STATE_TRANSITION`, `NOT_PERMITTED`, `SUCCESS` |
| retries | `GET /actuator/retries`, `/actuator/retryevents` |
| bulkhead, rate limiter | `GET /actuator/bulkheads`, `/actuator/ratelimiters` |
| in the log (logger `resilience`) | `retry 'inventory': attempt 1 failed (…), next attempt in 274 ms`, `circuit breaker 'inventory': CLOSED -> OPEN`, `circuit breaker 'inventory' is open: call not made`, `… OPEN -> HALF_OPEN`, `… HALF_OPEN -> CLOSED` |

Measured on one laptop, `refuse`, inventory failing every request: four checkouts took 1.0 to 1.5 s each
(three attempts with their waits) and answered 502; the breaker opened with the fourth; the fifth answered
503 with `Retry-After: 10` in 58 ms. Ten seconds after the fault was switched off the breaker was `HALF_OPEN`,
and two orders later `CLOSED`.

## Two things Spring Cloud CircuitBreaker does unless told not to

`spring.cloud.circuitbreaker.resilience4j.disable-thread-pool: true` and `disable-time-limiter: true` are set.
Without them every protected call runs on a thread of a pool of Spring Cloud's own and is cut off after one
second. The first loses the request id (it lives in the request thread's logging context, and the outgoing
call went out without the header); the second is a timeout nobody configured.
