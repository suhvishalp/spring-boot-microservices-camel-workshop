# D6-S1 · Spring Cloud Gateway

**One gateway becomes the single entry point.** Day 6 · Session 1 · 120 minutes · about 95 minutes of labs ·
runs: the gateway on port 8080 in front of four services on 8081 to 8084, the config server on port 8888, the
registry on port 8761, MySQL 8.4 in a container on port 3306

<!-- portal:study-notes -->

## 1 · The API gateway and its routes: predicates, `lb://` addresses and the order of routes

### Four services, four addresses: what a client should not have to know

ShopCentral is four services, and so far a client has to know all of them:

| To do this | A client calls | And therefore knows |
|---|---|---|
| Show a product | `http://localhost:8081/api/products/desk-lamp` | that products belong to catalog-service, and where it runs |
| Show a price | `http://localhost:8082/api/pricing/prices/LAMP-BRASS` | the same about pricing-service |
| Place an order | `http://localhost:8083/api/orders` | the same about order-service |
| Show stock | `http://localhost:8084/api/inventory/stock/LAMP-BRASS` | the same about inventory-service |

Inside the system that knowledge was removed on Day 4: order-service asks the registry for "catalog-service"
and never sees a port. A browser, a mobile app or a partner's system cannot do that. They are outside, they
cannot reach the registry, and they should not be able to.

Every row of the table is a coupling between a client and the way the system happens to be cut today:

- **The cut changes.** The day the search moves out of catalog-service into a service of its own, every
  client that calls `/api/products?q=` must be changed and released again.
- **Every service is exposed.** Four ports are open to the outside, each with its own Actuator endpoints,
  each needing TLS, authentication, CORS and a limit on requests. Four implementations, four chances to
  forget one.
- **Instances come and go.** A second instance of the catalogue has another port. A client outside cannot
  follow that.
- **One question has four answers.** "What did request X do?" starts in four logs.

An **API gateway** is one application that stands between the clients and the services. Clients know one
address. The gateway knows which service owns which path, finds an instance of it, and passes the request
on.

```
                               ┌──────────────────────────┐        ┌───────────────────────────┐
   browser ──┐                 │  API gateway   :8080     │   ┌───▶│ catalog-service   :8081   │
   mobile  ──┼── one address ─▶│  routes:                 │───┤    │ catalog-service   :8091   │
   partner ──┘                 │   /api/products/** ──────│───┘    ├───────────────────────────┤
                               │   /api/pricing/**  ──────│───────▶│ pricing-service   :8082   │
                               │   /api/orders/**   ──────│───────▶│ order-service     :8083   │
                               │   /api/inventory/** ─────│───────▶│ inventory-service :8084   │
                               └────────────┬─────────────┘        └───────────────────────────┘
                                            │ "who is catalog-service?"
                                            ▼
                                     registry :8761
```

The pattern has older relatives, and the differences are a common interview question:

| | Works on | Knows about | Typical example |
|---|---|---|---|
| Load balancer | Connections or requests | Instances of **one** service, and their health | A cloud load balancer; Spring Cloud LoadBalancer inside a service |
| Reverse proxy | HTTP requests | Hosts and paths, static rules | nginx, HAProxy |
| API gateway | HTTP requests, as an API | Routes, the registry, and the concerns of an API: identity, limits, versions, request ids | Spring Cloud Gateway, Kong, a cloud provider's API gateway |
| Service mesh | Every call **between** services | All services, through a proxy beside each instance | Istio, Linkerd |

An API gateway is a reverse proxy that is programmed like the rest of the system. That is the reason to
write one with Spring: its routes use the registry you already have, its filters are Java, and it is built,
tested and deployed like a service.

### What belongs at the edge, and what does not

The gateway is the one place every request passes. That makes it the right place for what is **the same for
every request, whichever service answers**, and the wrong place for everything else.

| Belongs at the edge | Why there |
|---|---|
| Routing: which service owns this path | It is the gateway's reason to exist |
| TLS termination | One certificate, one place to renew it |
| Authentication: is this token valid, who is it | Checked once, before any service spends work on the request |
| CORS | A browser talks to one origin: the gateway (next session) |
| Rate limiting | A client is limited across the whole API, not per service (next session) |
| The request id | A request gets its id where it enters; everything behind logs the same one |
| An access log | One line per request, in one place |
| Removing what must not come in from outside | Internal headers, debugging switches |
| A coarse timeout | Nobody outside waits longer than the edge allows |

| Does not belong at the edge | Why not |
|---|---|
| Business rules ("an order above 50,000 needs approval") | The rule belongs to the service that owns orders. In the gateway it is invisible to that team, untested by their tests and skipped by every call that does not pass the gateway. |
| Authorisation about domain objects ("may Asha see *this* order?") | Only order-service knows whose order it is |
| Joining data of several services into one answer | That is an application with a domain of its own (often called a backend for frontend). A gateway that does it has become one, and gets its release cycle and its bugs. |
| Reshaping one service's payloads | A service's contract is the service's. If its JSON is wrong for clients, change the service. |
| Retrying a `POST` | The gateway cannot know whether it is safe (Day 5: idempotency) |
| State | A gateway that remembers things cannot be run as three interchangeable instances |

A useful test: **could this line be deleted from the gateway without any service's behaviour being wrong?**
If no, a business rule has leaked into the edge.

The gateway also costs something, and a design that adds one should be able to say so:

- One more network hop for every request, a few milliseconds.
- A new single point of failure. In production a gateway runs as two or more instances behind a load
  balancer, and it holds no state so that it can.
- A shared file that every team wants to change. Keep routes coarse (`/api/orders/**`, not one route per
  endpoint) so that a new endpoint in a service needs no change at the edge.

### Spring Cloud Gateway: route, predicate, filter

Spring Cloud Gateway is the Spring Cloud project for writing an API gateway as a Spring Boot application.
There is no annotation to switch it on: the starter on the class path is the gateway. Its vocabulary is
three words.

| Word | What it is | Example |
|---|---|---|
| **Route** | The unit of configuration: an id, a destination (`uri`), a list of predicates and a list of filters | "`reviews`: requests for `/api/reviews/**` go to review-service" |
| **Predicate** | A condition on the request. A route applies when all of its predicates are true. | `Path=/api/reviews/**`, `Method=GET` |
| **Filter** | Something done to the request before it is forwarded, or to the answer on the way back | Add a header, rewrite the path |

```
 request ──▶ for each route, from the top:  do ALL its predicates match?
                 │ no ── next route ── … ── none left: 404
                 │ yes
                 ▼
             filters, on the way in      (change the path, add or remove request headers)
                 ▼
             forward to the uri          (lb://name: ask the load balancer for an instance first)
                 ▼
             filters, on the way back    (add or remove response headers)
                 ▼
 answer  ◀── status, headers and body of the service, otherwise unchanged
```

What the gateway does not do is as important: it does not read or change the body, it does not interpret
the status. A `404` or a `409` from a service arrives at the client exactly as the service wrote it.

### Two flavours of Spring Cloud Gateway, and the one this course uses

Spring Cloud Gateway is two products with one name. They share the vocabulary and the configuration format,
and almost no classes.

| | Server WebFlux | Server WebMVC |
|---|---|---|
| Starter | `spring-cloud-starter-gateway-server-webflux` | `spring-cloud-starter-gateway-server-webmvc` |
| Built on | Spring WebFlux and Reactor, on Netty | Spring MVC and the servlet API, on Tomcat |
| A request is handled by | A few event-loop threads, never blocking | One thread from Tomcat's pool, from start to finish |
| Code you write returns | `Mono<Void>` | Ordinary values |
| History | The original. Most books, courses and answers on the web describe it. | The newer one |

**This course uses Server WebMVC, the servlet flavour.** The reasons:

1. **One programming model.** Every service in ShopCentral is a servlet application. A filter in the
   gateway is written like a filter in a service: no `Mono`, no `ServerWebExchange`, and a stack trace that
   reads from top to bottom.
2. **The course's own starter applies at the edge unchanged.** The request id filter, the error contract
   (`ProblemDetail`) and the request id on outgoing calls are servlet code. A WebFlux gateway would get none
   of them; each would have to be written a second time as reactive code.
3. **The logging context works.** A request stays on one thread, so the request id in the logging context
   (MDC) is in every log line without extra machinery.

What it costs: a slow service holds a gateway thread for as long as it takes, so timeouts and Tomcat's
thread pool are the limits. A reactive gateway holds many more waiting connections with few threads. For
the load of a classroom, and of many real systems, the difference does not matter; for a gateway in front
of tens of thousands of slow or streaming connections it does. A few built-in features also exist only in
the WebFlux flavour; the table below names them.

You will read tutorials written for the other flavour. The next table is the dictionary.

### The same things, spelled in each flavour

Checked against version 5.1.0 of both (Spring Cloud 2026.0).

| Thing | Server WebMVC (this course) | Server WebFlux |
|---|---|---|
| Routes in configuration | `spring.cloud.gateway.server.webmvc.routes` | `spring.cloud.gateway.server.webflux.routes` |
| The same before release train 2025.0 | `spring.cloud.gateway.mvc.routes`, starter `spring-cloud-starter-gateway-mvc` | `spring.cloud.gateway.routes`, starter `spring-cloud-starter-gateway` |
| Filters for every route, in configuration | Not available | `spring.cloud.gateway.server.webflux.default-filters` |
| Routes in Java | A `RouterFunction<ServerResponse>` bean, built with `GatewayRouterFunctions.route("id")` | A `RouteLocator` bean, built with `RouteLocatorBuilder` |
| A predicate in Java | A Spring MVC `RequestPredicate` from `GatewayRequestPredicates` | A lambda on the builder: `r.path(…).and().method(…)` |
| A filter on one route | A `HandlerFilterFunction`, or a function for `.before(…)` or `.after(…)` | A `GatewayFilter`, usually made by a `GatewayFilterFactory` |
| A filter on every request: **"global filter"** | A servlet `Filter`; for headers only, a `RequestHttpHeadersFilter` or `ResponseHttpHeadersFilter` bean | A bean that implements `GlobalFilter` (and `Ordered`) |
| The request, in your code | `ServerRequest`, or `HttpServletRequest` in a servlet filter | `ServerWebExchange` |
| Which route took the request | Request attribute `MvcUtils.GATEWAY_ROUTE_ID_ATTR` | Exchange attribute `ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR` |
| The routes, at run time | No endpoint | `/actuator/gateway` |
| A rate limiter backed by Redis | Not built in | The filter `RequestRateLimiter` with `RedisRateLimiter` |

Three consequences for reading other material:

- **The property prefix is the first thing to check.** Both flavours changed theirs with release train
  2025.0. An article that says `spring.cloud.gateway.routes` describes the WebFlux flavour before that
  change. In the version of this course that prefix is not read at all: the application starts, has no
  routes, and answers `404` to everything, without a warning.
- **"Global filter" is a WebFlux term.** When a tutorial says "write a global filter", it means "implement
  `GlobalFilter`". That interface does not exist in the servlet flavour. The same job is done here by a
  servlet filter, which is topic 3.
- **The shortcut notation is shared.** `- Path=/api/reviews/**` and `- AddResponseHeader=X-Edge, yes` mean
  the same in both. A route copied from a WebFlux tutorial usually works under the other prefix, unless it
  uses one of the filters that only WebFlux has.

### Declaring a route in configuration

A route in YAML is an entry in a list:

```yaml
spring:
  cloud:
    gateway:
      server:
        webmvc:
          routes:
            - id: reviews                       # a name: in logs, in errors, in metrics
              uri: lb://review-service          # where to send it
              predicates:                       # when this route applies: ALL of them
                - Path=/api/reviews/**
                - Method=GET
              filters:                          # what to do on the way (topic 2)
                - AddResponseHeader=X-Edge, yes
```

`Path=/api/reviews/**` is the **shortcut notation**: the name of a predicate or filter, an equals sign, and
its arguments separated by commas. The names are those of the built-in predicates and filters; a misspelt
name stops the application at start-up, which is the kind of error you want.

Three rules about the `uri`:

- It is scheme, host and port: `http://localhost:9000`, `https://partner.example`, or `lb://review-service`.
- The path of the incoming request is kept and appended. To change the path, use a filter; do not write a
  path into the `uri`.
- The scheme `lb` is not a protocol. It tells the gateway to ask the load balancer (below).

Declared like this, the route table is **declarative configuration**: data that a person can read without
reading Java, that can be reviewed line by line, and that could differ between environments without a
build.

### Predicates: path, method, header and query, and how they combine

The four that matter most, in the shortcut notation:

| Predicate | Matches when | Examples |
|---|---|---|
| `Path` | The request's path fits one of the patterns | `Path=/api/reviews/**` · `Path=/api/reviews/{id}` · `Path=/api/a/**, /api/b/**` |
| `Method` | The HTTP method is one of those listed | `Method=GET` · `Method=POST,PUT` |
| `Header` | The header is present; with a second argument, its value matches that regular expression | `Header=X-Tenant` · `Header=X-Tenant, \d+` |
| `Query` | The query parameter is present; with a second argument, its value matches that regular expression | `Query=q` · `Query=sort, asc\|desc` |

About path patterns: `*` is one segment, `**` is any number of segments including none, `{id}` is one
segment with a name. So `/api/reviews/**` also matches `/api/reviews` itself, and `/api/reviews/{id}` does
not match `/api/reviews/7/votes`.

There are more: `Host` (the host name the client used), `Cookie`, `After`, `Before` and `Between` (a route
that exists from or until a moment), `Weight` (send eight of ten requests one way and two another). You
will rarely need them, and it is good to know they exist before writing code.

**How predicates combine.**

- Several predicates **on one route** are joined with **and**: all must match.
- Several patterns **inside one `Path`** (or methods inside one `Method`) are joined with **or**: any of
  them.
- There is no "or" between two different predicates in configuration. Write two routes with the same
  `uri`, or write the route in Java, where predicates have `.and()`, `.or()` and `.negate()` (topic 4).

What each kind of predicate is good for in practice:

| Predicate | Typical use |
|---|---|
| Path | Ownership: this part of the API belongs to that service |
| Method | Splitting reads from writes (reads to a replica, writes to the primary), or letting only one method in |
| Header | A canary or a beta: requests that carry a marker go to the new version; routing by API version or tenant |
| Query | Carving one operation out of a path, such as a search, without changing the URL clients use |

### `lb://`: how the gateway uses the registry

`uri: lb://review-service` means: for every request, choose an instance of the service that is registered
under the name `review-service`.

```
 gateway                                                                  registry (Eureka)
   │   at start-up, then every few seconds: "give me the registry"  ───────────▶│
   │◀───────────  REVIEW-SERVICE: localhost:8085, localhost:8095  ──────────────│
   │
   │  a request for /api/reviews/7 matches the route "reviews"
   │    1. the load balancer looks in the LOCAL COPY for review-service
   │    2. it picks one instance: round robin by default, so 8085, 8095, 8085, …
   │    3. the request goes to http://localhost:8095/api/reviews/7
```

This is the client-side load balancing of Day 4, used by a new client. The gateway is a Eureka client like
order-service: it needs the Eureka client and Spring Cloud LoadBalancer on its class path, and it keeps a
copy of the registry in memory. Four things follow.

- **No address of a service appears in the gateway's configuration.** A second instance is used as soon as
  the gateway's copy has it; no route changes.
- **The registry is not asked per request.** The local copy is. If the registry is down, the gateway keeps
  routing with what it last knew.
- **The copy can be stale.** An instance that died a moment ago is still in it, and the request sent there
  is refused. What the client sees then is the gateway's decision (below).
- **The name is `spring.application.name` of the service**, upper or lower case. A typing mistake in it is
  not an error at start-up. It is "no instance", at the first request.

A route can also name a plain address (`uri: http://localhost:8091`). Then the registry and the load
balancer are not involved, and the route breaks when that address changes. It is right for something
outside the system, or for sending selected requests to one particular instance on purpose.

### The order of routes, and what happens when no route matches

**Routes are tried from top to bottom, and the first whose predicates all match takes the request.** There
is no "most specific wins". The consequence is a rule for writing the list: **specific routes above general
ones.**

```yaml
routes:
  - id: reviews-export                 # must be first
    uri: lb://report-service
    predicates:
      - Path=/api/reviews/export
  - id: reviews
    uri: lb://review-service
    predicates:
      - Path=/api/reviews/**           # would also match /api/reviews/export
```

With the two in the other order, `reviews-export` would never be used, and nothing would say so: every
request would get an answer, from the wrong service. A test per route is the only protection.

**When no route matches**, the gateway forwards nothing. In the servlet flavour a route is one of Spring
MVC's handlers, so the request falls through to the rest of Spring MVC, finds no controller and no static
file, and is answered `404 Not Found` by the gateway application itself. With this course's error contract:

```json
{"type": "…/problems/not-found", "title": "Not Found", "status": 404,
 "detail": "No static resource api/nothing.", "instance": "/api/nothing", "requestId": "…"}
```

That is a feature. **What has no route is not reachable from outside**: the Actuator endpoints of the
services, the registry's pages, the config server with its decrypted passwords. A gateway's route table is
also the list of what the system exposes.

It also means there are two kinds of `404` behind one address, and they must be told apart: "the gateway
has no route for this path" and "the service has no such product". Only the second comes from a service,
and in ShopCentral only the second carries the header `X-Served-By`.

### When the service gives no answer

A service's answer, whatever its status, is passed on. The cases without an answer are the gateway's to
explain, and a gateway that has not thought about them answers `500 Internal Server Error` for all of them,
which says "the gateway is broken" when it is not.

| Situation | What a client should get | Why |
|---|---|---|
| The registry's copy has no instance of the service | `503 Service Unavailable` | Nothing was sent; trying again later may work |
| The chosen instance refuses the connection | `503` | The same, a moment earlier: the instance has gone and the copy is stale |
| The service does not answer within the gateway's read timeout | `504 Gateway Timeout` | The request **was** sent and may have been carried out. The client must not assume it failed. |

Two settings decide the last row: how long the gateway waits for a connection, and how long for the answer.
The read timeout of a gateway must be **longer** than the worst legitimate time of the slowest service
behind it. A gateway that gives up while order-service is still completing a checkout makes the client send
the order a second time.

## 2 · Filters: path rewriting, headers and request ids

### What a filter is, and where it acts

A filter is a function on a route. It sees the request before it is forwarded, the answer on the way back,
or both.

| Kind | Acts on | Can | Examples |
|---|---|---|---|
| Before | The request, before forwarding | Change path, query, headers; choose the destination | `RewritePath`, `AddRequestHeader`, `RemoveRequestHeader` |
| After | The answer, on the way back | Change status and response headers | `AddResponseHeader`, `RemoveResponseHeader`, `SetStatus` |
| Around | The whole forwarding | Decide not to forward, forward more than once, measure | `CircuitBreaker`, `Retry`, the load balancer of `lb://` |

In configuration all three kinds are lines under `filters:`, applied in the order written. In Java the
kinds are visible in the method names (topic 4).

A filter on a route is **scoped to that route**: it does nothing for requests another route takes. That is
the difference from the filters of topic 3.

### Built-in filters worth knowing

| Filter (shortcut notation) | Does |
|---|---|
| `AddRequestHeader=X-From-Edge, yes` | Adds a header to the forwarded request |
| `SetRequestHeader=X-Tenant, shop` | Sets it, replacing what the client sent |
| `RemoveRequestHeader=X-Debug` | Takes a header off before forwarding |
| `AddResponseHeader=X-Edge, yes` | Adds a header to the answer |
| `SetResponseHeader=Cache-Control, no-store` | Sets it, replacing the service's |
| `RemoveResponseHeader=X-Powered-By` | Hides a header of the service from the client |
| `DedupeResponseHeader=Access-Control-Allow-Origin` | Keeps one value when gateway and service both set a header |
| `RewritePath=/old/(?<rest>.*), /new/$\{rest}` | Replaces the path, with a regular expression |
| `StripPrefix=1` | Removes the first segment(s): `/shop/api/x` becomes `/api/x` |
| `PrefixPath=/v1` | Puts a prefix in front |
| `SetPath=/fixed/path` | Replaces the path with a given one |
| `AddRequestParameter=source, edge` · `RemoveRequestParameter=debug` | The same for query parameters |
| `RedirectTo=302, https://shop.example/new` | Answers with a redirect instead of forwarding |
| `SetStatus=202` | Changes the status of the answer |
| `RequestSize=5MB` | Refuses larger request bodies with `413` |
| `CircuitBreaker=…` · `Retry=…` | Resilience at the edge (next session) |

All of these exist in both flavours. The list in the reference documentation is longer; the habit to form
is to look there before writing a filter of your own.

### Rewriting the path: the public API is not the services' API

Services name their paths for themselves. inventory-service says `/api/inventory/stock/{sku}` because
everything it serves starts with `/api/inventory`. The public API may want something shorter, or stable
while services are renamed, split and merged. A path-rewriting filter is the seam between the two:

```yaml
- id: review-images
  uri: lb://media-service
  predicates:
    - Path=/api/reviews/{id}/image
  filters:
    - RewritePath=/api/reviews/(?<id>[^/]+)/image, /media/review-images/$\{id}
```

The filter has two arguments: a Java regular expression for the incoming path, and the replacement. Named
groups (`(?<id>…)`) of the first are used in the second.

Two details cause most of the trouble.

**The path variable of the predicate and the group of the filter are different things.** `{id}` in `Path=`
only decides whether the route matches. The filter sees the path as text and needs its own expression. They
happen to carry the same name, and nothing connects them.

**In YAML the replacement is written `$\{id}`, not `${id}`.** Spring reads `${…}` in any configuration value
as a property placeholder, before the gateway ever sees the line. What happens with a plain `${id}` depends
on luck:

| Is there a property or environment variable named `id`? | What a plain `${id}` in the YAML does |
|---|---|
| No | Spring leaves the text alone, and the route works. Nobody notices the mistake. |
| Yes (somebody exported `id` in the shell, or a property of that name is added next year) | Spring puts **its value** into the route. Every request is rewritten to the same wrong path. |

The backslash keeps Spring away; the gateway removes it. In Java there is no placeholder processing, and
the replacement is a plain `"${id}"`.

`StripPrefix` and `PrefixPath` are the simple cases and need no expression: a gateway that publishes
everything under `/shop` and forwards without it uses `StripPrefix=1`.

### Adding and removing headers at the edge

Headers are how the edge talks to the services and to the client without touching bodies.

| Direction | Typical use |
|---|---|
| Add to the request | What the edge has established: the authenticated user, the tenant, the client's plan. Services trust it **because** it can only come from the gateway. |
| Remove from the request | Everything a client must not be able to say: those same internal headers, when sent from outside; debugging and fault-injection switches |
| Add to the answer | Diagnostics (which route answered), security headers the same for every service |
| Remove from the answer | What the services reveal about themselves: `Server`, `X-Powered-By`, internal ids |

The second row is the one teams forget. If services trust `X-User-Id` from the gateway, the gateway **must**
remove any `X-User-Id` a client sends, or anybody can be anybody. The rule: a header that means something
inside the system is removed or overwritten at the edge.

The gateway also handles some headers by itself. Hop-by-hop headers (`Connection`, `Keep-Alive`,
`Transfer-Encoding`, `TE`, `Trailer`, `Upgrade` and the proxy authentication pair) describe one connection
and are not forwarded. There are built-in header filters for `Forwarded` and `X-Forwarded-*`, which tell a
service who the original client was; they are governed by the `…webmvc.trusted-proxies` and
`…webmvc.x-forwarded-request-headers-filter.*` properties. Look at what a service really receives before
relying on them.

### The request id at the edge

Since Day 3 every ShopCentral service gives each request an id: it takes `X-Request-Id` from the caller if
the value is usable (letters, digits, dot, underscore and hyphen, at most 64 characters), makes one
otherwise, puts it into every log line and answers with it. On Day 4 the id started to travel: a service
that calls another sends it along.

The gateway is now the first application a request meets, so **the edge is where a request gets its id**.
Three cases:

| The client sends | The gateway | The services see |
|---|---|---|
| `X-Request-Id: checkout-7` | keeps it | `checkout-7` |
| nothing | makes an id | that id |
| `X-Request-Id: not an id!` | makes an id, because the value is unusable | that id, **not** what the client sent |

The third row needs code. A gateway forwards the client's headers as they came, so the unusable value would
travel on while the gateway logs and answers a new one; every service would then replace it with yet
another. One request, five ids. The edge has to put **its** id on the forwarded request.

The way back has the mirror problem. The gateway's own filter puts the id on the answer, and the service's
answer carries the same header, which the gateway passes through. The client gets the header twice. One of
the two has to be dropped.

Both are changes to headers of **every** forwarded request, whatever the route. Writing them as a filter on
each route would be eight copies. The servlet flavour has a hook for exactly this: a bean of type
`RequestHttpHeadersFilter` is applied to the headers of every request the gateway forwards, and a
`ResponseHttpHeadersFilter` bean to the headers of every answer it passes back.

```java
@Component
class EdgeMarker implements RequestHttpHeadersFilter {

    @Override
    public HttpHeaders apply(HttpHeaders headers, ServerRequest request) {
        HttpHeaders marked = new HttpHeaders();
        marked.putAll(headers);                 // the headers that come in are not changed
        marked.set("X-From-Edge", "yes");
        return marked;
    }
}
```

## 3 · A filter for every request: the logging filter

### Route filters and filters for everything

Topic 2's filters belong to a route. Some things must happen for every request: an id, a log line, a rate
limit, a security check. Writing them on every route is repetition that will be forgotten on the ninth
route, and it cannot cover the requests that match **no** route, which are often the interesting ones.

| | Filter on a route | Filter for everything |
|---|---|---|
| Sees | The requests that route took | Every request, including those no route takes |
| Declared | Under `filters:` of the route, or in Java on the route | Once, as a bean |
| Typical | Rewrite this path, add that header | Request id, logging, rate limiting, authentication |

### "Global filter" in each flavour

In the **WebFlux** flavour the answer is an interface, and this is what most material shows:

```java
// Server WebFlux only. This interface does not exist in the gateway of this course.
@Component
class TimingGlobalFilter implements GlobalFilter, Ordered {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        long started = System.nanoTime();
        return chain.filter(exchange)
                .doFinally(signal -> record(exchange, System.nanoTime() - started));
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
```

In the **servlet** flavour there is no `GlobalFilter`, because nothing new is needed. The gateway is a
Spring MVC application, and Spring MVC applications have had a filter for every request for twenty years:
the servlet `Filter`.

| What you want | In the servlet flavour |
|---|---|
| Something around every request: timing, logging, refusing | A servlet `Filter` bean, usually a `OncePerRequestFilter` |
| A header on every forwarded request, or off every answer | A `RequestHttpHeadersFilter` or `ResponseHttpHeadersFilter` bean (topic 2) |
| Something around the forwarding of some routes, written once | A `HandlerFilterFunction`, added to those routes in Java with `.filter(…)` |

A `HandlerFilterFunction` is the functional cousin of a servlet filter, on the request and response types
of Spring MVC's functional endpoints:

```java
static HandlerFilterFunction<ServerResponse, ServerResponse> refuseWithoutTenant() {
    return (request, next) -> request.headers().firstHeader("X-Tenant") == null
            ? ServerResponse.badRequest().build()        // do not forward
            : next.handle(request);                      // forward, and return the answer
}
```

### A servlet filter around the gateway: its order, and what it can see

```
 Tomcat
   └─ servlet filters, in order ─────────────────────────────────────────────┐
        1. request id filter        puts the id into the logging context     │  every request
        2. YOUR filter              before: nothing is decided yet           │
        ─────────────────────────────────────────────────────────────────────┤
        DispatcherServlet                                                    │
          └─ the gateway's routes: match, filters, load balancer, forward    │  only if a route matches
        ─────────────────────────────────────────────────────────────────────┤
        2. YOUR filter              after: the route and the target are known│
        1. request id filter        clears the logging context               │
```

Three facts make a servlet filter a good "global filter".

**It is outside the routing.** Before `chain.doFilter(…)` the gateway has decided nothing. After it
returns, everything has happened. So a logging filter does its work after the call, in a `finally` block,
so that a failed request is logged too.

**The gateway leaves notes.** While it handles a request, the servlet gateway stores what it decided as
request attributes, under names that are constants of `MvcUtils`:

| Attribute | Holds |
|---|---|
| `MvcUtils.GATEWAY_ROUTE_ID_ATTR` | The id of the route that took the request; absent if none did |
| `MvcUtils.GATEWAY_REQUEST_URL_ATTR` | The address the request was sent to, as a `URI`: after path rewriting, with the instance the load balancer chose |

**Order is a number.** Filters run in the order of `getOrder()`, lowest first on the way in and last on the
way out. A filter that wants the request id in its log line must be **inside** the filter that sets it: one
position later. And because a request stays on one thread, the logging context is still there after
`chain.doFilter` returns. In a reactive gateway that is not true without extra work.

A small servlet filter, to show the shape (it marks every answer as having passed the edge):

```java
@Component
class EdgeTimeFilter extends OncePerRequestFilter implements Ordered {

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        response.setHeader("X-Edge", "shopcentral");     // response headers: before the body is written
        chain.doFilter(request, response);                // everything else happens in here
    }
}
```

### What a gateway's log line should say

One line per request, written at the edge, answers the first three questions of any incident: did the
request arrive, where did it go, what came back.

| Part | Why |
|---|---|
| The request id | The key to every other log |
| Method and path as the client sent them | What was asked |
| The route's id, or "no route" | Which rule decided |
| The address it was really sent to | After rewriting and load balancing: which instance, which path |
| The status | What came back |
| The time | Slow service or slow gateway? Compare with the service's own line |

And what it should **not** say: bodies, the `Authorization` and `Cookie` headers, and query strings where
they can carry tokens or personal data. A gateway's log sees everything every client sends; it is the first
log an auditor asks about.

Give the lines a logger name of their own. Then they can be switched off, sent to another file or shipped
to another system by name, without touching the code.

## 4 · The same routes in Java, and when to prefer which

### A route is a `RouterFunction`

Spring MVC has two ways to map a request to code: annotated controllers, and **functional endpoints**,
where a `RouterFunction` pairs a `RequestPredicate` with a `HandlerFunction`. In the servlet gateway a
route **is** a functional endpoint whose handler forwards the request:

```
 RouterFunction  =  RequestPredicate      +  HandlerFunction
 a gateway route =  path(…).and(method(…)) +  http()            "forward it"
```

So the YAML of topic 1 is a notation; at start-up the gateway turns each entry into a `RouterFunction`.
Writing routes in Java means writing those functions yourself, as a bean.

### The Java DSL beside the configuration

```java
import static org.springframework.cloud.gateway.server.mvc.filter.AfterFilterFunctions.addResponseHeader;
import static org.springframework.cloud.gateway.server.mvc.filter.LoadBalancerFilterFunctions.lb;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;
import static org.springframework.cloud.gateway.server.mvc.predicate.GatewayRequestPredicates.method;
import static org.springframework.cloud.gateway.server.mvc.predicate.GatewayRequestPredicates.path;

@Configuration(proxyBeanMethods = false)
class ReviewRoutes {

    @Bean
    RouterFunction<ServerResponse> reviews() {
        return route("reviews")                                               // - id: reviews
                .route(path("/api/reviews/**").and(method(HttpMethod.GET)),   //   predicates: Path, Method
                        http())                                               //   forward
                .filter(lb("review-service"))                                 //   uri: lb://review-service
                .after(addResponseHeader("X-Edge", "yes"))                    //   filters: AddResponseHeader
                .build();
    }
}
```

| Configuration | Java | Class of the static method |
|---|---|---|
| `- id: reviews` | `route("reviews")` | `GatewayRouterFunctions` |
| `predicates: - Path=… - Method=…` | `.route(path(…).and(method(…)), http())` | `GatewayRequestPredicates`, `HandlerFunctions` |
| `uri: lb://review-service` | `.filter(lb("review-service"))` | `LoadBalancerFilterFunctions` |
| `uri: http://localhost:9000` | `.before(uri("http://localhost:9000"))` | `BeforeFilterFunctions` |
| `filters: - RewritePath=a, b` (acts on the request) | `.before(rewritePath("a", "b"))` | `BeforeFilterFunctions` |
| `filters: - AddResponseHeader=k, v` (acts on the answer) | `.after(addResponseHeader("k", "v"))` | `AfterFilterFunctions` |
| The order of the list | The order in which routes are joined with `.and(…)` | `RouterFunction` |

Things the Java form makes visible that the YAML hides:

- `lb://` **is a filter.** In configuration the scheme adds it for you. In Java you add `lb("name")`
  yourself, and a route without it and without `uri(…)` has nowhere to go.
- **Before, after and around are three methods.** `.before(…)` takes a function on the request, `.after(…)`
  one on request and response, `.filter(…)` a `HandlerFilterFunction` around the forwarding.
- **The names clash with Spring MVC's own.** `path` and `method` also exist in
  `org.springframework.web.servlet.function.RequestPredicates`. Import the gateway's; the IDE will offer
  both.

For comparison, the same route in the WebFlux flavour, which is what you will find in most tutorials:

```java
// Server WebFlux only.
@Bean
RouteLocator reviews(RouteLocatorBuilder builder) {
    return builder.routes()
            .route("reviews", r -> r.path("/api/reviews/**").and().method(HttpMethod.GET)
                    .filters(f -> f.addResponseHeader("X-Edge", "yes"))
                    .uri("lb://review-service"))
            .build();
}
```

### Combining predicates in code: and, or, negate

A `RequestPredicate` is an object with three combinators, which is more than the configuration offers:

```java
path("/api/reviews/**").and(method(HttpMethod.GET))             // both
header("X-Beta", "true").or(query("beta"))                       // either: not possible in YAML on one route
path("/api/reviews/**").and(header("X-Internal").negate())       // the first, and NOT the second
```

And a predicate can be any code: `request -> request.remoteAddress().isPresent()` is a valid
`RequestPredicate`. That is the door through which business logic enters a gateway, so use it with the
test from topic 1 in mind.

### Configuration or Java: how to choose

| | Routes in configuration | Routes in Java |
|---|---|---|
| Read by | Anybody, including people who do not read Java | Developers |
| Checked | At start-up: a wrong name stops the application | By the compiler, and at start-up |
| Can express | A list of names and arguments: and between predicates | Anything: `or`, `negate`, a loop over a list of services, a predicate that asks another bean |
| Changed by | A change to a file; with a config server, without a build | A build and a deployment |
| Risk | Order mistakes and typing mistakes in strings; silent when the prefix is wrong | Logic creeping into the edge |

Most teams keep the route table in configuration and write only their own filters in Java. That is what
ShopCentral does. Java routes earn their place when the table is computed (one route per tenant from a
list) or when a route needs a predicate that a list of names cannot say.

**Do not run both for the same paths.** Routes from configuration and `RouterFunction` beans are all
registered; two routes for one path are an ordering puzzle. Choose one source per route, or switch between
them with a profile.

## Interview questions

1. **What is an API gateway, and what problem does it solve?**
   One application between the clients and the services. Clients know one address; the gateway knows which
   service owns which path and finds an instance. It removes the clients' knowledge of how the system is
   cut, and gives cross-cutting concerns one place.

2. **Name five things that belong in a gateway and three that do not.**
   Belong: routing, TLS termination, authentication, CORS, rate limiting, request ids, access logging.
   Do not: business rules, authorisation about domain objects, joining data of several services, state.

3. **What does a gateway cost?**
   A network hop per request, a new single point of failure (so it runs as several stateless instances),
   and a shared file every team touches (so routes are kept coarse).

4. **Gateway, reverse proxy, load balancer, service mesh: the difference?**
   A load balancer spreads requests over instances of one service. A reverse proxy routes by host and path
   with static rules. A gateway is a programmable reverse proxy with the concerns of an API. A mesh handles
   calls between services, with a proxy beside each instance.

5. **What are route, predicate and filter in Spring Cloud Gateway?**
   A route is an id, a destination, predicates and filters. A predicate is a condition on the request; all
   predicates of a route must match. A filter changes the request before forwarding or the answer on the
   way back.

6. **Spring Cloud Gateway has two flavours. Which, and how do you choose?**
   Server WebFlux (reactive, Netty) and Server WebMVC (servlet, Tomcat). WebFlux for very many concurrent or
   long-lived connections and when the team writes reactive code; WebMVC when the system is servlet-based
   and shared servlet code (filters, error handling, MDC logging) should apply at the edge.

7. **A route from a tutorial under `spring.cloud.gateway.routes` does nothing in your project. Why?**
   That is the WebFlux flavour's prefix from before release train 2025.0. Now the prefixes are
   `spring.cloud.gateway.server.webflux.routes` and `spring.cloud.gateway.server.webmvc.routes`. An unknown
   prefix is ignored silently: no routes, every request a `404`.

8. **How do predicates combine?**
   Predicates of one route with and; several patterns in one `Path` with or. There is no or between
   different predicates in configuration; write two routes or use Java (`.or()`, `.negate()`).

9. **Give a use for a header predicate and for a query predicate.**
   Header: a canary, sending requests with a marker to a new version. Query: carving a search out of a
   listing path so that it can move to another service without changing the URL.

10. **What does `lb://catalog-service` mean?**
    Not an address. For every request the gateway asks the load balancer for an instance of the service
    registered under that name, from its local copy of the registry, round robin by default.

11. **The registry goes down. Does the gateway stop routing?**
    No. It routes with its local copy. It cannot learn about new instances, and dead ones stay in the copy.

12. **In which order are routes tried, and what follows from it?**
    Top to bottom; the first match wins. Specific routes go above general ones. A route below a more general
    one is never used and nothing reports it.

13. **What happens to a request no route matches?**
    Nothing is forwarded; the gateway answers `404` itself. So anything without a route, such as the
    services' Actuator endpoints, is not reachable from outside.

14. **A service is down. What should the gateway answer?**
    `503` when there is no instance or the connection is refused: nothing was sent. `504` when the request
    was sent and no answer came in time: it may have been carried out. Never `500`.

15. **Why must the gateway's read timeout be longer than the services' own?**
    If the gateway gives up while a service is still working legitimately, the client sees a failure and
    repeats a request that then runs twice.

16. **Which built-in filters do you know?**
    `AddRequestHeader`, `RemoveRequestHeader`, `AddResponseHeader`, `RemoveResponseHeader`, `RewritePath`,
    `StripPrefix`, `PrefixPath`, `SetPath`, `RedirectTo`, `SetStatus`, `RequestSize`, `CircuitBreaker`,
    `Retry`.

17. **Why is the replacement of `RewritePath` written `$\{name}` in YAML?**
    Spring treats `${name}` in configuration as a property placeholder. Without a property of that name it
    is left alone and works by luck; with one, the value is put into the path. The backslash prevents that.

18. **A service trusts the header `X-User-Id`. What must the gateway do?**
    Remove or overwrite any `X-User-Id` sent by a client, and set it itself after authentication. Otherwise
    a client can claim any identity.

19. **What is a global filter, and how do you write one?**
    A filter for every request rather than one route. In the WebFlux flavour: a bean that implements
    `GlobalFilter` and `Ordered`. In the servlet flavour that interface does not exist: a servlet `Filter`
    bean does the job, and `RequestHttpHeadersFilter` or `ResponseHttpHeadersFilter` beans for headers of
    every forwarded request or answer.

20. **How does a servlet filter in the gateway know which route took a request?**
    After `chain.doFilter` it reads the request attributes the gateway set: `MvcUtils.GATEWAY_ROUTE_ID_ATTR`
    and `MvcUtils.GATEWAY_REQUEST_URL_ATTR`.

21. **What should a gateway's access log contain, and what not?**
    Request id, method, path, route, the address it was sent to, status, time. Not bodies, credentials or
    query strings that can carry tokens.

22. **What is a route in the servlet gateway, technically?**
    A Spring MVC `RouterFunction`: a `RequestPredicate` and a `HandlerFunction` that forwards (`http()`).
    The YAML is turned into the same objects at start-up.

23. **Routes in configuration or in Java?**
    Configuration when the table is data: readable, reviewable, changeable without a build. Java when a
    route needs logic a list cannot express, or when the table is computed. Not both for the same paths.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

ShopCentral with one front door. Behind it everything is as you left it yesterday, and in front:

- A new application, `api-gateway`, on port 8080. A client that knows `http://localhost:8080` can use the
  whole API; which service owns a path is the gateway's knowledge.
- Eight routes, declared in the gateway's `application.yml`: four by path, and one each that also looks at
  the method, a header and a query parameter, plus one path the services do not have.
- No port of a service in that file. `lb://catalog-service` asks the registry, and a second instance of the
  catalogue gets every second request without a change at the edge.
- Filters: a public path rewritten to a service's own, a header added to answers, a header that must not
  come in from outside removed, and the request id made at the edge and passed on.
- One log line for every request through the gateway: which route took it, where it went, what came back,
  how long it took.
- The same eight routes written in Java, switched on with a profile, passing the same tests.
- A gateway that answers `503` in the error contract when a service is gone, not `500`.

The edge still lets anybody send any number of requests from any origin. CORS, rate limiting and a circuit
breaker at the gateway are the next session.

## Feature brief

**As** the team that runs ShopCentral, **we want** one gateway in front of the four services, **so that**
clients know one address, the services are reachable only through routes we declared, and every request
gets its id and one log line at the edge.

Acceptance criteria:

1. `./mvnw verify` is green with **326 tests, none skipped**: 17 in the starter, 19 in config-server, 8 in
   discovery-server, 109 in catalog-service, 27 in pricing-service, 22 in inventory-service, 88 in
   order-service, 36 in api-gateway.
2. Through `http://localhost:8080`, a product, the discount rules, a stock level and a checkout are answered
   by the service that owns them, visible in `X-Served-By`. With a second catalogue instance running, the
   product is answered by 8081 and 8091 in turn.
3. `GET /api/products?q=kurta` answers with `X-Gateway-Route: catalog-search`. The same request for a
   product with `X-Canary: true` is always answered by the second catalogue instance.
   `GET /api/supplier-feeds/northfield` is a `404` of the gateway.
4. A path without a route, and `/actuator/env` of any service, is a `404` in the error contract, from the
   gateway.
5. `GET /api/stock/KURTA-M` is answered by inventory-service, with `X-Gateway-Route: stock`.
6. A checkout with `X-Fail-At-Step: 3` is a `201` through the gateway and a `502` sent to order-service
   directly.
7. Every answer through the gateway has exactly one `X-Request-Id`. The id is the client's when it was
   usable and the gateway's otherwise, and searching the logs for it finds lines of the gateway and of every
   service the request passed.
8. `logs/api-gateway.log` has one `gateway.routes` line per request, with the route, the address the request
   was sent to, the status and the time; and none for `/actuator`.
9. With pricing-service stopped, `GET /api/pricing/discount-rules` is a `503` in the error contract that
   names the route.
10. Criteria 2 to 6 hold unchanged when the gateway runs with the profile `java-routes`.

How you work: a copy of the starter (or a branch), a green build after every lab, a commit after every lab if
you use Git.

## Before the session

**Stop the previous session's system first.** Run `./stop.sh` (Windows: `.\stop.cmd`) in the folder of the
session you worked in last. Its processes keep their ports otherwise, and the run script would report today's
services as up because the old ones answer its health check, while today's have failed with `Port … was
already in use`.

**You need** JDK 17 or newer, your IDE, Git on the command line, and a running Docker engine with the
`mysql:8.4` image, as installed with the course's [set-up guide](../../SETUP.md). Nothing new is installed
today.

**Open the starter.** Copy this session's `starter/` folder to a place of your own **inside your home
directory** (Colima and Rancher Desktop share only that with containers), and open the copy in your IDE as a
Maven project. The starter is yesterday's second session, finished, plus one new module that is not a
gateway yet.

**Start MySQL**, in the folder that holds `compose.yaml`:

```
docker compose up -d --wait
docker compose ps
```

```
NAME           IMAGE       …   STATUS                    PORTS
sbmc-mysql-1   mysql:8.4   …   Up 10 seconds (healthy)   127.0.0.1:3306->3306/tcp
```

**Run the first build.** The tests start a MySQL container of their own, so they need Docker but not the
Compose container. The first build of today downloads the gateway's libraries: do it before the session,
with a network. Expected, after about two and a half minutes once the libraries are there:

```
./mvnw verify                                    (Windows: .\mvnw.cmd verify)
```

```
[INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 109, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 88, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 36, Failures: 0, Errors: 0, Skipped: 34
[INFO] BUILD SUCCESS
```

The 34 skipped tests are today's work: six test classes of `api-gateway` carry
`@Disabled("enable in Lab N")`, and each lab's Verify removes one or two. As yesterday, run `./mvnw verify`
in a terminal where `CONFIG_PORT` is not set.

**The commands of the session.**

| | macOS, Linux | Windows (PowerShell) |
|---|---|---|
| Build and test everything | `./mvnw verify` | `.\mvnw.cmd verify` |
| Run one test class | `./mvnw test -pl api-gateway -am -Dtest=FiltersTest -Dsurefire.failIfNoSpecifiedTests=false` | `.\mvnw.cmd test -pl api-gateway -am "-Dtest=FiltersTest" "-Dsurefire.failIfNoSpecifiedTests=false"` |
| Start everything: config server, registry, four services, gateway | `./run.sh` | `.\run.cmd` |
| Start a second catalogue instance on port 8091 | `./second-catalog.sh` | `.\second-catalog.cmd` |
| Stop everything except MySQL | `./stop.sh` | `.\stop.cmd` |
| Search the gateway's log | `grep "gateway.routes" logs/api-gateway.log` | `findstr /C:"gateway.routes" logs\api-gateway.log` |
| Search every log for a request id | `grep -h edge-42 logs/*.log` | `findstr /C:"edge-42" logs\*.log` |

Running a test class from your IDE is equivalent and quicker. In PowerShell, put every `-D…` argument that
contains a dot or a comma in double quotes.

**How the system is run today.** Seven JVMs. `run.sh` / `run.cmd` work as yesterday (the config server
first, then the registry, then the rest) and start the gateway last. The two configuration folders, the
`config-repo` script with `--reset`, and the classroom's key are as you left them; today nothing in
`config-repo/` changes, so the script is not needed after the first start.

```
./run.sh                                         (Windows: .\run.cmd)
```

```
Starting MySQL on port 3306 ...
Made the configuration repository: …/local-config-repo
Starting config-server on port 8888 ...
config-server is up: http://localhost:8888/actuator/health
Starting discovery-server on port 8761 ...
discovery-server is up: http://localhost:8761/actuator/health
Starting catalog-service on port 8081 ...
Starting pricing-service on port 8082 ...
Starting inventory-service on port 8084 ...
Starting order-service on port 8083 ...
Starting api-gateway on port 8080 ...
catalog-service is up: http://localhost:8081/actuator/health
pricing-service is up: http://localhost:8082/actuator/health
inventory-service is up: http://localhost:8084/actuator/health
order-service is up: http://localhost:8083/actuator/health
api-gateway is up: http://localhost:8080/actuator/health
The shop: http://localhost:8080/api/products  (the gateway; give it ten seconds to learn where the services are)
```

**The gateway's loop: restart only the gateway.** Today every change is in one module. Do not stop seven
JVMs for it: stop the gateway, build its module, and call `run` again, which starts only what is not
running. On our machine the lines took about nine seconds; the second waits until the old gateway has really stopped, without it `run` finds it still running.

```
macOS, Linux:    kill $(cat .run/api-gateway.pid)
                 ./mvnw -q package -DskipTests -pl api-gateway -am
                 ./run.sh

Windows:         taskkill /FI "WINDOWTITLE eq sbmc-api-gateway*" /T /F
                 .\mvnw.cmd -q package -DskipTests -pl api-gateway -am
                 .\run.cmd
```

On Windows, if `taskkill` reports that no task was found (Windows Terminal gives the windows no title),
find the process with `jps -l` and end it with `taskkill /PID <the number beside api-gateway.jar> /F`.

**Or run the gateway by hand, in a terminal of its own**, which works the same on every machine and puts
its log in front of you. Stop the script's gateway once as above, then, from the project folder:

```
java -Xmx256m -jar api-gateway/target/api-gateway.jar
```

Ctrl+C stops it; build the module; start it again. Its log lines are then in that terminal and not in
`logs/api-gateway.log`, so search there. The by-hand way for the whole system is yesterday's:
`./mvnw -q package -DskipTests`, the `config-repo` script, then one `java -jar` per terminal, config server
and registry first, the gateway last.

**The Windows scripts have not been run on a Windows machine by the authors.** If `run.cmd`, `stop.cmd` or
`second-catalog.cmd` misbehaves on yours, use the by-hand way and tell the trainer what the script printed.

**Requests.** Every request of today is in `api-gateway/http/gateway.http`, in the order of the labs, and
in the folder *api-gateway* of the Postman collection. The guide also shows them as `curl` lines; `curl -i`
prints the answer's headers, which is where most of today's evidence is. In PowerShell type `curl.exe`, not
`curl`, and send the requests with a JSON body from the `.http` file or from Postman.

Two things in `postman/` are new:

| | What it is | Use it for |
|---|---|---|
| The collection variable `gatewayUrl` (`http://localhost:8080`) | The address every request of the folder *api-gateway* uses | Today's requests |
| A second environment, **ShopCentral through the gateway** | The same variables as *ShopCentral local*, but `catalogUrl`, `pricingUrl`, `orderUrl` and `inventoryUrl` all say `http://localhost:8080` | Running the folders of the earlier days **through the gateway**, unchanged |

Import both environment files and choose one in Postman's environment menu. With *ShopCentral local*, the
folder *catalog-service* talks to port 8081 as it always did. With *ShopCentral through the gateway*, the
same folder, without an edit, goes through port 8080. That is the proof that the gateway is a drop-in front
door: a client changes one address. The requests in those folders that ask a service's Actuator endpoints
fail with the second environment, with a `404`. That is intended: Actuator is not routed.

**Memory.** Each JVM is started with `-Xmx256m` (`JVM_ARGS` changes it). Seven JVMs, and for part of the
session an eighth, beside MySQL, the IDE and a browser are a lot for 8 GB. A light start that is enough for
every read in Labs 1, 3 and 4:

```
macOS, Linux:    START="config-server discovery-server catalog-service pricing-service api-gateway" ./run.sh
PowerShell:      $env:START="config-server discovery-server catalog-service pricing-service api-gateway"; .\run.cmd
```

The stock route and the checkouts of Lab 2 need inventory-service and order-service as well.

**Ports and other settings.** Every port can be set from the environment.

| Variable | Default | Read by |
|---|---|---|
| `GATEWAY_PORT` | 8080 | api-gateway, for its own port |
| `CATALOG2_PORT` | 8091 | `second-catalog`, and the gateway's canary route. Exported by `run`; set it yourself only to move it |
| `MYSQL_PORT` | 3306 | `compose.yaml` and the four services |
| `CONFIG_PORT` | 8888 | config-server, and everything else to find it |
| `DISCOVERY_PORT` | 8761 | discovery-server, and everything else to find it |
| `CATALOG_PORT`, `PRICING_PORT`, `ORDER_PORT`, `INVENTORY_PORT` | 8081, 8082, 8083, 8084 | each service, for its own port |
| `RUN_ARGS` | empty | the scripts: arguments for every process they start (Lab 4) |
| `START` | empty: everything | the scripts: the processes to start |
| `JVM_ARGS` | `-Xmx256m` | the scripts: options for every JVM they start |

```
macOS, Linux:    export GATEWAY_PORT=18080 MYSQL_PORT=13306
                 ./run.sh

PowerShell:      $env:GATEWAY_PORT=18080; $env:MYSQL_PORT=13306
                 .\run.cmd
```

Set them once per terminal window, in every terminal you use for running the system (the second catalogue
instance and a gateway started by hand read them too), and change `@host` at the top of
`api-gateway/http/gateway.http` and the `…Url` variables in Postman to match. The gateway needs no port of
a service: it asks the registry.

**What is already there.** So that the labs stay on today's subject, the starter has:

- The module `api-gateway`, with its line in the parent POM. Its `pom.xml` has
  `spring-cloud-starter-gateway-server-webmvc`, the Eureka client and the load balancer (for `lb://`), the
  config client, Actuator, and the course's own starter.
- `ApiGatewayApplication`, an application class with no gateway annotation: there is none.
- The first document of its `application.yml`: the config client's block, the port, and
  `shopcentral.served-by.enabled: false`, which switches off the starter's `X-Served-By` filter for the
  gateway. The answers of the services carry that header already, and it should keep telling you which
  **service instance** answered.
- `config-repo/api-gateway.yml`: the gateway's settings as an edge (two timeouts, and a readiness group
  without the database checks, because a gateway has no database).
- `GatewayProperties` and `filter/GatewayHttpClient`: the HTTP client the gateway forwards with, with a
  connect timeout of one second and a read timeout of fifteen.
- `filter/GatewayErrors`: what the gateway answers when a service gives no answer. Read it in Lab 1.
- `filter/RequestIdRelay`, `filter/GatewayLoggingFilter` and `routes/JavaRoutes` as skeletons that compile
  and do nothing yet.
- The tests' support: `testing/Services`, five WireMock servers that stand in for the services (and for
  the second catalogue instance), found through a discovery client that reads its instances from
  properties; and the annotation `@GatewayTest`. `./mvnw verify` needs no service running.
- The scripts, which know the gateway; `gateway.http`; the Postman files; `docs/gateway.md`.

**Finding your way.** The starter has `TODO(lab-x.y)` comments, x the lab and y the step. IntelliJ IDEA
lists them under *View → Tool Windows → TODO*; in VS Code search for `TODO(lab-`. Delete each comment when
its step is done.

**For the trainer: the clock.** Lab minutes include the few minutes of teaching from the study notes that
open each lab.

| Time | Block |
|---|---|
| 09:10 | Opening: four ports, one front door; the feature brief (5) |
| 09:15 | Lab 1 (30) |
| 09:45 | Lab 2 (25) |
| 10:10 | **Break.** Lab 2 is finished: the build is green and the system is running |
| 10:25 | Lab 3 (25) |
| 10:50 | Lab 4 (15) |
| 11:05 | Ship it and wrap-up (20) |
| 11:25 | End of the session |

The break comes 60 minutes into the session, after Lab 2. Leave the system running over the break. Lab 1
is the fullest lab: the two-flavours table of the study notes can be taught in the opening, and if the room
is behind at 09:40, do the stopped-service check of its Verify on the trainer's screen alone. In Lab 4 the
three private methods can be typed by the trainer while the room reads them beside the YAML; the lab's
point is the comparison.

## Lab 1 · Routes, declared in configuration: predicates on path, method, header and query, `lb://` URIs (30 min)

### Problem

Start the system (`./run.sh` or `.\run.cmd`) and ask the new front door for a product:

```
curl -i http://localhost:8080/api/products/cotton-kurta
```

```
HTTP/1.1 404
X-Request-Id: de89077b-7536-4779-a60d-0a6470372a12
Content-Type: application/problem+json

{"detail":"No static resource api/products/cotton-kurta.","instance":"/api/products/cotton-kurta","status":404,"title":"Not Found","type":"https://api.shopcentral.example/problems/not-found","requestId":"de89077b-7536-4779-a60d-0a6470372a12"}
```

The gateway runs, has a request id and the error contract (the course's starter is at work), and knows
nothing: the same request to port 8081 is a `200`. A client still needs four ports. The gateway needs to be
told which service owns which path, without being told where any service runs.

### Concept

A route is an id, a `uri` and predicates; all predicates of a route must match, and routes are tried from
top to bottom. `lb://name` asks the load balancer for an instance from the gateway's copy of the registry.
In this gateway the routes are under `spring.cloud.gateway.server.webmvc.routes`. Recap in
[Study notes §1 · The API gateway and its routes](#1--the-api-gateway-and-its-routes-predicates-lb-addresses-and-the-order-of-routes).

### Steps

Read first, five minutes. In `api-gateway/pom.xml`: the gateway starter ends in `-server-webmvc`, and the
Eureka client and the load balancer are there for `lb://`. `ApiGatewayApplication` has nothing you have not
seen. `api-gateway/src/main/resources/application.yml` has two documents: the first is what every service
has; the second is yours, and its first lines say `on-profile: "!java-routes"` (Lab 4 uses that). Open
`filter/GatewayErrors`: three cases without an answer, two status codes. The routes go into the gateway's
own `application.yml` and not into `config-repo/`: they belong to its code, because a route's filters are
classes of this module. The edge's settings (timeouts) are in `config-repo/api-gateway.yml`.

1. **`TODO(lab-1.1)` Four routes, by path.** In `api-gateway/src/main/resources/application.yml`, replace
   the line `routes: []` with this. `routes:` stays at the depth it has, under `webmvc:`.

   ```yaml
             routes:
               # Predicates on the PATH: several patterns, any of them.
               - id: catalog
                 uri: lb://catalog-service
                 predicates:
                   - Path=/api/stores/**, /api/categories/**, /api/products/**, /api/variants/**

               - id: pricing
                 uri: lb://pricing-service
                 predicates:
                   - Path=/api/pricing/**

               - id: inventory
                 uri: lb://inventory-service
                 predicates:
                   - Path=/api/inventory/**

               - id: order
                 uri: lb://order-service
                 predicates:
                   - Path=/api/orders/**, /api/order-events/**, /api/order-attempts/**, /api/carts/**, /api/diagnostics/**
   ```

   Type the first route, then copy it three times and change the id, the name and the paths. Count the
   ports in what you wrote: none.

2. **Restart the gateway** with the three lines of
   [the gateway's loop](#before-the-session), wait ten seconds for it to fetch the registry, and ask again:

   ```
   curl -i http://localhost:8080/api/products/cotton-kurta
   curl -i http://localhost:8080/api/pricing/discount-rules
   curl -i http://localhost:8080/api/inventory/stock/KURTA-M
   ```

   ```
   HTTP/1.1 200
   X-Request-Id: 0dca6f9e-fc60-4f81-b464-b3005bf7725d
   x-request-id: 0dca6f9e-fc60-4f81-b464-b3005bf7725d
   x-served-by: catalog-service:8081
   Content-Type: application/json

   {"key":"cotton-kurta","name":"Cotton Kurta", … }
   ```

   `x-served-by` is the service's own header, passed through (header names are not case-sensitive, and
   forwarded ones arrive in lower case). The request id is there twice: remember that for Lab 2.

3. **`TODO(lab-1.3)` A predicate on the method.** Supplier feeds may be sent in through the gateway, and
   nothing else may be done with them from outside. Add this route **above** the route `catalog` (above its
   comment line):

   ```yaml
               # A predicate on the METHOD: supplier feeds can be sent in, and nothing else. A GET here matches no
               # route and is a 404 at the gateway; catalog-service is never asked.
               - id: supplier-feed
                 uri: lb://catalog-service
                 predicates:
                   - Path=/api/supplier-feeds/**
                   - Method=POST

   ```

   Two predicates on one route: both must match.

4. **`TODO(lab-1.4)` A predicate on a query parameter.** A search is `GET /api/products?q=…`. Give it a
   route of its own, **above** `supplier-feed`:

   ```yaml
               # A predicate on a QUERY parameter: a search (GET /api/products?q=lamp) is a route of its own. It
               # goes to the catalogue today; the day a search service exists, only the uri changes.
               - id: catalog-search
                 uri: lb://catalog-service
                 predicates:
                   - Path=/api/products
                   - Method=GET
                   - Query=q
                 filters:
                   - AddResponseHeader=X-Gateway-Route, catalog-search

   ```

   It goes to the same service as `catalog`, so without help you could not see which route took a request.
   The line under `filters:` is that help: it puts the route's name on the answer. Filters are Lab 2; this
   one is here as a label.

5. **`TODO(lab-1.5)` A predicate on a header.** A tester who sends `X-Canary: true` should get the second
   catalogue instance, always. Add this route as the **first** of the list, directly under `routes:`:

   ```yaml
               # A predicate on a HEADER. A tester who sends X-Canary: true gets the second catalogue instance, by
               # its address: this is the one route that does not ask the registry.
               - id: catalog-canary
                 uri: http://localhost:${CATALOG2_PORT:8091}
                 predicates:
                   - Path=/api/products/**
                   - Header=X-Canary, true
                 filters:
                   - AddResponseHeader=X-Gateway-Route, catalog-canary

   ```

   The `uri` is a plain address, on purpose: `lb://` would choose between the two instances, and this route
   wants one of them. `${CATALOG2_PORT:8091}` is an ordinary Spring placeholder.

6. **`TODO(lab-1.6)` A path the services do not have.** The public API should say `/api/stock/{sku}`. Add
   this route **above** the route `inventory`:

   ```yaml
               # The public API says /api/stock/{sku}. inventory-service has no such path (Lab 2).
               - id: stock
                 uri: lb://inventory-service
                 predicates:
                   - Path=/api/stock/{sku}
                   - Method=GET

   ```

   Your list now reads, from the top: `catalog-canary`, `catalog-search`, `supplier-feed`, `catalog`,
   `pricing`, `stock`, `inventory`, `order`. The three specific catalogue routes are above the general one.

7. **Restart the gateway** (the loop again), and start the second catalogue instance in the same terminal:

   ```
   ./second-catalog.sh                              (Windows: .\second-catalog.cmd)
   ```

   ```
   Starting catalog-service-2 on port 8091 ...
   catalog-service-2 is up: http://localhost:8091/actuator/health
   ```

### Verify

**The tests.** Remove `@Disabled("enable in Lab 1")` and its import from two classes in
`api-gateway/src/test/java/com/shopcentral/gateway/`: `RoutesInConfigurationTest` and `NoAnswerTest`.

```
./mvnw test -pl api-gateway -am -Dtest=RoutesInConfigurationTest,NoAnswerTest -Dsurefire.failIfNoSpecifiedTests=false
```

(Windows: `.\mvnw.cmd test -pl api-gateway -am "-Dtest=RoutesInConfigurationTest,NoAnswerTest" "-Dsurefire.failIfNoSpecifiedTests=false"`)

```
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.935 s -- in com.shopcentral.gateway.NoAnswerTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.311 s -- in com.shopcentral.gateway.RoutesInConfigurationTest
[INFO] Tests run: 9, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

`RoutesInConfigurationTest` has no test method of its own. It runs the seven of `RoutesContract`; read
their names, they are the acceptance criteria of this lab. Lab 4 runs the same seven against other routes.

**The running system**, about ten seconds after the second catalogue instance came up. Each request is
also in `gateway.http`.

`lb://` **and two instances.** The same request six times:

```
curl -i http://localhost:8080/api/products/cotton-kurta
```

```
x-served-by: catalog-service:8091
x-served-by: catalog-service:8081
x-served-by: catalog-service:8091
x-served-by: catalog-service:8081
x-served-by: catalog-service:8091
x-served-by: catalog-service:8081
```

Nothing at the edge was changed for the second instance. The gateway's copy of the registry has it, and
the load balancer takes turns.

**The query predicate.** A search, and a listing that is not a search:

```
curl -i "http://localhost:8080/api/products?q=kurta"
curl -i "http://localhost:8080/api/products?page=0"
```

```
HTTP/1.1 200
x-served-by: catalog-service:8081
X-Gateway-Route: catalog-search
…
HTTP/1.1 200
x-served-by: catalog-service:8091
```

The second has no `X-Gateway-Route`: without `q` the route `catalog-search` does not match, and `catalog`
further down takes the request.

**The header predicate.** Three times with the header, once with another value:

```
curl -i -H "X-Canary: true" http://localhost:8080/api/products/cotton-kurta
curl -i -H "X-Canary: false" http://localhost:8080/api/products/cotton-kurta
```

```
x-served-by: catalog-service:8091          three times, never 8081
X-Gateway-Route: catalog-canary

x-served-by: catalog-service:8081          "false" does not match: the route catalog, either instance
```

**The method predicate.** A `GET` on the feed route:

```
curl -i http://localhost:8080/api/supplier-feeds/northfield
```

```
HTTP/1.1 404
X-Request-Id: b53ddbe5-bea1-4eae-96ee-2c2220fa7178
Content-Type: application/problem+json

{"detail":"No static resource api/supplier-feeds/northfield.","instance":"/api/supplier-feeds/northfield","status":404,"title":"Not Found","type":"https://api.shopcentral.example/problems/not-found","requestId":"b53ddbe5-bea1-4eae-96ee-2c2220fa7178"}
```

No `x-served-by`: no service was asked. The gateway answered. The `POST` of `gateway.http` ("A predicate on
the METHOD") is a `200` with `{"supplier":"northfield","received":1,"created":0,"updated":1,"unchanged":0,"rejected":[]}`.

**No route.**

```
curl -i http://localhost:8080/api/nothing-here
curl -i http://localhost:8080/actuator/env
```

Both are a `404` of the same shape, `"detail":"No static resource api/nothing-here."` and
`"detail":"No static resource actuator/env."`. The second matters: `http://localhost:8081/actuator/env`
shows the catalogue's whole environment, and from outside the gateway it does not exist.

**A service that is gone.** Stop pricing-service without telling anybody, ask, wait, ask again:

```
macOS, Linux:    kill $(cat .run/pricing-service.pid)
Windows:         jps -l          then          taskkill /PID <the number beside pricing-service.jar> /F

curl -i http://localhost:8080/api/pricing/discount-rules
```

```
HTTP/1.1 503
X-Request-Id: 6de7c098-a0c6-4529-b18c-487955677b76
Content-Type: application/problem+json
Connection: close

{"detail":"pricing could not be reached","instance":"/api/pricing/discount-rules","status":503,"title":"Service Unavailable","type":"https://api.shopcentral.example/problems/upstream-failure","requestId":"6de7c098-a0c6-4529-b18c-487955677b76","service":"pricing"}
```

In 0.02 seconds, and `"service"` is the route's id. Forty-five seconds later the answer is the same `503`,
for another reason, which the gateway's log shows:

```
grep "pricing" logs/api-gateway.log              (Windows: findstr /C:"pricing" logs\api-gateway.log)
```

```
… WARN … [6de7c098-…] c.s.shared.api.ApiExceptionHandler       : pricing failed: pricing could not be reached
… WARN … [b71ab8bc-…] o.s.c.l.core.RoundRobinLoadBalancer      : No servers available for service: pricing-service
… WARN … [b71ab8bc-…] c.s.shared.api.ApiExceptionHandler       : pricing failed: pricing could not be reached
```

The first time an instance was chosen and refused the connection. The second time the gateway's copy of
the registry had no instance left. Every other route kept working: `GET /api/stores/in` was a `200`
throughout. Start pricing-service again with `./run.sh` (`.\run.cmd`), which starts only what is missing.

### Watch out

- **The prefix.** The routes are under `spring.cloud.gateway.server.webmvc.routes`. Under
  `spring.cloud.gateway.routes`, which is what most material on the web shows, the application starts
  without a warning and has no routes: everything is the `404` of the Problem section.
- **Order is meaning.** Move `catalog` to the top and two tests fail,
  `aRequestWithTheCanaryHeaderGoesToTheSecondCatalogueInstance` and `aSearchIsARouteOfItsOwn`; the running
  system would show nothing but two missing headers. Specific routes above general ones.
- **A misspelt predicate stops the application**, and the message is not obvious. `Methd=POST` gives
  `Unable to find operation interface …RequestPredicate for methd with args {_genkey_0=POST}`. Look for the
  word after `for`.
- **A misspelt service name does not.** `lb://catalog-servce` starts fine. To the load balancer it is a
  service without instances, so the first request is a `503`, like the one for the stopped pricing-service.
- **YAML indentation.** `predicates:` and `filters:` are at the depth of `id:`, and their entries one step
  deeper. Most start-up failures of this lab are a line that slipped a step to the left or right.
- **`Path=/api/stores/**` also matches `/api/stores`** itself. You do not need a second pattern for the
  collection.
- **The canary route without a second instance** is a `503` for requests with `X-Canary: true`, and only
  for those.
- **The first ten seconds.** A gateway that has just started has an empty copy of the registry and answers
  `503` for every `lb://` route until the first fetch. That is what the last line of `run` warns about.
- **Why "No static resource"?** No route matched, the request fell through to the rest of Spring MVC, and
  the last thing Spring MVC tries is a static file. The wording is Spring's; the status and the shape are
  right.
- **The gateway has no test that walks its `.http` file.** The services have one, which checks that every
  request of their `.http` files has a controller method. The gateway has no controller methods: its routes
  are router functions. Its `.http` file is checked by sending it.
- **The gateway is in the registry too**, as `API-GATEWAY`. Nothing looks it up; it registers because it is
  a Eureka client like the others.

### Challenge

The feed route lets any `POST` under `/api/supplier-feeds/**` through. Suppliers send JSON. Add a third
predicate to `supplier-feed` so that only requests with a `Content-Type` header that starts with
`application/json` match, and prove it with one `curl` that is forwarded and one that is a `404`. Then
decide: is a `404` the right answer to a feed sent as XML, or should that request reach catalog-service and
get its `415 Unsupported Media Type`? What does your answer say about which rules belong at the edge?

### In the real world

The route table is the public API's table of contents, and teams treat it that way: it is reviewed by
whoever owns the API, every route has a test like the ones you enabled, and a change to it is deployed
like code. Routes stay coarse, one or two per service, so that a team adding an endpoint does not need the
gateway's team. Header and weight predicates carry real releases: a new version of a service gets the
requests of the testers first, then two percent of everybody's, and the gateway is where the dial is. In a
Kubernetes cluster the `lb://` part is often done by the platform (a route points at a service name the
cluster resolves), and the registry of this course is not needed; predicates and filters stay the same.

## Lab 2 · Filters: path rewriting, headers and request ids (25 min)

### Problem

Three things are wrong with the gateway of Lab 1, and you have seen two of them.

```
curl -i http://localhost:8080/api/stock/KURTA-M
```

```
HTTP/1.1 404
X-Request-Id: cc098e98-cc27-4f08-a66e-d7e6756a59ff
x-request-id: cc098e98-cc27-4f08-a66e-d7e6756a59ff
x-served-by: inventory-service:8084
Content-Type: application/problem+json

{"detail":"No static resource api/stock/KURTA-M.","instance":"/api/stock/KURTA-M", … }
```

The route `stock` matched, and this `404` is inventory-service's (`x-served-by` says so): it was asked for
`/api/stock/KURTA-M` and has no such path. The request id is in the answer twice. And the third: send the
checkout "A filter that removes a request header" of `gateway.http`, which carries `X-Fail-At-Step: 3`,
order-service's teaching aid from Day 4. Through the gateway of Lab 1 it is a `502`: anybody outside can
tell a checkout to fail.

### Concept

A filter belongs to a route and changes the request before it is forwarded or the answer on the way back:
`RewritePath`, `AddResponseHeader`, `RemoveRequestHeader`. What must happen to the headers of every
forwarded request is a `RequestHttpHeadersFilter` bean, and `ResponseHttpHeadersFilter` for every answer.
The edge is where a request gets its id. Recap in
[Study notes §2 · Filters](#2--filters-path-rewriting-headers-and-request-ids).

### Steps

1. **`TODO(lab-2.1)` Rewrite the path.** In `application.yml`, give the route `stock` two filters. The whole
   route, with a comment that now tells the truth:

   ```yaml
               # A filter that REWRITES THE PATH: the public API says /api/stock/{sku}, the service says
               # /api/inventory/stock/{sku}. The client never learns the service's own path. ($\{sku}: the
               # backslash keeps Spring from reading ${sku} as a property placeholder.)
               - id: stock
                 uri: lb://inventory-service
                 predicates:
                   - Path=/api/stock/{sku}
                   - Method=GET
                 filters:
                   - RewritePath=/api/stock/(?<sku>.*), /api/inventory/stock/$\{sku}
                   - AddResponseHeader=X-Gateway-Route, stock

   ```

   Type `$\{sku}` exactly: dollar, backslash, brace.

2. **`TODO(lab-2.2)` Take a header off.** The route `order` is the last of the file. Put a comment above
   its `- id: order` line and two lines at its end:

   ```yaml
               # A filter on a request HEADER: X-Fail-At-Step is order-service's teaching aid. The edge takes it
               # off: nobody outside may tell a checkout to fail.
               - id: order
                 uri: lb://order-service
                 predicates:
                   - Path=/api/orders/**, /api/order-events/**, /api/order-attempts/**, /api/carts/**, /api/diagnostics/**
                 filters:
                   - RemoveRequestHeader=X-Fail-At-Step
   ```

3. **Let a test say what is still missing.** Remove `@Disabled("enable in Lab 2")` and its import from
   `FiltersTest` and run it:

   ```
   ./mvnw test -pl api-gateway -am -Dtest=FiltersTest -Dsurefire.failIfNoSpecifiedTests=false
   ```

   ```
   [ERROR] Tests run: 6, Failures: 2, Errors: 0, Skipped: 0
   [ERROR]   FiltersTest>FiltersContract.anUnusableIdIsReplacedAndTheServiceGetsTheReplacement:99
   Expecting actual:
     ["not an id!"]
   to contain exactly (and in same order):
     ["636aaded-b2a8-46dd-bb6a-eaa49fb70cbc"]
   [ERROR]   FiltersTest>FiltersContract.theClientsRequestIdIsAnsweredAndForwarded:72
   Expecting actual:
     ["edge-42", "edge-42"]
   to contain exactly (and in same order):
     ["edge-42"]
   ```

   (Output shortened.) Four tests pass: your three filter lines work. The two failures are the request id.
   In the first, the
   client sent `not an id!`; the gateway answered with a new id and logged under it, and the service still
   got `not an id!`. In the second, the client got its id twice. Neither can be repaired with a line under
   `filters:` on one route: they concern every route.

4. **`TODO(lab-2.4)` The edge's id on every forwarded request.** Open
   `api-gateway/src/main/java/com/shopcentral/gateway/filter/RequestIdRelay.java`. Replace the first TODO
   comment, above the class, with the annotation:

   ```java
   @Component
   ```

   and the body of `apply`, the TODO comment and its `return headers;`, with:

   ```java
           String requestId = MDC.get(RequestIdFilter.MDC_KEY);
           if (requestId == null) {
               return headers;
           }
           HttpHeaders relayed = new HttpHeaders();
           relayed.putAll(headers);
           relayed.set(header, requestId);
           return relayed;
   ```

   The starter's `RequestIdFilter` ran before the gateway did, and put the id it decided on into the
   logging context. This filter reads it from there and **sets** it, replacing whatever the client sent.
   The imports are already in the file.

5. **`TODO(lab-2.5)` One id on the way back.** In the same file, the inner class `Answer`. Replace its TODO
   comment above the class with

   ```java
       @Component
   ```

   and the body of its `apply` with:

   ```java
               if (headers.getFirst(header) == null) {
                   return headers;
               }
               HttpHeaders withoutIt = new HttpHeaders();
               withoutIt.putAll(headers);
               withoutIt.remove(header);
               return withoutIt;
   ```

   The service's copy of the header is dropped; the gateway's own is already on the answer.

6. **Restart the gateway** with [the gateway's loop](#before-the-session).

### Verify

**The test** of step 3 again:

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 2.345 s -- in com.shopcentral.gateway.FiltersTest
[INFO] BUILD SUCCESS
```

**The rewritten path.**

```
curl -i http://localhost:8080/api/stock/KURTA-M
```

```
HTTP/1.1 200
X-Request-Id: ed92491c-a6eb-428a-a43b-5fc793557d87
x-served-by: inventory-service:8084
X-Gateway-Route: stock
Content-Type: application/json

{"sku":"KURTA-M","onHand":40,"reserved":3,"available":37}
```

One `X-Request-Id`. The service's own path, `http://localhost:8080/api/inventory/stock/KURTA-M`, still
works and has no `X-Gateway-Route`: the header is the filter of one route. (Your `reserved` depends on how
many orders you placed.)

**The fault header, through the gateway and around it.** The request "A filter that removes a request
header" of `gateway.http`, or:

```
curl -i -X POST -H "Content-Type: application/json" -H "X-Request-Id: edge-42" -H "X-Fail-At-Step: 3" -d '{"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "PAN-26", "quantity": 1}]}' http://localhost:8080/api/orders
```

```
HTTP/1.1 201
X-Request-Id: edge-42
location: /api/orders/SC-1002
x-served-by: order-service:8083
Content-Type: application/json

{"orderNumber":"SC-1002","storeKey":"in","email":"asha@example.com", … "status":"PLACED"}
```

The same request straight to order-service, with port 8083 in the place of 8080 and `edge-43` as the id:

```
HTTP/1.1 502
X-Request-Id: edge-43
X-Served-By: order-service:8083
Content-Type: application/problem+json

{"detail":"Injected failure at step 3 (pricing)","instance":"/api/orders","status":502,"title":"Bad Gateway","type":"https://api.shopcentral.example/problems/upstream-failure","requestId":"edge-43","service":"pricing"}
```

The switch still works inside, for you. It does not work from outside, as long as outside means port 8080.

**The request id, in every log.**

```
grep -h edge-42 logs/*.log                       (Windows: findstr /C:"edge-42" logs\*.log)
```

```
… [api-gateway]       … [edge-42] http.requests  : POST /api/orders -> 201 (4080 ms)
… [catalog-service]   … [edge-42] http.requests  : GET /api/stores/in -> 200 (1344 ms)
… [catalog-service]   … [edge-42] http.requests  : GET /api/variants/PAN-26 -> 200 (42 ms)
… [pricing-service]   … [edge-42] http.requests  : POST /api/pricing/quotes -> 200 (537 ms)
… [order-service]     … [edge-42] c.s.o.checkout.application.CheckoutFlow  : checkout 65f97d45-… step 1/4 catalog: store in and 1 SKU(s) are known and on sale
… [order-service]     … [edge-42] c.s.o.checkout.application.CheckoutFlow  : checkout 65f97d45-… step 3/4 pricing: 249900 INR to pay
… [order-service]     … [edge-42] http.requests  : POST /api/orders -> 201 (4036 ms)
… [inventory-service] … [edge-42] http.requests  : POST /api/inventory/reservations -> 201 (259 ms)
```

Fourteen lines in our run, from five applications; these are eight of them. (The four seconds are a first
request after a start: order-service's retry of Day 5 is among the lines we left out.)

**An id that is not usable.**

```
curl -i -H "X-Request-Id: not an id!" http://localhost:8080/api/stores/in
```

```
HTTP/1.1 200
X-Request-Id: d1725b21-f198-4f84-be32-94fa08daca58
x-served-by: catalog-service:8091
```

Search the logs for `d1725b21` (your id): the gateway's line and the catalogue's line carry the same one.

### Watch out

- **`${sku}` without the backslash works, until it does not.** Spring reads it as a property placeholder,
  finds no property named `sku`, and leaves the text alone, so the route works and the tests pass. Then
  somebody has `sku` in the environment. We ran `FiltersTest` with an environment variable `sku=BROKEN`:
  the application started, and the log line of Lab 3 read
  `GET /api/stock/KURTA-M -> route stock -> http://localhost:51070/api/inventory/stock/BROKEN -> 200`.
  Write `$\{sku}`.
- **The path variable and the group are two things.** `{sku}` in `Path=` decides whether the route
  matches. `(?<sku>.*)` in `RewritePath=` is the filter's own regular expression. Renaming one does not
  rename the other.
- **A comma separates the arguments** of a filter in the shortcut notation. A regular expression with a
  comma in it (`{2,5}`) is cut in two there.
- **`RemoveRequestHeader` on one route protects one route.** `X-Fail-At-Step` is only honoured by
  order-service, so that is enough here. A header that several services trust has to be removed on every
  route, which is what a `RequestHttpHeadersFilter` is for.
- **Return a copy.** The `HttpHeaders` that come into `apply` belong to the gateway. Both filters build new
  ones; a filter that changes its argument can fail with `UnsupportedOperationException`, or worse, work
  today.
- **Without `@Component`** the class compiles, the application starts, and nothing happens. `FiltersTest`
  is how you would notice.
- **`Content-Type` gains a charset.** The gateway forwards `application/json` as
  `application/json;charset=UTF-8`. A test or a service that compares the header exactly notices.
- **The gateway's own `X-Served-By` is switched off** (`shopcentral.served-by.enabled: false`, in the first
  document of `application.yml`). Without that line every answer would carry the header twice, the
  gateway's and the service's, the same problem as the request id.

### Challenge

The public API should also offer prices as `GET /api/prices/{sku}`, for the service's
`GET /api/pricing/prices/{sku}?currency=INR`. Write the route with a `RewritePath`. Does the query string
survive the rewriting? Does the new route need to be above or below `pricing`, and why does it not matter
here? Then make the public path nicer still, `/api/prices/{sku}` without `?currency=`, with a second filter
from the table in the study notes that adds the parameter. Who should decide the default currency: the
edge or pricing-service?

### In the real world

Path rewriting is how an API survives its own history: `/v1/…` keeps working while the service behind it
has been split in three. It is also how a gateway becomes unreadable, when every route has four filters and
nobody remembers why; a rewritten path deserves a comment and a test. Header rules at the edge are a
security boundary and are reviewed as one. The usual list: strip every internal header from incoming
requests, set the identity headers after authentication, strip what reveals the technology from answers.
And the request id you set here is, in most production systems, a trace id of OpenTelemetry in the header
`traceparent`: the same idea with a standard format, and the edge is where the trace starts.

## Lab 3 · A custom global logging filter (25 min)

### Problem

Look at what the gateway logged for the checkout of Lab 2:

```
… [api-gateway] … [edge-42] http.requests  : POST /api/orders -> 201 (4080 ms)
```

That is the starter's line, the one every service writes. For a service it is enough. For a gateway it
leaves out everything a gateway adds: which route took the request, what the path was rewritten to, and
which of two instances got it. Four seconds: this line cannot tell you where to look next.

### Concept

"A global filter" is a filter for every request and not for one route. In the servlet gateway it is a
servlet `Filter`: it wraps the whole request, and after `chain.doFilter` it reads the route's id and the
target address from the request attributes the gateway left (`MvcUtils.GATEWAY_ROUTE_ID_ATTR`,
`MvcUtils.GATEWAY_REQUEST_URL_ATTR`). Its order puts it just inside the request-id filter. The interface
`GlobalFilter` of most tutorials belongs to the WebFlux flavour. Recap in
[Study notes §3 · A filter for every request](#3--a-filter-for-every-request-the-logging-filter).

### Steps

Open `api-gateway/src/main/java/com/shopcentral/gateway/filter/GatewayLoggingFilter.java`. It is a
`OncePerRequestFilter` that does nothing, with a logger named `gateway.routes` and a helper, `sentTo`,
which you will use and should read: for a route with a plain address the gateway notes only the address,
and the helper adds the path.

1. **`TODO(lab-3.1)` A bean, with an order.** Replace the TODO comment and the class line with:

   ```java
   @Component
   public class GatewayLoggingFilter extends OncePerRequestFilter implements Ordered {
   ```

   and add, under the `log` field:

   ```java
       @Override
       public int getOrder() {
           return RequestIdFilter.ORDER + 1;
       }
   ```

   One later than the request-id filter: that filter has put the id into the logging context when yours
   starts, and has not removed it yet when yours writes its line.

2. **`TODO(lab-3.2)` Not Actuator.** Replace the TODO comment with:

   ```java
       /** Actuator is not routed; a health check every second would drown the lines that matter. */
       @Override
       protected boolean shouldNotFilter(HttpServletRequest request) {
           return request.getRequestURI().startsWith("/actuator");
       }
   ```

3. **`TODO(lab-3.3)` The line.** Replace the body of `doFilterInternal`, the TODO comment and its
   `chain.doFilter(request, response);`, with:

   ```java
           long started = System.nanoTime();
           try {
               chain.doFilter(request, response);
           } finally {
               long millis = (System.nanoTime() - started) / 1_000_000;
               Object route = request.getAttribute(MvcUtils.GATEWAY_ROUTE_ID_ATTR);
               Object target = request.getAttribute(MvcUtils.GATEWAY_REQUEST_URL_ATTR);
               String query = request.getQueryString() == null ? "" : "?" + request.getQueryString();
               if (route == null) {
                   log.info("{} {}{} -> no route -> {} ({} ms)", request.getMethod(), request.getRequestURI(), query,
                           response.getStatus(), millis);
               } else {
                   log.info("{} {}{} -> route {} -> {} -> {} ({} ms)", request.getMethod(), request.getRequestURI(),
                           query, route, sentTo(target, request, query), response.getStatus(), millis);
               }
           }
   ```

   Everything interesting is after `chain.doFilter`: before it the gateway has decided nothing. The
   `finally` writes the line for a request that ended in an exception as well.

4. **Restart the gateway** with [the gateway's loop](#before-the-session).

### Verify

**The test.** Remove `@Disabled("enable in Lab 3")` and its import from `GatewayLoggingFilterTest`:

```
./mvnw test -pl api-gateway -am -Dtest=GatewayLoggingFilterTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 2.587 s -- in com.shopcentral.gateway.GatewayLoggingFilterTest
[INFO] BUILD SUCCESS
```

Read the five names: every forwarded request is one line; the line shows where the request really went; a
route to a plain address is logged with its path; a request no route took is logged too; Actuator is not.

**The running system.** Send, from `gateway.http` or with `curl`: the checkout with `X-Request-Id: edge-44`,
the stock request, the search, the product with `X-Canary: true`, the product twice without it, the `GET`
on the feed route, `/api/nothing-here`, and `/actuator/health`. Then:

```
grep "gateway.routes" logs/api-gateway.log       (Windows: findstr /C:"gateway.routes" logs\api-gateway.log)
```

```
… [edge-44]      gateway.routes : POST /api/orders -> route order -> http://localhost:8083/api/orders -> 201 (348 ms)
… [d352559b-…]   gateway.routes : GET /api/stock/KURTA-M -> route stock -> http://localhost:8084/api/inventory/stock/KURTA-M -> 200 (28 ms)
… [df855715-…]   gateway.routes : GET /api/products?q=kurta -> route catalog-search -> http://localhost:8091/api/products?q=kurta -> 200 (939 ms)
… [6199b47d-…]   gateway.routes : GET /api/products/cotton-kurta -> route catalog-canary -> http://localhost:8091/api/products/cotton-kurta -> 200 (25 ms)
… [a9cc2be0-…]   gateway.routes : GET /api/products/cotton-kurta -> route catalog -> http://localhost:8081/api/products/cotton-kurta -> 200 (30 ms)
… [9923d7f9-…]   gateway.routes : GET /api/products/cotton-kurta -> route catalog -> http://localhost:8091/api/products/cotton-kurta -> 200 (15 ms)
… [5bd030cf-…]   gateway.routes : GET /api/supplier-feeds/northfield -> no route -> 404 (5 ms)
… [7118a4fb-…]   gateway.routes : GET /api/nothing-here -> no route -> 404 (1 ms)
```

Nine requests, eight lines: none for `/actuator/health`. Read them as a story. Line 2 shows the rewritten
path. Lines 5 and 6 show the load balancer taking turns, and line 4 the canary ignoring it. Lines 7 and 8
are requests the gateway refused by having no route; a route filter could never have logged them. And every
line starts with the request id, which is the search term for the services' logs:

```
grep -c edge-44 logs/*.log
```

```
logs/api-gateway.log:2
logs/catalog-service-2.log:1
logs/catalog-service.log:1
logs/config-server.log:0
logs/discovery-server.log:0
logs/inventory-service.log:2
logs/order-service.log:6
logs/pricing-service.log:1
```

(On Windows, `findstr /C:"edge-44" logs\*.log` prints the lines; count them by file name.) The gateway has
two: yours, and the starter's `http.requests` line with the same 348 ms.

### Watch out

- **The order number decides whether the id is in the line.** With `Ordered.HIGHEST_PRECEDENCE` your filter
  would run outside the request-id filter: the line would be written after the id has been removed from the
  logging context, and would show `[]`.
- **Read the attributes after `chain.doFilter`.** Before it they are not set, and the line would say
  `no route` for every request.
- **A filter on a route cannot do this.** It would have to be written on eight routes, and the two
  `no route` lines would not exist.
- **`@Component` on a `Filter` is all the registration there is.** Spring Boot registers every `Filter`
  bean for every path; `Ordered` gives it its place.
- **The query string is in the line.** Good in a classroom. In production a query string can carry a token
  or an e-mail address; decide per system whether it may be logged.
- **A failed request has a line too.** Stop pricing-service again and ask for the discount rules: the
  error contract has written the `503` by the time the `finally` runs, and the line reads
  `GET /api/pricing/discount-rules -> route pricing -> … -> 503`.
- **The time is the gateway's whole time**, including the service's. Subtract the service's own
  `http.requests` time to see what the edge cost.
- **The test reads the console.** `GatewayLoggingFilterTest` captures what the application prints. If you
  changed the wording of the line, the test tells you, and so would everybody who searches the logs with a
  saved query.

### Challenge

A line per request is a lot at INFO for a busy gateway, and the lines somebody needs at three in the
morning are few. Change the filter so that an answer with a status of 500 or more, or one that took longer
than a second, is logged at WARN, and everything else at DEBUG. Then switch the DEBUG lines on **without a
restart**, with a request to the gateway's own `/actuator/loggers/gateway.routes` (Day 3). Which of the
five tests has to change, and how do you keep it meaningful?

### In the real world

Every gateway has this line under some name; it is called the access log. In production it is written as
structured JSON, shipped to a log platform, and joined there with the services' lines by the request or
trace id. The same data usually exists twice more: as metrics (requests and latency per route and status)
and as a span in a trace. Teams alert on the metrics, find the request in the trace, and read the logs
last. What you built by hand is what OpenTelemetry's instrumentation and Micrometer give a Spring
application; knowing where the route id and the target address come from is what lets you add them there
when they are missing. In a WebFlux gateway the same class is a `GlobalFilter` with `doFinally`, and
getting the request id into its line is a subject of its own.

## Lab 4 · The same routes in Java, and when to prefer which (15 min)

### Problem

The YAML of Lab 1 could say "this path **and** that header". It cannot say "this header **or** that query
parameter", it cannot loop over a list of services, and a misspelt name in it is found when the application
starts and not when it is compiled. Tutorials for the other flavour show routes in Java (`RouteLocator`,
`RouteLocatorBuilder`) and it is not obvious what the same thing looks like here. You should be able to
read and write both, and say which you would choose.

### Concept

A route in the servlet gateway is a Spring MVC `RouterFunction`: `route("id")`, then
`.route(predicate, http())`, then `.filter(lb("name"))` for `lb://`, `.before(…)` for filters on the request
and `.after(…)` for filters on the answer. Predicates combine with `.and()`, `.or()` and `.negate()`. The
YAML and the Java are two notations for the same objects. Recap in
[Study notes §4 · The same routes in Java](#4--the-same-routes-in-java-and-when-to-prefer-which).

### Steps

Open `api-gateway/src/main/java/com/shopcentral/gateway/routes/JavaRoutes.java` beside `application.yml`.
The class is only active with the profile `java-routes`, and the routes' document in `application.yml` is
left out with that profile: one source of routes at a time. Five of the eight routes are written. Read
`pricing` beside its YAML, and `supplierFeed()` for a predicate with `.and(…)`. The static imports you
need are at the top of the file.

1. **`TODO(lab-4.1)` The search: three predicates.** Replace the TODO comment with:

   ```java
       /** A predicate on the method and on a query parameter. */
       private static RouterFunction<ServerResponse> catalogSearch() {
           return route("catalog-search")
                   .route(path("/api/products").and(method(HttpMethod.GET)).and(query("q")), http())
                   .filter(lb("catalog-service"))
                   .after(addResponseHeader("X-Gateway-Route", "catalog-search"))
                   .build();
       }
   ```

2. **`TODO(lab-4.2)` The canary: a header, and an address.** Replace the TODO comment with:

   ```java
       /** A predicate on a header; an address in the place of a service name. */
       private static RouterFunction<ServerResponse> catalogCanary(int port) {
           return route("catalog-canary")
                   .route(path("/api/products/**").and(header("X-Canary", "true")), http())
                   .before(uri("http://localhost:" + port))
                   .after(addResponseHeader("X-Gateway-Route", "catalog-canary"))
                   .build();
       }
   ```

   No `lb(…)`: `uri(…)` is the Java form of a plain address in `uri:`.

3. **`TODO(lab-4.3)` The stock route: rewriting.** Replace the TODO comment at the end of the class with:

   ```java
       /** A filter that rewrites the path: /api/stock/{sku} outside, /api/inventory/stock/{sku} inside. */
       private static RouterFunction<ServerResponse> stock() {
           return route("stock")
                   .route(path("/api/stock/{sku}").and(method(HttpMethod.GET)), http())
                   .before(rewritePath("/api/stock/(?<sku>.*)", "/api/inventory/stock/${sku}"))
                   .filter(lb("inventory-service"))
                   .after(addResponseHeader("X-Gateway-Route", "stock"))
                   .build();
       }
   ```

   A plain `${sku}`: this is a Java string, and nobody looks for placeholders in it.

4. **`TODO(lab-4.4)` The order of the routes.** In `shopRoutes`, replace the TODO comment and the line
   `return supplierFeed()` with:

   ```java
           return catalogCanary(secondCatalogPort)
                   .and(catalogSearch())
                   .and(supplierFeed())
   ```

   and put the stock route in front of the route `inventory`, as one new line above `.and(route("inventory")`:

   ```java
                   .and(stock())
   ```

   `.and(…)` joins router functions in order: the first that matches takes the request, as in the YAML.

5. **`TODO(lab-4.5)` The order route's filter.** In the route `order`, replace the TODO comment with:

   ```java
                           .before(removeRequestHeader("X-Fail-At-Step"))
   ```

6. **Restart the gateway with the profile.** Stop it and build as in the loop; start it with one argument
   more:

   ```
   macOS, Linux:    kill $(cat .run/api-gateway.pid)
                    ./mvnw -q package -DskipTests -pl api-gateway -am
                    RUN_ARGS=--spring.profiles.active=java-routes ./run.sh

   PowerShell:      taskkill /FI "WINDOWTITLE eq sbmc-api-gateway*" /T /F
                    .\mvnw.cmd -q package -DskipTests -pl api-gateway -am
                    $env:RUN_ARGS="--spring.profiles.active=java-routes"; .\run.cmd
                    Remove-Item Env:RUN_ARGS

   by hand:         java -Xmx256m -jar api-gateway/target/api-gateway.jar --spring.profiles.active=java-routes
   ```

   Only the gateway is started, so only the gateway gets the argument.

### Verify

**The tests.** Remove `@Disabled("enable in Lab 4")` and its import from `RoutesInJavaTest` and
`FiltersInJavaTest`:

```
./mvnw test -pl api-gateway -am -Dtest=RoutesInJavaTest,FiltersInJavaTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 2.343 s -- in com.shopcentral.gateway.FiltersInJavaTest
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.182 s -- in com.shopcentral.gateway.RoutesInJavaTest
[INFO] Tests run: 14, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

These are the seven route tests of Lab 1 and the six filter tests of Lab 2 again, the same methods, run
against a gateway started with the profile. The eighth test of `RoutesInJavaTest` checks that with the
profile no route comes from the configuration. Two notations, one behaviour, and a test that says so.

**The running system.** The gateway's log names the profile:

```
grep "profile" logs/api-gateway.log              (Windows: findstr /C:"profile" logs\api-gateway.log)
```

```
… c.s.gateway.ApiGatewayApplication        : The following 1 profile is active: "java-routes"
```

Send the requests of Labs 1 to 3 again and read the log:

```
… gateway.routes : GET /api/products/cotton-kurta -> route catalog -> http://localhost:8091/api/products/cotton-kurta -> 200 (216 ms)
… gateway.routes : GET /api/products?q=kurta -> route catalog-search -> http://localhost:8081/api/products?q=kurta -> 200 (546 ms)
… gateway.routes : GET /api/products/cotton-kurta -> route catalog-canary -> http://localhost:8091/api/products/cotton-kurta -> 200 (39 ms)
… gateway.routes : GET /api/stock/KURTA-M -> route stock -> http://localhost:8084/api/inventory/stock/KURTA-M -> 200 (250 ms)
… gateway.routes : GET /api/supplier-feeds/northfield -> no route -> 404 (6 ms)
… gateway.routes : GET /api/nothing-here -> no route -> 404 (1 ms)
… [edge-45] gateway.routes : POST /api/orders -> route order -> http://localhost:8083/api/orders -> 201 (122 ms)
… gateway.routes : GET /api/stores/in -> route catalog -> http://localhost:8091/api/stores/in -> 200 (8 ms)
```

The same routes, the same targets, and the checkout with `X-Fail-At-Step: 3` is a `201` again. The answers
carry `X-Gateway-Route: catalog-search`, `catalog-canary` and `stock` as before. Your logging filter and
`RequestIdRelay` did not change and did not need to: neither belongs to a route.

**Put it back.** The session ends with the routes of the configuration. Stop the gateway and start it
without the argument: the loop of [Before the session](#before-the-session), in a terminal where `RUN_ARGS`
is not set. The log's profile line then reads `No active profile set, falling back to 1 default profile: "default"`.

### Watch out

- **Two `path`s, two `method`s.** Spring MVC's own `RequestPredicates` has methods of the same names. The
  file imports the gateway's (`GatewayRequestPredicates`); if you let the IDE add an import, check which
  one it chose.
- **`lb(…)` is not decoration.** In YAML the scheme `lb://` adds the load balancer for you. In Java the
  route says it itself, with `.filter(lb("name"))`, or names an address with `.before(uri(…))`. `http()`
  only forwards; something has to say where to.
- **`.before(…)`, `.after(…)` and `.filter(…)` are not interchangeable.** `rewritePath` and
  `removeRequestHeader` come from `BeforeFilterFunctions`, `addResponseHeader` from `AfterFilterFunctions`,
  `lb` from `LoadBalancerFilterFunctions`. The compiler stops you if you mix them up, which is the point of
  this notation.
- **Both sources at once.** Without the `on-profile` line in `application.yml`, the profile would give you
  sixteen routes, and which of two routes for one path wins would depend on the order of two unrelated
  lists.
- **`RUN_ARGS` goes to every process the script starts.** If you start the whole system with it, every
  service asks the config server for the profile `java-routes` too. There are no such files, so nothing
  changes for them; the log line `profiles=[java-routes]` in a service's log is the trace of it.
- **A profile is forgotten.** A gateway started by a script with `RUN_ARGS` still set in the terminal comes
  up with Java routes tomorrow. Check the profile line in the log when routes behave oddly.

### Challenge

Use what the YAML cannot say. Testers complain that they cannot set a header in a browser's address bar.
Change `catalogCanary` so that a request goes to the second instance when it has the header
`X-Canary: true` **or** the query parameter `canary=true`. Add a test method to `RoutesInJavaTest` that
proves it. Then write down how you would offer the same in `application.yml`, and what that costs.

### In the real world

Most teams that run Spring Cloud Gateway keep the routes in configuration, often in the configuration
repository, so that a route can be changed and refreshed without a build; they write Java only for their
own filters and predicates. Java routes appear where the table is computed: one route per tenant read from
a database, or per service found in the registry. Larger organisations go one step further and take the
route table out of the application altogether, into the platform's gateway or ingress, configured by
resources that each service's team owns. Whatever holds the table, the questions of today stay: in which
order are routes tried, what does a request that matches none get, and where is the test that says a route
still goes where the API says it goes.

## Ship it

1. **Everything as it should be left.** pricing-service is running again, the gateway runs **without** the
   profile `java-routes`, and `RUN_ARGS` is not set in your terminal. If in doubt: `./stop.sh`, then
   `./run.sh` (Windows: `.\stop.cmd`, `.\run.cmd`) in a new terminal.

2. **The whole build from scratch**, with nothing skipped, in a terminal where `CONFIG_PORT` is not set.
   Stop the system first on Windows, where a running JAR cannot be replaced:

   ```
   ./mvnw clean verify                              (Windows: .\mvnw.cmd clean verify)
   ```

   ```
   [INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 109, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 88, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 36, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

3. **No leftovers.** Search the project for `TODO(lab-` and for `@Disabled`: none should be found. Read
   `api-gateway/src/main/resources/application.yml` once more: the only ports in it are the defaults of
   `CONFIG_PORT`, `GATEWAY_PORT` and `CATALOG2_PORT`. No port of a service that is found by name.

4. **The acceptance criteria.** Start the system and the second catalogue instance, and walk the ten of the
   [feature brief](#feature-brief) with your neighbour as reviewer. `api-gateway/http/gateway.http` from
   top to bottom covers criteria 2 to 7; the gateway's log is criterion 8.

5. **The earlier days, through the front door.** In Postman, choose the environment *ShopCentral through
   the gateway* and run the folders *catalog-service*, *pricing-service* and *inventory-service*. Nothing
   in those requests was edited; they now pass port 8080, and each leaves a `gateway.routes` line. The
   requests to Actuator endpoints in those folders answer `404`. Switch back to *ShopCentral local*
   afterwards.

6. **The documents.** Read `docs/gateway.md` and correct what does not match what you built: the table of
   routes, the table of your own filters, and the table "what a client sees when a service is not there".
   `docs/modules.md` has a line for `api-gateway`.

7. **Commit**, if you work in Git: one commit per lab is ideal.

## Wrap-up: what you can now do

- Say what an API gateway is for, what belongs at the edge and what does not, and what a gateway costs.
- Tell the two flavours of Spring Cloud Gateway apart, say why this system uses the servlet one, and
  translate a tutorial written for the other: the property prefix, `GlobalFilter`, `RouteLocator`.
- Declare routes in configuration with predicates on path, method, header and query, and say how they
  combine.
- Explain what `lb://` does for every request, with the registry's local copy and the load balancer, and
  what a client gets when no instance is there.
- Order routes so that the specific ones are used, and say what a request that matches none gets and why
  that is a feature.
- Rewrite a path, add and remove headers with built-in filters, and write `$\{name}` in YAML knowing why.
- Make the edge the place where a request gets its id, and find one request in the logs of five
  applications.
- Write a filter for every request as a servlet filter, order it, and read the route and the target from
  the request attributes.
- Write the same routes in Java, and choose between configuration and Java for a given route table.

Three questions to take home: What does a client of your own system have to know today that a gateway
could hide? Which headers do your services trust, and what removes them when they come from outside? And if
your gateway logged one line per request, which fields would the person on call want in it?

## Next session

**D6-S2 · The edge and the whole system.** The system is finished and traced end to end before Camel
arrives. The gateway of this morning lets every origin and every number of requests through. After the
break you configure CORS once, at the edge; limit requests per client with Redis; put a circuit breaker
and a fallback on a route; add the last service, which confirms orders; and follow one request from the
gateway to the database rows by its request id. The day ends with a look at the two places where Apache
Camel will plug in on Day 7. Its starter is this session, finished.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| Every request through 8080 is a `404` with `No static resource …`, also after Lab 1 | The gateway has no routes. The JAR is older than the YAML (run the gateway's loop); or the routes are under another prefix than `spring.cloud.gateway.server.webmvc.routes`; or the gateway runs with the profile `java-routes` before Lab 4 is written (check the profile line in its log, and `RUN_ARGS`). |
| Every `lb://` route is a `503` right after the gateway started | Its copy of the registry is still empty. Wait ten seconds. If it stays: is the service in `http://localhost:8761/`? Is `DISCOVERY_PORT` the same in the terminal of the gateway and of the services? |
| One route is a `503`, the log says `No servers available for service: …` | The name after `lb://` is not the `spring.application.name` of a registered service (a typing mistake), or that service is not running. |
| The gateway does not start: `Unable to find operation interface … for <word> with args …` | A predicate or filter name in the YAML is misspelt; `<word>` is what you wrote, in lower case. |
| The gateway does not start, and the error names a line of `application.yml` or the property `spring.cloud.gateway.server.webmvc.routes` | Indentation. `predicates:` and `filters:` at the depth of `id:`; every entry of a list starts with `- `. Compare with the route above it. |
| `run` says `api-gateway did not start`, its log ends with the fail-fast exception of yesterday | No config server at `CONFIG_PORT`, as for any service. Start everything with `run`, or the config server first by hand. |
| `X-Canary: true` gives a `503` | The second catalogue instance is not running (`./second-catalog.sh`), or it runs on another port than `CATALOG2_PORT` in the gateway's terminal. |
| `X-Canary: true` is answered by 8081 as often as by 8091 | The route `catalog-canary` is below `catalog`, or the header's value is not exactly `true`. |
| A search has no `X-Gateway-Route` header | `catalog-search` is below `catalog`; or the request has no `q` parameter; or, in PowerShell or zsh, the URL was not in quotes and the `?` was eaten. |
| `/api/stock/KURTA-M` is a `404` with `x-served-by: inventory-service…` | The route matched and the path was not rewritten: the `filters:` of Lab 2 are missing or the JAR is old. If the path in the `gateway.routes` line ends in something that is not your SKU, you wrote `${sku}` and a property of that name exists: `$\{sku}`. |
| The checkout with `X-Fail-At-Step: 3` is a `502` through the gateway | `RemoveRequestHeader` is not on the route `order`, or the JAR is old; with the profile `java-routes`, step 5 of Lab 4. |
| The answer has `X-Request-Id` twice | `RequestIdRelay.Answer` is not a bean: `@Component` on the inner class (Lab 2 step 5). |
| `FiltersTest`: `anUnusableIdIsReplaced…` fails with `["not an id!"]` | `RequestIdRelay` is not a bean, or `apply` still returns its argument (Lab 2 step 4). |
| No `gateway.routes` lines at all | `@Component` is missing on `GatewayLoggingFilter`; or you run the gateway by hand and are searching `logs/api-gateway.log`, which is from the script's last run. |
| `gateway.routes` lines with `[]` where the id should be | The filter's order puts it outside the request-id filter. `RequestIdFilter.ORDER + 1`. |
| Every `gateway.routes` line says `no route` although requests are answered | The attributes are read before `chain.doFilter`, or under other names than the two constants of `MvcUtils`. |
| With `java-routes`: `404` for the search, the canary or the stock path only | The three methods are written and not joined into `shopRoutes` (Lab 4 step 4). |
| `logs/api-gateway.log` ends with `Port 8080 was already in use` | A gateway is already running: one you started by hand, or an older one. `jps -l` shows it. If the by-hand one is the one you want, nothing is wrong. |
| `kill $(cat .run/api-gateway.pid)`: `No such process`, or no such file | The gateway was not started by the script, or has stopped already. `jps -l` lists what runs. |
| Windows: `taskkill /FI "WINDOWTITLE …"` finds no task | Windows Terminal: the windows have no title. `jps -l`, then `taskkill /PID <number> /F`; or run the gateway by hand in its own terminal from now on. |
| Windows: the build fails with `Failed to delete …\api-gateway\target\api-gateway.jar` | The gateway is still running. Stop it first; a running JAR cannot be replaced. |
| `./mvnw test -Dtest=…` runs nothing, or reports the tests as `Skipped` | Skipped: the class still carries `@Disabled`. Nothing: the class name is misspelt, or `-pl api-gateway -am` is missing. In PowerShell, quote the `-D` arguments. |
| A test of the gateway fails with `Config data resource 'file [../config-repo/application.yml]' … cannot be found` | The test runs with another working directory than the module's folder. From Maven it is right by itself; in the IDE set the working directory of the run configuration to the module. |
| `RefreshFromGitTest` fails after thirteen seconds | Yesterday's: `CONFIG_PORT` is set in the terminal. Unset it for the tests. |
| `docker compose up`: `port is already allocated`, or a service: `Port 808x was already in use` | Something else holds the port; often a process of an earlier run. `./stop.sh` or `.\stop.cmd`, then `jps -lm`. For a port you cannot free, use the variables in [Before the session](#before-the-session). |
| The machine slows to a crawl, or a JVM is killed while starting | Eight JVMs, MySQL, an IDE and a browser on 8 GB. Use the light start of [Before the session](#before-the-session), stop the second catalogue instance when you do not need it (`./second-catalog.sh --kill`, `.\second-catalog.cmd --kill`), or `JVM_ARGS=-Xmx192m`. Run the tests with the system stopped. |
| Tests: `Could not find a valid Docker environment` | The Docker engine is not running, or Testcontainers cannot find it. With Colima, the build from a terminal finds it by itself (a Maven profile in the parent POM); for tests run from the IDE, set `DOCKER_HOST` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` as the comment in that profile says. The gateway's own tests need no Docker. |
| PowerShell: `curl` prints an object, or fails on `-H` | `curl` is an alias there. Use `curl.exe`, the `http/` files or Postman. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the session is in the `solution` folder on the `solution` branch, but parts of it only work once every lab is done. The next session starts from its own starter, so nothing is lost. |

<!-- /portal:hands-on-lab -->
