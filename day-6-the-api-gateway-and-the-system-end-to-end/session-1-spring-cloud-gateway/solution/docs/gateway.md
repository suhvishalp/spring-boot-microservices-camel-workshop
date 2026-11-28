# The gateway: one entry point, and what it does on the way

For Day 6. From `d6-s1` a client talks to one address, `http://localhost:8080`. The services keep their own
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
| Property names differ from most material | `spring.cloud.gateway.server.webmvc.routes`, not `spring.cloud.gateway.routes`. There is no `default-filters`, no `GlobalFilter` interface and no `/actuator/gateway` here. |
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
| `stock` | `Path=/api/stock/{sku}`, `Method=GET` | `lb://inventory-service` | `RewritePath` to `/api/inventory/stock/{sku}`, `AddResponseHeader=X-Gateway-Route, stock` |
| `inventory` | `Path=/api/inventory/**` | `lb://inventory-service` | |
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
