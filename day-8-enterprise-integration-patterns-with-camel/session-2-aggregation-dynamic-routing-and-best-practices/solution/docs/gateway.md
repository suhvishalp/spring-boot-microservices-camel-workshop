# The gateway: one entry point, and what it does on the way

For Day 6. `d6-s1` builds the routes and filters; `d6-s2` adds the edge: CORS, a rate limit, a circuit breaker
with a fallback (the last sections). From `d6-s1` a client talks to one address, `http://localhost:8080`. The services keep their own
ports for the labs; in a real deployment only the gateway would be reachable.

```
   client                         api-gateway :8080                               services
     |   GET /api/stock/KURTA-M        |                                             |
     |-------------------------------->|  RequestIdFilter      (starter)  an id, into the log context, on the answer
     |                                 |  GatewayLoggingFilter (ours)     starts the clock
     |                                 |  route "stock"        Path=/api/stock/{sku}, Method=GET
     |                                 |    RewritePath        /api/inventory/stock/KURTA-M
     |                                 |    lb://inventory-service   ->  the registry's copy  ->  localhost:8084
     |                                 |  RequestIdRelay       (ours)     X-Request-Id on the forwarded request
     |                                 |-------------------------------------------->|  inventory-service
     |                                 |<--------------------------------------------|  200, X-Served-By: inventory-service:8084
     |   200, X-Gateway-Route: stock   |  AddResponseHeader
     |<--------------------------------|  gateway.routes : GET /api/stock/KURTA-M -> route stock -> http://localhost:8084/api/inventory/stock/KURTA-M -> 200 (12 ms)
```

## Why the servlet gateway (Spring Cloud Gateway Server WebMVC), not WebFlux

Spring Cloud Gateway has two servers. `spring-cloud-starter-gateway-server-webflux` is the reactive one, on
Netty, and the one most material describes. `spring-cloud-starter-gateway-server-webmvc` is the servlet one,
on Tomcat, one thread per request. This course uses the servlet one.

| | Consequence |
|---|---|
| The gateway is a Spring MVC application like every service | `shopcentral-starter` applies unchanged: the request id filter, the error contract (`ProblemDetail`), the request id on outgoing calls. A WebFlux gateway would get none of them and would need each written again as a `WebFilter`. |
| One programming model | A filter is a servlet `Filter` or a function on `ServerRequest`; no `Mono`, no `ServerWebExchange`. The logging context (MDC) works, because a request stays on its thread. |
| A route is a `RouterFunction` | The same API as functional endpoints in Spring MVC; `JavaRoutes` is ordinary Spring code. |
| Property names differ from most material | `spring.cloud.gateway.server.webmvc.routes` (the WebFlux flavour: `spring.cloud.gateway.server.webflux.routes`); the old `spring.cloud.gateway.routes` no longer exists in this Spring Cloud version. There is no `default-filters`, no `GlobalFilter` interface and no `/actuator/gateway` here. |
| Some built-in filters exist only for WebFlux | The Redis `RequestRateLimiter` is one; D6-S2 writes its own. |
| A thread per request | A slow service holds a gateway thread for as long as it takes. Timeouts (15 s here) and Tomcat's thread pool are the limits; a reactive gateway holds many more idle connections with few threads. For the load of a course, and of many systems, it does not matter. |

## The routes

Declared in `api-gateway/src/main/resources/application.yml`, tried from top to bottom:

| Route | Predicates | Goes to | Filters |
|---|---|---|---|
| `catalog-canary` | `Path=/api/products/**`, `Header=X-Canary, true` | `http://localhost:${CATALOG2_PORT:8091}`, the second catalogue instance, by address | `AddResponseHeader=X-Gateway-Route, catalog-canary` |
| `catalog-search` | `Path=/api/products`, `Method=GET`, `Query=q` | `lb://catalog-service` | `AddResponseHeader=X-Gateway-Route, catalog-search` |
| `supplier-feed` | `Path=/api/supplier-feeds/**`, `Method=POST` | `lb://catalog-service` | |
| `catalog` | `Path=/api/stores/**, /api/categories/**, /api/products/**, /api/variants/**` | `lb://catalog-service` | |
| `pricing` | `Path=/api/pricing/**` | `lb://pricing-service` | |
| `stock` | `Path=/api/stock/{sku}`, `Method=GET` | `lb://inventory-service` | `CircuitBreaker` with a fallback (from `d6-s2`), `RewritePath` to `/api/inventory/stock/{sku}`, `AddResponseHeader=X-Gateway-Route, stock` |
| `inventory` | `Path=/api/inventory/**` | `lb://inventory-service` | |
| `notification` (from `d6-s2`) | `Path=/api/notifications/**`, `Method=GET` | `lb://notification-service` | |
| `order` | `Path=/api/orders/**, /api/order-events/**, /api/order-attempts/**, /api/carts/**, /api/diagnostics/**` | `lb://order-service` | `RemoveRequestHeader=X-Fail-At-Step` |

Not routed, on purpose: `/actuator/**` of any service, the registry, the config server. What has no route is a
`404` from the gateway in the error contract.

The same routes in Java are `routes/JavaRoutes`, active with the profile `java-routes`
(`RUN_ARGS=--spring.profiles.active=java-routes ./run.sh` starts every process with that profile; only the
gateway knows it). Both are tested with the same tests (`RoutesContract`, `FiltersContract`).

Where the routes live: in the gateway's own `application.yml`, because they belong to its code (a route's
filters are classes of this module). The edge's *settings* (timeouts, and from D6-S2 CORS origins and rate
limits) are in the configuration repository, `config-repo/api-gateway.yml`.

## Filters of our own

| Class | Kind | What it does |
|---|---|---|
| `filter/RequestIdRelay` | a `RequestHttpHeadersFilter` bean: applied to the headers of every forwarded request | Puts the id the gateway answered with on the forwarded request, replacing what the client sent. Its inner `Answer` drops the service's copy of the header from the way back. |
| `filter/GatewayLoggingFilter` | a servlet `Filter`, ordered just inside the request-id filter | One `gateway.routes` line per request: route, target, status, time. Reads the route id and the target from the request attributes the gateway sets. |
| `filter/GatewayErrors` | a `@RestControllerAdvice` | No instance, a refused connection: `503`; no answer within the read timeout: `504`; in the error contract, with the route's id as `service`. |
| `filter/GatewayHttpClient` | a `ClientHttpRequestFactory` bean | The client the gateway forwards with: connect and read timeout from `shopcentral.gateway.*`, HTTP/1.1, no redirects followed. |

"Global" in this gateway is not one interface. A header to add or remove on every forwarded request is a
`RequestHttpHeadersFilter` or `ResponseHttpHeadersFilter` bean; anything around the whole request is a servlet
`Filter`; a filter on one route is a line under `filters:` or a `.before()`, `.after()` or `.filter()` in Java.

## The request id at the edge

The gateway is where a request gets its id. `X-Request-Id: edge-42` from the client is kept; without one the
gateway makes one; an unusable one (`not an id!`) is replaced. The client gets the id in the answer (once), and
`grep <id> logs/*.log` finds the request in `api-gateway.log` and in the log of every service it passed.

## What a client sees when a service is not there

| Situation | Answer |
|---|---|
| the service answers, with any status | the service's answer, unchanged (its `X-Served-By` too) |
| no route matches | `404`, `…/problems/not-found` from the gateway |
| the service's instance refuses the connection (just stopped, still in the registry's copy) | `503`, `…/problems/upstream-failure`, `"service": "<route id>"` |
| the registry's copy has no instance (about 40 s after a stop with the classroom timings) | `503`, the same |
| no answer within 15 s | `504`, `"<route id> did not answer in time"` |

## The edge (D6-S2)

The order of the gateway's own filters around every request, outermost first:

```
RequestIdFilter (starter)   an id, in the log context and on the answer
GatewayLoggingFilter        one line per request, whatever happens below
EdgeCors                    answers preflights; refuses origins that are not listed
RateLimitFilter             one token from the client's bucket in Redis, or 429
  the route                 its predicates, its filters (a circuit breaker on "stock"), lb://, the service
```

### CORS, once

`cors/EdgeCors` is Spring's `CorsFilter` with the rules of `shopcentral.gateway.cors.*`
(`config-repo/api-gateway.yml`) for `/api/**`. No service has CORS configuration.

| Request | Answer |
|---|---|
| a preflight (`OPTIONS`, `Origin`, `Access-Control-Request-Method`) from `http://localhost:3000` or `:5173` | `200` from the gateway, with `Access-Control-Allow-Origin`, `-Methods`, `-Headers`, `Access-Control-Max-Age: 1800`; no service is asked |
| a request with `Origin` from a listed origin | forwarded; the answer gets `Access-Control-Allow-Origin` and `Access-Control-Expose-Headers: X-Request-Id, Location, Retry-After` |
| a request or preflight from any other origin, or with a method that is not allowed | `403 Invalid CORS request`, in plain text (the filter answers before the error contract is in reach); no service is asked |
| a request without `Origin` (curl, Postman, another service) | not a CORS request; untouched |

### The rate limit

`ratelimit/RateLimitFilter` takes one token per request to `/api/**` from the client's bucket;
`ratelimit/RedisRateLimiter` keeps the buckets in Redis with a Lua script
(`src/main/resources/ratelimit/token-bucket.lua`). Settings: `shopcentral.gateway.rate-limit.*`: a bucket of
`burst-capacity` 10, refilled at `replenish-rate` 5 a second.

- Allowed: the answer carries `X-RateLimit-Remaining`. Refused: `429`, `Retry-After: 1`,
  `…/problems/too-many-requests`; the request reaches no service.
- The client is the connection's address, or the value of `X-Client-Id` when a request names itself. The header
  is a teaching aid (everybody in a classroom is `127.0.0.1`, or `0:0:0:0:0:0:0:1`); anybody can write
  anything into it. A real key is one the client cannot choose.
- In Redis: `KEYS shopcentral:rate:*`, `HGETALL shopcentral:rate:client:lab-1` (`tokens`, `at`), and a time to
  live of a few seconds.
- **Redis down: the limiter fails open.** Requests pass uncounted, one warning is logged
  (`Rate limit NOT applied: Redis did not answer (…). Every request passes uncounted for 10 s`), and Redis is
  asked again after the pause. The gateway's health does not include Redis for the same reason.
- The built-in `RequestRateLimiter` with Redis exists only for the WebFlux gateway; this is the same algorithm.
- order-service's `@RateLimiter` (D5-S1) is the other kind: in memory, one bucket for all callers of one
  instance. Per client and across instances needs a store outside the process.
- The limits are a properties class with setters: change them in the configuration repository, commit, and
  `POST :8080/actuator/refresh`.

### A circuit breaker and a fallback on one route

The route `stock` (`GET /api/stock/{sku}`, the stock badge of a product page) has the gateway's
`CircuitBreaker` filter: breaker `stock` (`resilience4j.circuitbreaker.instances.stock` in
`config-repo/api-gateway.yml`), `fallbackUri: forward:/fallback/stock`, and the statuses 500, 502, 503 and 504
count as failures.

| inventory-service | `GET :8080/api/stock/KURTA-M` |
|---|---|
| answers | its answer; `X-Gateway-Route: stock` |
| fails, or answers 5xx | `200 {"sku":"KURTA-M","available":null,"known":false}`, `X-Fallback: stock`, from `fallback/StockFallbackController` |
| failed in half of the last calls (at least 4), or every call took longer than a second | the breaker is `OPEN`: the same fallback in a few milliseconds, and inventory-service is not asked |
| is well again | after 10 s `HALF_OPEN`, two calls are let through, then `CLOSED` |

`GET :8080/actuator/circuitbreakers` shows the state. The other route to the same service,
`/api/inventory/stock/{sku}`, has no breaker and passes the service's 500 on: a fallback is a decision about
one use of a service, not about the service. The checkout's answer to a missing inventory-service is
order-service's (D5-S1), not this one.

## Following one request

`./trace.sh` (`trace.cmd`) places an order through the gateway under a request id of its own, then prints
every log line with that id, service by service, and the rows the request left behind: sixteen lines in six
logs, and rows in `orders.order_attempts` (by the request id), `orders.orders` and `orders.order_lines` (by
the order number in that entry), `inventory.reservations` (by the reservation id the order remembers) and
`notification.order_confirmations` (by the request id again). `./trace.sh <id>` follows a request that was
made earlier. The script reads three databases at once because it is an operator's tool; no service may.
