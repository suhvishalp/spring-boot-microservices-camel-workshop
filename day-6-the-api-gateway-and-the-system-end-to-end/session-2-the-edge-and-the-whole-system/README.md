# D6-S2 · The edge and the whole system

**The system is finished and traced end to end before Camel arrives.** Day 6 · Session 2 · 110 minutes · about
95 minutes of labs · runs: the gateway on port 8080, the config server on 8888, the registry on 8761, five
services on 8081 to 8084 and 8087, MySQL 8.4 on port 3306 and Redis 7.4 on port 6379 in containers

<!-- portal:study-notes -->

## 1 · CORS: what the browser does, and why once at the edge

### An origin, and the same-origin policy

Everything in this topic is a rule that **browsers** enforce. No server and no command-line client is bound by
it, and that is the first thing to keep in mind.

An **origin** is three things together: scheme, host and port. `http://localhost:3000` and
`http://localhost:8080` are two origins, because the port differs. So are `http://shop.example` and
`https://shop.example`, and `https://shop.example` and `https://api.shop.example`.

The **same-origin policy** says: a script that was loaded from one origin may not read answers from another
origin. Without it, any page you open could ask your bank's site for your statements, with your cookies, and
read the answer. The policy is about *reading*: a page has always been able to *send* some cross-origin
requests (a form, an image), which is why it does not protect a server from anything.

A storefront is exactly the forbidden case. Its pages come from one origin (a development server on
`http://localhost:3000`, later `https://shop.example`) and its data from another (the API on
`http://localhost:8080`). Something has to make an exception, and it must not be the page that decides.

### What CORS adds: the server says who may read

**Cross-Origin Resource Sharing** is the exception mechanism. The server, and only the server, says which
origins may read its answers, in response headers. The browser enforces what the server said.

```
 page from http://localhost:3000                       API at http://localhost:8080
        |                                                      |
        |  GET /api/products                                   |
        |  Origin: http://localhost:3000   ------------------> |
        |                                                      |
        |  200                                                 |
        |  Access-Control-Allow-Origin: http://localhost:3000  |
        | <--------------------------------------------------- |
        |
   the browser compares the header with the page's origin:
   equal, so the script gets the answer; anything else, and the script gets a network error
```

The browser adds `Origin` by itself; a script cannot set or remove it. If the answer has no
`Access-Control-Allow-Origin`, or one that names another origin, the request has still happened on the
server. The script is simply not given the answer, and the console shows the well-known line
`… has been blocked by CORS policy: No 'Access-Control-Allow-Origin' header is present`.

### Simple requests and preflight requests

For requests that a plain HTML form could have sent anyway, the browser sends the request and checks the
answer afterwards. For everything else it **asks first**. The question is called a **preflight request**.

| | Simple request | Request with a preflight |
|---|---|---|
| Method | `GET`, `HEAD`, `POST` | anything else: `PUT`, `DELETE`, `PATCH` |
| Headers the script set | only a few harmless ones (`Accept`, `Accept-Language`, `Content-Language`) | any other, for example `X-Request-Id` or `Authorization` |
| `Content-Type` | `application/x-www-form-urlencoded`, `multipart/form-data` or `text/plain` | anything else, **`application/json` included** |
| What the browser does | sends it, then checks `Access-Control-Allow-Origin` on the answer | sends an `OPTIONS` request first; sends the real one only if the answer allows it |

The third row decides it for an API: a `POST` with a JSON body is never simple. Every write a storefront
makes is preceded by a preflight.

```
 browser                                                            API
    |  OPTIONS /api/orders                                           |
    |  Origin: http://localhost:3000                                 |
    |  Access-Control-Request-Method: POST                           |
    |  Access-Control-Request-Headers: content-type     -----------> |      "may a page of this origin
    |                                                                |       send a POST with this header?"
    |  200                                                           |
    |  Access-Control-Allow-Origin: http://localhost:3000            |
    |  Access-Control-Allow-Methods: GET,POST,PUT,DELETE             |
    |  Access-Control-Allow-Headers: content-type                    |
    |  Access-Control-Max-Age: 1800                     <----------- |      "yes, and do not ask again
    |                                                                |       for half an hour"
    |  POST /api/orders                                              |
    |  Origin: http://localhost:3000                                 |
    |  Content-Type: application/json                   -----------> |      the real request
    |  201, Access-Control-Allow-Origin: http://localhost:3000       |
    | <------------------------------------------------------------- |
```

A preflight has no body, carries no cookies and does nothing. It is a question about permission, and the
right component to answer it is the first one that knows the rules.

### The headers, one by one

| Header | Sent by | Meaning |
|---|---|---|
| `Origin` | browser, on every cross-origin request | where the page came from |
| `Access-Control-Request-Method` | browser, in a preflight | the method the real request will use |
| `Access-Control-Request-Headers` | browser, in a preflight | the headers the script wants to set |
| `Access-Control-Allow-Origin` | server | the one origin that may read this answer (or `*`: anybody) |
| `Access-Control-Allow-Methods` | server, to a preflight | the methods a page may use |
| `Access-Control-Allow-Headers` | server, to a preflight | the request headers a page may set |
| `Access-Control-Max-Age` | server, to a preflight | seconds the browser may remember the answer; browsers cap it (Chrome at two hours) |
| `Access-Control-Expose-Headers` | server | response headers a script may read. Without it a script sees only a handful (`Content-Type`, `Content-Length`, `Cache-Control` and a few more) |
| `Access-Control-Allow-Credentials` | server | `true`: the browser may send cookies and show the answer. Then `*` is not allowed as the origin |
| `Vary: Origin` | server | tells caches that the answer depends on who asked |

Two of these are forgotten more often than the others. **Exposed headers:** an API that answers `201` with
`Location`, or `429` with `Retry-After`, or puts a request id on every answer, has to expose those headers,
or the page's script cannot read them, although they are plainly there in the browser's network tab.
**Credentials:** the day the API uses cookies, the list of origins must be exact; a wildcard stops working,
and that is deliberate.

### Why once at the edge and not in every service

With a gateway in front, there is exactly one address a browser ever talks to. The CORS rules describe that
address. Putting them in the gateway, and nowhere else, follows from that:

| CORS in every service | CORS once, in the gateway |
|---|---|
| Five lists of origins, in five places, changed by five teams. One is forgotten when the storefront moves | One list |
| A preflight travels through the gateway to a service, which answers a question that has nothing to do with it | The gateway answers preflights itself. No service is asked |
| Gateway and service both add `Access-Control-Allow-Origin`: the answer can end up with the header twice, and browsers refuse an answer with two values | The header is added once |
| Services carry a browser's concern, although no browser ever reaches them | Services know nothing about CORS. Calls between services have no `Origin` and were never affected |
| A new service has to remember to configure it | A new route has it from its first request |

The same reasoning applies to everything else in this session. The edge is where concerns live that are
about *the outside*: who may call from a browser, how often a client may call, what a client sees when
something behind is broken.

### Spring's `CorsFilter`, and what a refused request looks like

Spring ships the whole protocol as one servlet filter, `org.springframework.web.filter.CorsFilter`. It is
given rules per path pattern and then does three things:

| Request | What the filter does |
|---|---|
| No `Origin` header (curl, Postman, another service), or `Origin` equal to the server's own | Nothing. It is not a CORS request |
| A preflight from an origin, with a method and headers that the rules allow | Answers `200` with the `Access-Control-*` headers itself. The request goes no further |
| A real request from an allowed origin | Lets it through and adds `Access-Control-Allow-Origin` and `Access-Control-Expose-Headers` to the answer |
| Anything from an origin that is not listed, or a preflight for a method or header that is not allowed | Answers `403` with the text `Invalid CORS request`. The request goes no further |

The rules are an ordinary object:

```java
CorsConfiguration rules = new CorsConfiguration();
rules.setAllowedOrigins(List.of("https://shop.example"));
rules.setAllowedMethods(List.of("GET", "POST"));
rules.setAllowedHeaders(List.of("Content-Type"));
rules.setMaxAge(Duration.ofMinutes(10));

UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
source.registerCorsConfiguration("/public/**", rules);
CorsFilter filter = new CorsFilter(source);
```

Three details are worth knowing before you meet them.

- **The `403` is plain text, not a problem document.** The filter answers before Spring MVC, and with it the
  error contract of the application, is reached. A browser never shows that body to anybody; a developer
  sees it in the network tab.
- **Refusing a foreign origin outright is Spring's choice.** The protocol would be satisfied if the server
  answered without the allow header and left the blocking to the browser. Spring does not do the work at
  all, which is cheaper and tells the developer more.
- **Where the filter sits decides what else sees the request.** Put before a rate limiter, a preflight costs
  nobody a token. Put after a logging filter, a refused request still leaves a line in the log.

Most written material about CORS and Spring Cloud Gateway shows a property block called `globalcors`. That
belongs to the reactive gateway. In a servlet gateway, CORS is ordinary Spring MVC, and a `CorsFilter` bean
is all it takes.

### What CORS is not

- **Not authentication, and not a protection of the server.** `curl` sends whatever `Origin` it likes, or
  none. Anybody who can reach the API can call it. CORS protects *the user of a browser* from pages that
  would read another site's data with the user's session.
- **Not a server-side block of the request**, as far as the protocol goes. A simple request from a foreign
  page reaches a server that merely omits the header, and whatever it does, it has done. That is why state
  changes must not hide behind simple requests, and why APIs take JSON.
- **Not solved by `*`.** A wildcard is right for data that is public in every sense. For an API with users
  it turns the mechanism off, and with credentials it is not even accepted.

## 2 · Rate limiting: the token bucket, Redis, the key, and failing open

### Why limit, and why at the edge

A service has a capacity: threads, database connections, the patience of what it calls. One client that
sends far more than its share, a script in a loop, a scraper, a retry storm after an outage, an attack, uses
that capacity up for everybody. A **rate limit** refuses the excess early and cheaply, so that the rest is
still served.

The edge is the place for a limit *per client*, for three reasons: it sees every request before any service
does work for it; it is the only component that knows who the outside caller is; and a request refused there
costs one lookup, while a request refused inside the system has already used a gateway thread, a hop and a
service thread.

That is a different limit from the one order-service got on Day 5. Both have their place:

| | Resilience4j `RateLimiter` in order-service (Day 5) | The limit at the gateway (today) |
|---|---|---|
| Question it answers | How many checkouts a second can this instance take? | How many requests a second may one client send? |
| Counts | all callers together | each client separately |
| State lives | in the memory of one instance | outside the process, shared by all gateway instances |
| Protects | one service from overload | every service from one client |

### Algorithms for counting

| Algorithm | How it counts | Weakness |
|---|---|---|
| Fixed window | A counter per client per clock minute; refuse above N | Twice the limit can pass around the change of the minute: N at the end of one window, N at the start of the next |
| Sliding window log | The timestamp of every request of the last minute | Exact, and memory grows with the traffic |
| Sliding window counter | Two fixed windows, weighted by how far the current one has advanced | An estimate; good enough for most uses |
| Leaky bucket | Requests queue and leave at a fixed rate | Smooths traffic, but a burst waits instead of being served |
| **Token bucket** | Tokens are added at a fixed rate up to a maximum; a request takes one | Needs two numbers instead of one; nothing else |

### The token bucket

A bucket per client holds at most **capacity** tokens. Tokens come back at **rate** tokens a second. A
request takes one token; when there is none, the request is refused.

```
 capacity 10, rate 5 a second

 tokens
   10 |■■■■■■■■■■                       a client that was quiet has a full bucket
      |          \
      |           \   ten requests at once: all served (the burst)
    0 |            \__/\__/\__          after that: one request every 200 ms is served,
      +--------------------------->     because a token comes back every 200 ms
                                 time
```

Two numbers, two meanings:

| Setting | Meaning | Too small | Too large |
|---|---|---|---|
| capacity (the burst) | How many requests a client may send at once after a pause | A page that loads eight things at once is refused on its fourth | A flood of that size reaches the services before the limit bites |
| rate (the refill) | What a client can keep up for ever | Ordinary use is refused | The limit never applies |

A product page that fires several requests when it opens and then goes quiet is the normal case of a web
client, and it is why the token bucket is the usual choice at an edge: bursts are served, a sustained flood
is not.

The bucket does not need a timer that adds tokens. It is enough to remember two values per client, the
tokens left and the instant they were counted, and to do the arithmetic when the next request comes:

```
tokens = min(capacity, tokens + seconds since the last request × rate)
if tokens >= 1:   tokens = tokens - 1, allow
else:             refuse; a token will be there in (1 - tokens) / rate seconds
```

A bucket that has not been touched for `capacity / rate` seconds is full, and a full bucket is the same as
no bucket. So the stored values can be given a time to live of that length and disappear by themselves: a
client that stays away costs no memory.

### Why the bucket lives in Redis

A gateway is the one component that must not be a single point of failure, so in production there are at
least two instances behind a load balancer. Now consider a bucket kept in a map in each instance:

| | A map in each gateway instance | One bucket in Redis |
|---|---|---|
| Two instances, limit 5 a second | A client gets up to 10 a second: 5 from each | 5 a second, whichever instance takes the request |
| A third instance is added under load | The effective limit rises exactly when it should not | Unchanged |
| An instance restarts | Its buckets are full again | Unchanged |
| Cost | none | one round trip per request, well under a millisecond on a local network |

Redis fits for more reasons than "it is shared". It keeps data in memory, so the round trip is short. Keys
can expire, so buckets clean themselves up. And it executes commands one at a time, which matters for the
next point.

### One step, not three: the Lua script

"Read the tokens, calculate, write them back" is three steps. If two requests of the same client arrive at
two gateway instances at the same moment, both read "1 token left", both allow, both write 0. One token,
two requests. It is the same lost update as two tabs on one cart on Day 3, and the cure is the same idea:
make the three steps one.

Redis runs a **Lua script** as one command. Nothing else is executed while it runs, so no second request
can see the bucket between the read and the write.

```lua
local tokens = tonumber(redis.call('GET', KEYS[1]) or ARGV[1])   -- read
if tokens >= 1 then
  redis.call('SET', KEYS[1], tokens - 1, 'PX', ARGV[2])          -- write, in the same step
  return 1
end
return 0
```

That fragment is only the principle (it has no refill). Two more things a real script does: it takes the
time from **Redis's clock**, so that all gateway instances count on the same clock and not each on its own;
and it sets the **time to live** on every call.

### The key: who is "the client"

A limit per client needs to know who the client is, and every choice has a catch.

| Key | Good for | The catch |
|---|---|---|
| The address the connection comes from | Anonymous traffic. Needs nothing from the client | A whole office or a mobile carrier shares one address. And behind a load balancer the address is the load balancer's: the real one is in `X-Forwarded-For`, which may be believed only when a proxy you trust wrote it |
| The authenticated user or account | Logged-in traffic. Fair | Exists only after authentication, so it does not limit login attempts |
| An API key | Partners and integrations. Limits can differ per key, and a key can be a paid plan | The key has to be checked before it is used as a bucket name |
| A header the client fills in freely | Nothing | Whoever wants more requests invents a new value for every request |

The rule: **the key must be something the client cannot choose.** The last row is used in this course, with
a header named `X-Client-Id`, for one reason only: in a classroom every request on a machine comes from the
same loopback address, and one bucket for everything makes the experiments unreadable. It is labelled as a
classroom aid wherever it appears, and it would be the first thing to remove.

A limit can also have more than one key: a bucket per client for the whole API, plus a smaller bucket per
client per expensive route. Then the route's name is part of the second key.

### What a refused client is told

`429 Too Many Requests`, with **`Retry-After`**: the number of seconds after which trying again makes sense.
A well-behaved client waits that long; an SDK does it automatically. Many APIs also put the state of the
bucket on every answer, so that a client can slow down before it is refused; a header such as
`X-RateLimit-Remaining` is common, and an IETF draft is standardising the names `RateLimit` and
`RateLimit-Policy`.

The body follows the API's error contract, like any other error. And the refused request must not have
reached a service: that is the whole point.

### Failing open and failing closed

The limiter now depends on Redis. Redis will be unreachable one day. What happens to requests then is a
decision, and it has to be made on purpose, in code, before that day.

| | Fail open | Fail closed |
|---|---|---|
| When the store does not answer | Every request passes, uncounted | Every request is refused |
| What is lost | The protection, for as long as the store is down | The whole API, for as long as the store is down |
| Right when the limit | protects capacity and fairness: a convenience for the system | *is* the security or the product: login attempts, a paid quota, an expensive downstream call billed per use |

For a shop's general API limit the answer is **fail open**. The limit is a helper. Failing closed would
turn the loss of a helper into the loss of the shop, and would make Redis the most critical component of
the system, which it was never meant to be.

Failing open has to be done with care, or it creates the next problem:

- **Short timeouts** on the store's client. A request must not wait seconds to learn that the limiter is
  not there.
- **A pause.** After a failure, do not ask the store again for some seconds. Otherwise every request pays
  the timeout, and the gateway's threads fill with requests waiting for a dead Redis. This is a small
  circuit breaker.
- **Say so, once.** A warning in the log per pause, not per request. And a metric or an alert, because a
  limiter that silently does nothing is a limiter nobody notices is gone.
- **Health.** If the gateway can work without the store, the store must not be part of the gateway's
  health, or a load balancer takes a working gateway out of service.

### The ready-made limiter, and the two flavours of the gateway

Spring Cloud Gateway's ready-made `RequestRateLimiter` filter with its Redis limiter belongs to the reactive
(WebFlux) gateway; ours is the servlet one, so the same algorithm is written here as a servlet filter with a
Lua script. Its settings there have the same two names, `replenishRate` and `burstCapacity`, and the key is
a `KeyResolver` bean, so everything in this topic carries over.

## 3 · A circuit breaker and a fallback at the gateway

### The circuit breaker, in one paragraph

A circuit breaker stands in front of a call that can fail and counts outcomes. **Closed**: calls pass and
are counted. When enough of the last calls failed or were too slow, it **opens**: calls are not made at
all, and the caller gets an answer at once. After a waiting time it is **half-open**: a few trial calls
pass; if they succeed it closes, otherwise it opens again. The point is twofold: the caller stops waiting
for something that will not answer, and the struggling service is left alone long enough to recover. Day 5
built one inside order-service.

### The `CircuitBreaker` filter of a route

Spring Cloud Gateway has a filter that puts a breaker around the forwarding of one route. It needs an
implementation on the class path (Resilience4j, through Spring Cloud CircuitBreaker) and three things in the
route:

```yaml
- id: reviews
  uri: lb://review-service
  predicates:
    - Path=/api/reviews/**
  filters:
    - name: CircuitBreaker
      args:
        id: reviews                          # the breaker's name: its settings and its Actuator entry
        fallbackUri: forward:/fallback/reviews
        statusCodes: 500, 502, 503, 504      # answers that count as failures
```

| Argument | What it is for |
|---|---|
| `id` | Names the breaker. Its thresholds are ordinary Resilience4j settings under `resilience4j.circuitbreaker.instances.<id>`, and Actuator shows it under that name |
| `fallbackUri` | Where the request goes instead when the call fails or the breaker is open. `forward:` is a forward **inside the gateway**, to a controller of the gateway itself. Without it the client gets an error status |
| `statusCodes` | **Without this, an answer with status 500 is a success.** To an HTTP client a `500` is an answer that arrived. Only an exception (a refused connection, a timeout) is a failure by itself. The statuses that should count have to be listed |

The same in Java is one filter function on the route, `circuitBreaker(config -> config.setId(…)…)`.

Position matters: the breaker goes **first** in the route's list of filters, because it has to be around
everything that follows, the path rewriting and the load-balanced call included.

### A fallback is a decision about one use of a service

A fallback answers a question on behalf of a service that could not. Whether that is acceptable depends on
the question, not on the service.

| Request | A substitute answer | Fallback at the edge? |
|---|---|---|
| "How many of this SKU are in stock?", for a badge on a product page | "Not known right now." The page shows the product without the badge | Yes. Honest, harmless, and the page stays up |
| Recommendations, reviews, "recently viewed" | An empty list | Yes |
| The product itself | None. There is nothing to show | No. An error page is the truth |
| "Reserve this stock for my order" | None that is true. "Reserved" would be a lie, "not known" leaves the order in the air | **No.** A write has no fallback at the edge. What a checkout does without inventory is a business rule, and it belongs to the service that owns the checkout |

So a breaker with a fallback is attached to **a route**, not to a service. The same inventory service can
be reached by a route with a fallback (the stock badge) and by a route without one (the plain API), and
that is right.

Three properties of a good fallback: it says that it is one (a field such as `"known": false`, a header),
so that the caller can tell a substitute from a real answer; it is cheap and cannot fail itself; and it is
logged, because it hides a failure from the user and must not hide it from the people who run the system.

### The gateway's breaker and order-service's breaker, compared

Both exist after today, both are Resilience4j, both guard a call to inventory-service. They are not
duplicates.

| | In order-service (Day 5) | At the gateway (today) |
|---|---|---|
| Guards | The reservation call inside a checkout: a **write** in the middle of a business transaction | The forwarding of one **read** route |
| Who is protected | The checkout: it does not wait nine seconds for a dead service | Any client of that route, and the gateway's own threads |
| Knows what the call means | Yes. It is code in the service that owns the checkout | No. It knows a route, a list of statuses and a fallback address |
| What comes with it | Timeouts, a retry with an idempotency key, a bulkhead: the whole kit | Nothing else. The gateway does not retry |
| When the call fails | The fallback turns it into "inventory is not available"; the checkout then decides: take the order as `AWAITING_STOCK`, or refuse with `503` and `Retry-After` | `200` with "not known", from a controller in the gateway |
| Who chose that outcome | The business rule of the checkout, a setting of order-service | Whoever designed the public API of the stock badge |
| Its state | In order-service's memory | In the gateway's memory |

The last row has a consequence: **the two breakers do not know of each other.** Each counts only its own
calls. Inventory can be failing for product pages while the checkout's breaker is still closed, because no
checkout was attempted, and the other way round.

A rule of thumb for where a breaker goes: **as close as possible to the code that knows what to do
instead.** For a read that many clients use and that has an obvious substitute, that can be the edge. For
anything inside a business transaction it is the service. A breaker at the gateway in front of *every*
route, with one generic fallback, mostly produces well-formed lies.

### Slow is a failure too

A service that answers every request correctly after eight seconds never produces an error, and still takes
the system down, one occupied thread at a time. A breaker can therefore count **slow calls**: calls longer
than a threshold, and open when their share is too high.

```yaml
resilience4j:
  circuitbreaker:
    instances:
      reviews:
        sliding-window-size: 20
        minimum-number-of-calls: 10
        failure-rate-threshold: 50          # per cent of failed calls
        slow-call-duration-threshold: 2s    # slower than this is "slow"
        slow-call-rate-threshold: 80        # per cent of slow calls
        wait-duration-in-open-state: 30s
```

At an edge this is often the more useful half. A servlet gateway holds one thread per request for as long
as the service takes; a slow service behind a popular route can use up the gateway's threads, and then
*every* route is down, including those whose services are perfectly well. A breaker on the slow route, or a
short timeout, keeps the damage to that route.

### What a fallback hides, and who must still see it

With a fallback in place, a broken inventory service produces no error for any shopper and no red line in
any browser. That is the purpose, and it is also a risk: the failure has to be visible somewhere else.

- The breaker's state and counters, in Actuator and from there in the monitoring system.
- The breaker as part of the gateway's **health details**, but not of its readiness: an open breaker on one
  route is no reason to take the gateway out of service.
- A warning per fallback in the log, and a header on the answer, so that support can see it from outside.

## 4 · Tracing one request by its id across processes

### One request, many processes, many log files

A checkout is one click for the shopper and, in this system, about a dozen HTTP requests among six
processes that write six log files. When it fails, or is slow, the first question is "which lines belong to
this click?". Timestamps do not answer it: other requests run at the same moment, and the files are on
different machines.

The answer built on Day 4 is a **correlation id**: one id per incoming request, carried along with every
call made on behalf of that request, and written on every log line. Today it is followed all the way, and
that is only possible because every link of the chain is in place:

| Link | Where | What happens |
|---|---|---|
| Birth | The first component that sees the request: the gateway | A client's `X-Request-Id` is kept if it is usable (letters, digits, `.`, `_`, `-`, at most 64); otherwise a new UUID is made. A client cannot make the system log arbitrary text |
| In the process | The logging context (**MDC**) of the thread that handles the request | Every log line of that thread carries the id, without any code passing it around |
| Across a call | An interceptor on every HTTP client | The id from the MDC is put on the outgoing request as `X-Request-Id`. The gateway does the same for what it forwards, replacing whatever the client sent |
| In the next process | The same filter as at the birth | It finds the header, keeps it, and puts it into its own MDC |
| Back to the client | A response header | The client learns the id of its request, and can quote it to support |
| In errors | The problem document | `"requestId": "…"` in the body of every error |
| In the data | A column | Rows that a request wrote can remember the id |

The last row is the addition of this session. Logs are kept for days or weeks; rows are kept for years.
A table that records *that something happened* (an audit trail of order attempts, a list of confirmations
that were sent) is more useful when a row can be traced back to the request that wrote it, and a log line
can be traced forward to the rows.

### The path of one checkout

For one `POST /api/orders` through the gateway, this is what carries the id, in the order in which it
happens:

| # | Process | Line or row |
|---|---|---|
| 1 | api-gateway | the request is taken by the route `order` and forwarded |
| 2 | order-service | step 1 of 4: asks the catalogue for the store and for each SKU |
| 3 | catalog-service | one line per request: the store, then each variant |
| 4 | order-service | step 2 of 4: asks inventory to reserve |
| 5 | inventory-service | the reservation; a row in its `reservations` table |
| 6 | order-service | step 3 of 4: asks pricing for a quote |
| 7 | pricing-service | one line |
| 8 | order-service | step 4 of 4: the order is stored; rows in `orders`, `order_lines`, and one in `order_attempts` **with the id** |
| 9 | order-service | the event `OrderPlaced` is published |
| 10 | notification-service | the confirmation is "sent"; a row in `order_confirmations` **with the id** |
| 11 | order-service, then api-gateway | each logs the finished request with its status and its duration |

Each process logs a request when it has **finished**, so in every file the summary line of a request comes
after the lines of everything it called. Reading across files, the order of the *first* lines shows the
path, and the durations nest: the gateway's time contains order-service's, which contains the others'.

### From log lines to rows, across databases

Each service owns its database, and no service may read another's. Following a request to the rows
therefore takes the same hops the request took:

```
request id ──> orders.order_attempts.request_id          "PLACED, SC-1042"
                       │ the order number in that entry
                       ▼
               orders.orders ──> orders.order_lines
                       │ the reservation id the order remembers
                       ▼
               inventory.reservations                    (no foreign key: another database)

request id ──> notification.order_confirmations.request_id
```

Two things are visible in that picture. The link from an order to its reservation is an **id that one
service remembers about another service's data**, not a foreign key: there is nothing in MySQL that keeps
the two in step, and that is what "a database per service" costs. And a person with a database client can
read all three databases in one query, where a service may not: that is an operator's privilege, used for
looking, never a pattern for code.

### What a request id does not give you: distributed tracing

A correlation id answers "which lines belong together". It does not answer "where did the time go" without
reading timestamps and subtracting. **Distributed tracing** is the next step, and worth knowing by name:

| | Correlation id (this course) | Distributed tracing |
|---|---|---|
| What travels | one id | a **trace id** for the whole request and a **span id** for each call, in the standard header `traceparent` (W3C Trace Context) |
| What is recorded | log lines | a timed span per call, with its parent: a tree |
| Where it goes | the log files | a tracing back end (Zipkin, Jaeger, Tempo) that draws the request as a waterfall |
| In Spring Boot | a filter and an interceptor, a few dozen lines | Micrometer Tracing with OpenTelemetry: dependencies and configuration, no code |
| Cost | none | storage, and a sampling decision |

The two do not compete: with tracing switched on, the trace id simply becomes the id on the log lines. And
in a real system the log files are not on one machine either: they are shipped to one searchable place
(Elasticsearch, Loki, a cloud service), and "search every file for the id" becomes one query.

### Where the id is lost

The id travels because each hop passes it on. It stops wherever a hop does not:

- **A new thread.** The MDC belongs to a thread. Work handed to an executor, an `@Async` method or a
  parallel stream starts with an empty context unless the context is copied.
- **A client without the interceptor.** An HTTP client built by hand, outside the application's builder,
  sends no header.
- **Anything that is not an HTTP request.** A message on a queue, a file in a folder, a scheduled job: there
  is no header unless somebody defines one, and no filter on the other side unless somebody writes it.
  Topic 5 comes back to this.

## 5 · Where integration with the outside world plugs in

### Two kinds of traffic

Everything built in six days is **request and response**: a client asks, a service answers, and both are
there at the same time. Two things in ShopCentral are not like that, and both have been waiting since the
first day:

| | Arrives or leaves as | Today | Why request and response fits badly |
|---|---|---|---|
| A supplier's product feed comes **in** | a file, JSON or XML, dropped in a folder or on a server, whenever the supplier's system produces it | read once at start-up, or posted by hand to an HTTP route | Nobody is "calling". Something has to watch, pick up, parse, and cope with a broken file at three in the morning |
| "An order was placed" goes **out** | a fact that other parts of the business want to know: confirmations today, a warehouse and analytics tomorrow | one HTTP request from order-service to notification-service, after the order is stored | The order is already stored. Whoever listens may be down, and there may be several listeners |

This kind of work has a name, **integration**: moving data between systems that were not built together,
do not share a format, and are not available at the same time. It is the subject of the last two days.

### A seam: one method, several ways to reach it

Both places were built so that the *transport* can change without the *work* changing. The work is one
method. Around it are small classes, **adapters**, each of which knows one way of getting data to or from
that method.

```
 a file at start-up ──┐                                    ┌──> keep the event in memory
                      ├──> import a feed (one method)      │
 an HTTP route ───────┘                                    ├──> tell another service over HTTP
                               "an order was placed" ──────┤
 tomorrow: a watched folder,   (one interface)             └──> write a log line
 parsed by a route ───────┘                                     tomorrow: put it on a queue
```

On the way in, the adapters *call* the method. On the way out, the method the business code calls is an
interface (a **port**), and the adapters *implement* it. In both cases the rule is the same: the adapter
knows about files, HTTP or queues; the method behind it knows about products or orders, and about nothing
else. That is the same division as `api`, `application`, `domain` and `infrastructure` inside every
service, applied to the outside world.

What makes a seam usable is decided on the inside, long before any integration tool arrives:

- **Idempotent.** A feed delivered twice, or a message delivered twice, must do no harm. An item that is
  already there and equal is "unchanged"; an order number that already has a confirmation gets the same
  confirmation.
- **A bad item is a result, not an exception.** One unusable line in a feed of five hundred is reported and
  the rest goes in.
- **After the commit.** A fact is published when it is a fact: after the transaction that stored the order
  has committed, and never inside it.

### Why telling another service over HTTP is only a stand-in

| Weakness of "publish = one HTTP request" | What a queue changes |
|---|---|
| The listener is down: the event is lost. The sender cannot wait, cannot fail the order, and has nowhere to keep the event | The message waits in the broker until the listener is back |
| The shopper waits for it: the request is inside the checkout's request | Handing a message to a broker takes a millisecond; the listener works after the shopper has the answer |
| The sender must know every listener by name. A second listener is a second call | The sender knows a queue or a topic. Whoever is interested subscribes |
| A slow listener makes the sender time out, and then the sender does not know whether the event arrived | The broker acknowledges receipt; delivery to the listener is the broker's job |

A queue does not solve everything, and the two things it leaves open are the two most asked about:

- **Between the commit and the publish there is a gap.** If the sender dies after the order is committed and
  before the event is handed over, the order exists and nothing ever says so. The cure is the
  **transactional outbox**: the event is written to a table *in the same transaction* as the order, and a
  separate step sends what is in the table.
- **A queue delivers at least once.** The same message can arrive twice. The listener has to be idempotent;
  that is cheaper than any attempt at "exactly once".

### What Apache Camel is, in five lines

Apache Camel is an integration library. A **route** says where data comes from, what happens to it, and
where it goes: `from("file:inbox").unmarshal().json().bean(importer)`. A **component** knows one transport
(files, HTTP, ActiveMQ, Kafka, and some three hundred more). The steps in between are the **enterprise
integration patterns**: split, route by content, aggregate, retry, dead-letter. Camel runs inside a Spring
Boot service, as a starter. It adds adapters to the seams; it does not replace the methods behind them.

### The request id across a queue

One id marks a checkout in six logs and two tables because it travels as an HTTP header and lives in the
thread's logging context. A message on a queue is not an HTTP request, and the listener's thread has never
seen the sender's. So the id has to be carried on purpose: put into a **header of the message** when it is
sent, and from there into the logging context when it is consumed. Otherwise the trace of an order ends at
the queue, and the confirmation's row has no id. A file has no request at all: whatever picks it up gives
it an id of its own.

## The whole system on one page

This closes the Spring Cloud half of the course. Everything that runs, on one page.

### Every process, its port, and the day it arrived

| Process | Port | What it is | Owns | Arrived |
|---|---|---|---|---|
| `api-gateway` | 8080 | Spring Cloud Gateway (servlet). The single entry point: routes, the request id, logging, CORS, the rate limit, one circuit breaker with a fallback | no data; its routes | Day 6 |
| `catalog-service` | 8081 | Stores, categories, products, variants; takes in supplier feeds | database `catalog` | Day 1 as the single application; a service of its own from Day 3 |
| `pricing-service` | 8082 | Prices, discount rules, quotes | database `pricing` | Day 1 (the rules), a service from Day 3 |
| `order-service` | 8083 | Carts, the checkout across four services, orders, the audit trail, order events | database `orders` | Day 3 |
| `inventory-service` | 8084 | Stock and reservations | database `inventory` | Day 4 |
| `notification-service` | 8087 | Order confirmations | database `notification` | Day 6, ready-made |
| `discovery-server` | 8761 | Eureka: the registry in which every service and the gateway register, and from which they resolve names | the registry, in memory | Day 4 |
| `config-server` | 8888 | Spring Cloud Config: serves every process its configuration from a Git repository, and decrypts secrets | no data; reads the configuration repository | Day 5 |
| a second `catalog-service` | 8091 | The same JAR on another port, for load balancing and the canary route | shares `catalog` | Day 4, optional |
| MySQL 8.4 | 3306 | One server, five databases, no table shared between services | the data | Day 1 |
| Redis 7.4 | 6379 | The rate limiter's buckets. Nothing else, and nothing that must survive a restart | seconds of state | Day 6 |

And the library that is in all of them: the course's own starter, with the request id filter, the request
id on outgoing calls, the error contract (`ProblemDetail`) and the `X-Served-By` header, from Day 1.

### One checkout, from the gateway to the databases

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant G as api-gateway 8080
    participant R as Redis 6379
    participant O as order-service 8083
    participant K as catalog-service 8081
    participant I as inventory-service 8084
    participant P as pricing-service 8082
    participant N as notification-service 8087
    participant D as MySQL 3306
    C->>G: POST /api/orders with X-Request-Id
    G->>R: take one token from the bucket of this client
    R-->>G: allowed
    G->>O: POST /api/orders, route order, the id on the request
    O->>K: GET the store, GET each variant
    K->>D: read catalog
    O->>I: POST a reservation
    I->>D: write inventory.reservations
    O->>P: POST a quote
    P->>D: read pricing
    O->>D: write orders, order_lines, order_attempts in one transaction
    O->>N: POST order-placed, after the commit
    N->>D: write notification.order_confirmations
    O-->>G: 201 with Location
    G-->>C: 201 with X-Request-Id
```

What the picture leaves out, because it happens earlier or beside the request: every process asked the
config server for its configuration when it started; every `lb://` name and every call by service name is
resolved from a copy of the registry that each process keeps and renews every few seconds; and around three
of the arrows in the middle stand the timeouts, retries, breaker and bulkhead of Day 5.

### The gateway's filters, outermost first

```
RequestIdFilter           an id, in the logging context and on the answer             (the starter)
GatewayLoggingFilter      one line per request, whatever happens further in           (Day 6, morning)
CORS filter               answers preflights; refuses origins that are not listed     (today)
RateLimitFilter           one token from the client's bucket in Redis, or 429         (today)
   the route              predicates, then its own filters: a circuit breaker on one,
                          path rewriting, headers; lb:// ; the service
```

The order is a design, and each neighbour pair has a reason. The id first, or nothing below can log under
it. Logging outside CORS and the limiter, or a refused request leaves no trace. CORS before the limiter, or
a browser's preflight costs the shopper a token. The limiter before the route, or a refused request has
already been forwarded.

### What starts in which order, and what the system does without each piece

Start order: MySQL and Redis, the config server, the registry, the services in any order, the gateway.

| Missing | What still works | What does not |
|---|---|---|
| config-server | Everything that is running: each process asked once, at start-up | Starting or restarting any process; a refresh |
| discovery-server | Calls between running processes, from their copies of the registry, for a while | New instances are not found; stopped ones are not forgotten |
| Redis | Everything. The limit is not applied, and the gateway says so | The rate limit |
| inventory-service | Browsing; the stock badge says "not known"; a checkout is taken as `AWAITING_STOCK` or refused, as configured | Reservations |
| pricing-service or catalog-service | Requests that do not need them | Checkout; and for the catalogue, browsing |
| notification-service | Everything, checkout included | Confirmations: the event is lost (until Day 7) |
| MySQL | The gateway, the registry, the config server | Every service with a database |
| api-gateway | The services, for whoever knows their ports | Everything, for a client. The gateway is the one process that is always run at least twice |

## Interview questions

1. **What is an origin, and what does the same-origin policy forbid?**
   Scheme, host and port together. The policy forbids a script loaded from one origin to read answers from
   another. It is enforced by browsers and is about reading, not sending.

2. **What is CORS?**
   The mechanism by which a server tells browsers which other origins may read its answers, through
   `Access-Control-*` response headers. The browser enforces what the server said.

3. **When does a browser send a preflight request, and what is in it?**
   Before any cross-origin request that is not "simple": a method other than GET, HEAD or POST, a header
   outside a short safe list, or a content type such as `application/json`. It is an `OPTIONS` request with
   `Origin`, `Access-Control-Request-Method` and `Access-Control-Request-Headers`.

4. **A script cannot read the `Location` header of a cross-origin `201`. Why?**
   A script sees only a few safe response headers unless the server lists more in
   `Access-Control-Expose-Headers`.

5. **Does CORS protect an API from unwanted callers?**
   No. It binds browsers only; curl ignores it. It protects a browser's user from other sites' scripts.
   Access control is authentication and authorisation.

6. **Why configure CORS in the gateway and not in the services?**
   Browsers talk only to the gateway, so the rules describe the gateway's address. One list instead of
   many, preflights answered without a hop, no duplicated `Access-Control-Allow-Origin` header, and
   services free of a browser's concern.

7. **What does Spring's `CorsFilter` answer to a request from an origin that is not allowed?**
   `403` with the plain text `Invalid CORS request`, without passing the request on. It is not in the
   application's error format, because the filter answers before Spring MVC is reached.

8. **Explain the token bucket.**
   A bucket per client holds up to *capacity* tokens and is refilled at *rate* tokens a second. A request
   takes a token or is refused. Capacity is the burst a client may send at once; rate is what it can
   sustain.

9. **Why does a gateway keep rate-limit state in Redis and not in memory?**
   With several gateway instances, a bucket per instance multiplies the limit by the number of instances
   and is reset by a restart. One store outside the processes gives one bucket per client.

10. **Why is the bucket updated by a Lua script?**
    Read, calculate and write must be one step, or two concurrent requests both take the last token. Redis
    runs a script as a single command.

11. **What makes a good rate-limit key?**
    Something the client cannot choose: the authenticated user, a verified API key, or the address as
    reported by a trusted proxy. A free header is not one. Behind a proxy the connection's address is the
    proxy's.

12. **What does a client get when it is over the limit?**
    `429 Too Many Requests` with `Retry-After`, in the API's error format; the request reaches no service.

13. **Fail open or fail closed when the rate limiter's store is down?**
    Open when the limit protects capacity: losing a helper must not take the API down. Closed when the
    limit is itself a security control or a billed quota. Failing open needs short timeouts, a pause before
    the store is asked again, and a warning.

14. **How does the gateway's rate limit differ from a Resilience4j `RateLimiter` in a service?**
    The service's limiter is in memory, per instance, one bucket for all callers: it protects that
    instance. The gateway's is per client and shared across instances: it protects everything from one
    client.

15. **What does the gateway's `CircuitBreaker` filter need to treat a `500` as a failure?**
    The `statusCodes` argument. Without it only exceptions (refused connection, timeout) count; a `500` is
    an answer that arrived.

16. **When is a fallback at the gateway appropriate?**
    For a read with an honest substitute, such as "stock not known" or an empty list of recommendations.
    Not for a write, and not for data without which the page is meaningless.

17. **A service already has a circuit breaker around its call to inventory. Why another at the gateway?**
    They guard different calls with different meanings: a write inside a checkout, decided by a business
    rule, and a read for a page, decided by the public API. Their states are separate; neither sees the
    other's calls.

18. **Why should a breaker also count slow calls?**
    A service that answers correctly but slowly never fails, and still occupies a caller's thread for each
    request. At a servlet gateway that can exhaust the threads and take every route down.

19. **What does a fallback hide, and how do you keep it visible?**
    The failure of the service behind it. The breaker's state in Actuator and monitoring, a warning per
    fallback in the log, and a marker on the answer.

20. **How do you follow one request through several services?**
    A correlation id: created at the edge (or taken from the client if usable), kept in the logging
    context, sent on every outgoing call as a header, written on every log line, returned to the client and
    put into error bodies. Search the logs for the id.

21. **What is the difference between a correlation id and distributed tracing?**
    A correlation id groups log lines. Tracing records a timed span per call with its parent, under a trace
    id in the `traceparent` header, and a back end draws the tree. Micrometer Tracing with OpenTelemetry
    provides it in Spring Boot.

22. **Where is a request id typically lost?**
    On a new thread (the logging context is per thread), in an HTTP client that lacks the interceptor, and
    wherever the transport is not HTTP: a queue or a file, unless the id is put into a message header.

23. **Why store a request id in a table?**
    Rows outlive logs. An audit entry that remembers the id of the request that wrote it can be traced back
    to the log lines, and a log line forward to the rows.

24. **Why is telling another service over HTTP about a committed order a weak design, and what replaces
    it?**
    If the listener is down the event is lost, the caller waits for it, and the sender must know every
    listener. A message broker stores the event until the listener takes it. The remaining gap between
    commit and publish is closed by a transactional outbox, and duplicates by an idempotent listener.

25. **In what order does this system start, and which piece can it least do without?**
    Database and Redis, config server, registry, services, gateway. Running processes survive the loss of
    the config server and, for a while, of the registry; without the gateway no client reaches anything, so
    the gateway runs in at least two instances.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

ShopCentral, finished as a Spring Cloud system. The gateway of this morning becomes an edge, and the whole
system is followed once from the outside to the rows it writes.

- A storefront on `http://localhost:3000` may call the API from a browser. The gateway says so, once, for
  every route, and answers the browser's preflight requests itself. No service has a line of CORS
  configuration.
- Every client has a token bucket in Redis: ten requests at once, five a second after that, then `429` with
  `Retry-After`. When Redis is not there, requests pass and the gateway says so in its log.
- The stock badge of a product page, `GET /api/stock/{sku}`, has a circuit breaker with a fallback. With
  inventory-service failing, the page gets `200 {"known": false}` in a few milliseconds.
- A fifth service, notification-service, is told of every order and records a confirmation. It arrived
  ready-made; you read it, you do not write it.
- One order is followed by its request id through six log files and into five tables of three databases,
  first by a script and then by hand.
- You have read the two places where Apache Camel plugs in tomorrow, and answered four questions about
  them in writing.

## Feature brief

**As** the team that runs ShopCentral, **we want** the concerns of the outside world, browsers, greedy
clients and broken services behind a page, handled once at the gateway, and one order traceable from the
gateway to the database, **so that** no service carries an edge's concern, and a question about any order
can be answered from its request id.

Acceptance criteria:

1. `./mvnw verify` is green with **367 tests, none skipped**: 17 in the starter, 19 in config-server, 8 in
   discovery-server, 109 in catalog-service, 27 in pricing-service, 22 in inventory-service, 8 in
   notification-service, 94 in order-service, 63 in api-gateway.
2. A preflight for `POST /api/orders` from `http://localhost:3000` is answered `200` by the gateway with
   `Access-Control-Allow-Origin: http://localhost:3000` and `Access-Control-Max-Age: 1800`, and order-service
   logs nothing. The same from `https://elsewhere.example` is `403 Invalid CORS request`.
3. Sixteen requests in a row as one client: ten pass, then `429` with `Retry-After: 1` in the error
   contract. Another client is not affected. The bucket is a key in Redis with a time to live.
4. With Redis stopped, every request passes, the gateway's log has one warning per ten seconds, and the
   gateway's health is `UP`. Within ten seconds of Redis coming back, the limit applies again.
5. With inventory-service failing, `GET /api/stock/KURTA-M` answers `200` with `"known":false` and
   `X-Fallback: stock`; after four calls the breaker `stock` is `OPEN`; `GET /api/inventory/stock/KURTA-M`
   still passes the `500` on. Ten seconds after inventory-service is well, the breaker is `HALF_OPEN`, and
   two requests later `CLOSED`.
6. One order placed through the gateway under a request id of your own is found under that id in six log
   files and in `orders.order_attempts` and `notification.order_confirmations`, and from there in
   `orders.orders`, `orders.order_lines` and `inventory.reservations`.
7. Your written answers to the four questions of Lab 5.

How you work: a copy of the starter (or a branch), a green build after every lab, a commit after every lab if
you use Git.

## Before the session

**Stop the previous session's system first.** Run `./stop.sh` (Windows: `.\stop.cmd`) in the folder of the
session you worked in last. Its processes keep their ports otherwise, and the run script would report today's
services as up because the old ones answer its health check, while today's have failed with `Port … was
already in use`.

**You need** JDK 17 or newer, your IDE, Git on the command line, `curl`, and a running Docker engine with the
images `mysql:8.4`, **`redis:7.4-alpine`** and `testcontainers/ryuk:0.14.0`, as installed with the course's
[set-up guide](../../SETUP.md). Redis is new today: check with `docker image ls redis`.

**Open the starter.** Copy this session's `starter/` folder to a place of your own **inside your home
directory** (Colima and Rancher Desktop share only that with containers), and open the copy in your IDE as a
Maven project. The starter is this morning's session, finished, plus some code that is not today's lesson.

**Start MySQL and Redis**, in the folder that holds `compose.yaml`:

```
docker compose up -d --wait
docker compose ps
```

```
NAME           IMAGE              …   STATUS                    PORTS
sbmc-mysql-1   mysql:8.4          …   Up 10 seconds (healthy)   33060/tcp, 127.0.0.1:3306->3306/tcp
sbmc-redis-1   redis:7.4-alpine   …   Up 10 seconds (healthy)   127.0.0.1:6379->6379/tcp
```

The data of the earlier days is kept in MySQL's volume and is used as it is. The `notification` database has
existed, empty, since Day 1; notification-service creates its one table when it first starts. Redis has no
volume: an empty Redis is a correct one.

**The commands of the session.**

| | macOS, Linux | Windows (PowerShell) |
|---|---|---|
| Build and test everything | `./mvnw verify` | `.\mvnw.cmd verify` |
| Run one test class | `./mvnw test -pl api-gateway -am -Dtest=CorsTest -Dsurefire.failIfNoSpecifiedTests=false` | `.\mvnw.cmd test -pl api-gateway -am "-Dtest=CorsTest" "-Dsurefire.failIfNoSpecifiedTests=false"` |
| Build the JARs without tests | `./mvnw -q package -DskipTests` | `.\mvnw.cmd -q package -DskipTests` |
| Build only the gateway's JAR | `./mvnw -q package -DskipTests -pl api-gateway -am` | `.\mvnw.cmd -q package -DskipTests -pl api-gateway -am` |
| Start everything | `./run.sh` | `.\run.cmd` |
| Stop everything except MySQL and Redis | `./stop.sh` | `.\stop.cmd` |
| Make the configuration repository again from `config-repo/` | `./config-repo.sh --reset` | `.\config-repo.cmd --reset` |
| Follow one request | `./trace.sh` | `.\trace.cmd` |
| Search the logs | `grep -h "gateway.routes" logs/api-gateway.log` | `findstr /C:"gateway.routes" logs\api-gateway.log` |
| A Redis prompt | `docker compose exec redis redis-cli` | the same |
| A MySQL prompt | `docker compose exec mysql mysql -ushopcentral -pshopcentral` | the same |

All of today's code is in the module `api-gateway`, so every test of today is run with `-pl api-gateway -am`.
Running a test class from your IDE is equivalent and quicker. In PowerShell, put every `-D…` argument that
contains a dot in double quotes.

**Requests.** Every request of today is in `api-gateway/http/edge.http`, in the order of the labs, and in the
folder *The edge (D6-S2)* of the Postman collection. The guide also shows them as `curl` lines. In PowerShell
type `curl.exe`, not `curl`. The requests with a JSON body (switching faults on in Lab 3, placing an order in
Lab 4) are best sent from the `.http` file or Postman on Windows: quoting JSON on a PowerShell command line
differs between versions. The answers shown in this guide are shortened: `Date`, the three `Vary` lines of
the CORS filter and other headers that do not matter at that point are left out after their first
appearance.

**Run the first build.** The tests start containers of their own, MySQL and from today Redis, so they need
Docker but not the Compose containers. Expected, after about two and a half minutes:

```
[INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 109, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 94, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 63, Failures: 0, Errors: 0, Skipped: 25
[INFO] BUILD SUCCESS
```

The 25 skipped tests are today's work, all in api-gateway: five test classes carry
`@Disabled("enable in Lab N")`, and the Verify of Labs 1 to 3 removes them. As on Day 5, run `./mvnw verify`
in a terminal where `CONFIG_PORT` is not set.

**Start the system**, before the session begins, and leave it running:

```
./run.sh                                                    (Windows: .\run.cmd)
```

```
Starting MySQL on port 3306 and Redis on port 6379 ...
Made the configuration repository: …/local-config-repo
Starting config-server on port 8888 ...
config-server is up: http://localhost:8888/actuator/health
Starting discovery-server on port 8761 ...
discovery-server is up: http://localhost:8761/actuator/health
Starting catalog-service on port 8081 ...
Starting pricing-service on port 8082 ...
Starting inventory-service on port 8084 ...
Starting notification-service on port 8087 ...
Starting order-service on port 8083 ...
Starting api-gateway on port 8080 ...
catalog-service is up: http://localhost:8081/actuator/health
pricing-service is up: http://localhost:8082/actuator/health
inventory-service is up: http://localhost:8084/actuator/health
notification-service is up: http://localhost:8087/actuator/health
order-service is up: http://localhost:8083/actuator/health
api-gateway is up: http://localhost:8080/actuator/health
The shop: http://localhost:8080/api/products  (the gateway; give it ten seconds to learn where the services are)
```

Eight JVMs, 33 seconds on the authors' machine once the JARs are built. The starter as shipped runs: its
gateway is this morning's, without CORS, a limit or a fallback.

**Restarting the gateway after a lab.** Every code change of today is in the gateway, so only the gateway has
to be built and started again. That is the step "restart the gateway" at the end of Labs 1, 2 and 3:

- **macOS, Linux.** Stop the one process, build the one JAR, and let the script start what is missing. It
  leaves the seven running processes alone.

  ```
  kill $(cat .run/api-gateway.pid)
  while kill -0 $(cat .run/api-gateway.pid) 2>/dev/null; do sleep 1; done
  ./mvnw -q package -DskipTests -pl api-gateway -am
  ./run.sh
  ```

- **Windows, the simple way.** Everything, about a minute: `.\stop.cmd`, then `.\run.cmd --build`. A JAR
  that is running cannot be replaced on Windows, so the stop comes first.
- **Any platform, the gateway in a terminal of its own.** Stop the script's gateway once (macOS, Linux: the
  `kill` line above; Windows: close the minimised window named `sbmc-api-gateway`, or `.\stop.cmd` and then
  start the seven others with `START`, see **Memory** below). Then, in a terminal of its own, in the project
  folder:

  ```
  java -Xmx256m -jar api-gateway/target/api-gateway.jar          (Windows: api-gateway\target\api-gateway.jar)
  ```

  After a lab: Ctrl+C in that terminal, build the gateway's JAR, start it again. Its log is then on your
  screen and not in `logs/api-gateway.log`; where the guide searches that file, read the terminal.

Give a freshly started gateway ten seconds before the first request: it has to fetch its copy of the
registry before `lb://` names resolve. Until then a route answers `503`.

**The configuration repository: two folders, as on Day 5.** `config-repo/` is part of the project and is what
the tests read. `local-config-repo/` is the Git repository the config server serves; the run script makes it
from `config-repo/` when it is missing. **After a change in `config-repo/` (Lab 3 has one), run the
`config-repo` script with `--reset`**, then restart the gateway. The config server itself does not need a
restart: it reads the folder for every request.

**By hand**, without any script: build the JARs once, make the repository, then one terminal per
application, all started from the project folder, in this order. Wait for `Started …Application` in a
terminal before you start the next of the first two.

```
./mvnw -q package -DskipTests                               (Windows: .\mvnw.cmd -q package -DskipTests)
./config-repo.sh                                            (Windows: .\config-repo.cmd)

terminal 1:   java -Xmx256m -jar config-server/target/config-server.jar
terminal 2:   java -Xmx256m -jar discovery-server/target/discovery-server.jar
terminal 3:   java -Xmx256m -jar catalog-service/target/catalog-service.jar
terminal 4:   java -Xmx256m -jar pricing-service/target/pricing-service.jar
terminal 5:   java -Xmx256m -jar inventory-service/target/inventory-service.jar
terminal 6:   java -Xmx256m -jar notification-service/target/notification-service.jar
terminal 7:   java -Xmx256m -jar order-service/target/order-service.jar
terminal 8:   java -Xmx256m -jar api-gateway/target/api-gateway.jar
```

Terminal 1 needs the key before the `java` line (`export ENCRYPT_KEY=shopcentral-classroom-key-not-a-secret`,
PowerShell `$env:ENCRYPT_KEY="shopcentral-classroom-key-not-a-secret"`). The services are started from JARs,
not with `spring-boot:run`: in a build of several modules that goal also runs in the parent and in the two
library modules, which have no `main` class, and fails there.

**The Windows scripts have not been run on a Windows machine by the authors**: `run.cmd`, `stop.cmd`,
`config-repo.cmd`, `second-catalog.cmd` and today's `trace.cmd`. If one misbehaves on yours, use the by-hand
way; Lab 4 gives the by-hand route for the trace, and [Troubleshooting](#troubleshooting) has the details.

**Memory.** This is the heaviest state of the course so far: eight JVMs, nine with a second catalogue
instance, beside the containers, the IDE and a browser. Each JVM is started with `-Xmx256m`, the scripts'
default (`JVM_ARGS` changes it). Measured on the authors' machine with that default:

| | Resident memory |
|---|---|
| One JVM just after it started | about 280 MB (five took 1.4 GB together) |
| Nine JVMs, two minutes after the start and after a few orders | 1.5 GB in all: from 32 MB (config-server) to 292 MB (order-service) |
| MySQL's container | 0.5 GB |
| Redis's container | 4 MB |

The second row is measured on macOS, which compresses memory that is not being used, so it under-reports;
plan for **about 2.5 GB for the JVMs and 3 GB with the containers**. On a machine with 8 GB that is too much
beside an IDE. The light start: `START` names the processes to start, and **Labs 1 to 3 need only five**.

```
macOS, Linux:    START="config-server discovery-server catalog-service inventory-service api-gateway" ./run.sh
PowerShell:      $env:START="config-server discovery-server catalog-service inventory-service api-gateway"; .\run.cmd
```

| Lab | What it needs running |
|---|---|
| 1 · CORS | config-server, discovery-server, api-gateway, and catalog-service for the one forwarded request. Not Redis |
| 2 · Rate limit | the same, and Redis |
| 3 · Breaker and fallback | config-server, discovery-server, api-gateway, inventory-service |
| 4 · The trace | all eight, MySQL and Redis. Start the missing three with a plain `./run.sh` (PowerShell: `Remove-Item Env:START` first, then `.\run.cmd`); the script starts only what is not running |
| 5 · Reading | nothing; its last check needs what Lab 4 needs |

If eight are still too many for Lab 4, give each less: `JVM_ARGS=-Xmx192m ./run.sh` (PowerShell:
`$env:JVM_ARGS="-Xmx192m"` before `.\run.cmd`), close the IDE for those thirty minutes, and run no build
while the system is up. The second catalogue instance is not needed today.

**Ports and other settings.** Every port can be set from the environment.

| Variable | Default | Read by |
|---|---|---|
| `GATEWAY_PORT` | 8080 | api-gateway, and `trace.sh` / `trace.cmd` |
| `CATALOG_PORT`, `PRICING_PORT`, `ORDER_PORT`, `INVENTORY_PORT`, `NOTIFICATION_PORT` | 8081, 8082, 8083, 8084, 8087 | each service, for its own port |
| `CATALOG2_PORT` | 8091 | the second catalogue instance, and the gateway's canary route |
| `CONFIG_PORT` | 8888 | config-server, and every other process to find it |
| `DISCOVERY_PORT` | 8761 | discovery-server, and every other process to find it |
| `MYSQL_PORT` | 3306 | `compose.yaml` (the port published on your machine) and the five services |
| `REDIS_PORT`, `REDIS_HOST` | 6379, `localhost` | `compose.yaml` (the port) and api-gateway |
| `CONFIG_GIT_URI` | the folder `local-config-repo` of the project | config-server |
| `ENCRYPT_KEY` | `shopcentral-classroom-key-not-a-secret`, set by the run scripts | config-server |
| `RUN_ARGS` | empty | the scripts: arguments for every process they start |
| `START` | empty: everything | the scripts: the processes to start |
| `JVM_ARGS` | `-Xmx256m` | the scripts: options for every JVM they start |

```
macOS, Linux:    export GATEWAY_PORT=18080 REDIS_PORT=16379 MYSQL_PORT=13306
                 ./run.sh

PowerShell:      $env:GATEWAY_PORT=18080; $env:REDIS_PORT=16379; $env:MYSQL_PORT=13306
                 .\run.cmd
```

Set them **once per terminal window, in every terminal you use for running the system or a script**
(`trace` reads `GATEWAY_PORT`; `docker compose exec` needs nothing), and change the `@host` lines at the top
of the files in the `http/` folders and the `…Url` variables of the Postman environment to match.

**What is already there.** So that the labs stay on today's subject, the starter has:

- **notification-service, complete**: the module, its database migration, its tests and its request file
  (`notification-service/http/notifications.http`). In order-service, the adapter that tells it of every
  order (`NotifyingOrderEventPublisher`). In the gateway, the route `notification`, for reading only. Lab 5
  reads these.
- **Redis** in `compose.yaml`, the Redis starter in the gateway's POM, and `spring.data.redis.*` in the
  gateway's `application.yml`, with timeouts of half a second.
- For Lab 1: `CorsProperties`, and the settings `shopcentral.gateway.cors.*` in `config-repo/api-gateway.yml`.
- For Lab 2: `RateLimitProperties`, the settings `shopcentral.gateway.rate-limit.*`, **the Lua script**
  (`api-gateway/src/main/resources/ratelimit/token-bucket.lua`: you read it, you do not type it), the
  constructor of `RedisRateLimiter`, and the shell of `RateLimitFilter`.
- For Lab 3: the Resilience4j starter in the gateway's POM, the two `disable-*` switches and the Actuator
  endpoints in `config-repo/api-gateway.yml`, and the signature of `StockFallbackController`.
- For Lab 4: a column `request_id` in `orders.order_attempts` (migration `V3`) and in
  `notification.order_confirmations`, and the scripts `trace.sh` and `trace.cmd`.
- The gateway's logging filter of this morning writes `answered by the gateway` for a request that no
  service saw (a preflight, a `429`, a fallback), and `no route` only for a `404`.
- `docs/gateway.md` (its last sections describe today's edge) and `docs/camel-seams.md` (the reading of
  Lab 5).

**Finding your way.** The starter has `TODO(lab-x.y)` comments, x the lab and y the step. IntelliJ IDEA lists
them under *View → Tool Windows → TODO*; in VS Code search for `TODO(lab-`.

**For the trainer: the clock.** Lab minutes include the few minutes of teaching from the study notes that
open each lab.

| Time | Block |
|---|---|
| 11:40 | Opening: what an edge is for; the feature brief (5) |
| 11:45 | Lab 1 (15) |
| 12:00 | Lab 2 (25) |
| 12:25 | Lab 3 (15) |
| 12:40 | **Break.** The three labs with code are done: the build is green and the system is running |
| 12:55 | Lab 4 (30) |
| 13:25 | Lab 5 (10) |
| 13:35 | Ship it and wrap-up (10) |
| 13:45 | The day's checkpoint |

The break comes 60 minutes into the session, after Lab 3. Labs 2 and 3 are the tight ones. If the room is
behind at 12:20, do the Redis-down part of Lab 2's Verify on the trainer's screen. If Lab 3's tests are green
at 12:40 but the running system has not been tried, take the break and do Lab 3's Verify first thing
afterwards: Lab 4 writes no code and has the room. "The whole system on one page" in the study notes is the
closing slide of the Spring Cloud half: show it at 13:35.

## Lab 1 · CORS once, at the edge (15 min)

### Problem

A front-end developer starts a storefront on `http://localhost:3000` and calls the API on
`http://localhost:8080`. The browser's console says `blocked by CORS policy`. Ask the gateway what the
browser asked, before a `POST` of an order:

```
curl -i -X OPTIONS http://localhost:8080/api/orders -H "Origin: http://localhost:3000" -H "Access-Control-Request-Method: POST" -H "Access-Control-Request-Headers: content-type"
```

```
HTTP/1.1 200
X-Request-Id: baf616af-37d5-4783-b70b-7a5ea4620c01
Allow: GET, HEAD, PATCH, POST, PUT, DELETE, OPTIONS
Content-Length: 0
```

A `200`, and not one `Access-Control-` header: to a browser that is a refusal. The gateway answered it
without asking anyone (its log line says `answered by the gateway`), because no CORS rule exists yet: the
answer is Spring's default for an `OPTIONS` request, and nothing in it allows the shop's origin. The tempting
fix is `@CrossOrigin` on each controller, in five services; and a browser never sees those, because the
preflight stops at the gateway.

### Concept

CORS is the browser asking the server which origins may read its answers; before a JSON `POST` it asks with
a preflight `OPTIONS` request. Browsers talk only to the gateway, so the gateway answers, for every route,
with Spring's `CorsFilter`, placed after the logging filter and before the rate limiter. Recap in
[Study notes §1 · CORS](#1--cors-what-the-browser-does-and-why-once-at-the-edge).

### Steps

Read first. In `config-repo/api-gateway.yml`, the block `shopcentral.gateway.cors`: two origins, four
methods, three request headers, three exposed headers, thirty minutes. In
`api-gateway/src/main/java/com/shopcentral/gateway/cors/CorsProperties.java`, the record those settings are
bound to. Then open `EdgeCors.java` beside it: a class that is nothing yet, with the constant `ORDER`. The
request-id filter has `RequestIdFilter.ORDER`, this morning's logging filter is one later, and this is one
later again.

1. **`TODO(lab-1.1)` The filter.** In `EdgeCors.java`, add three imports, replace the TODO comment and the
   line `public class EdgeCors {` with the two lines of the second block, and put the constructor and
   `getOrder` of the third block below the constant `ORDER`. Spring Boot registers every `Filter` bean with
   the servlet container, at the order the bean reports.

   ```java
   import org.springframework.core.Ordered;
   import org.springframework.stereotype.Component;
   import org.springframework.web.filter.CorsFilter;
   ```

   ```java
   @Component
   public class EdgeCors extends CorsFilter implements Ordered {
   ```

   ```java
       public EdgeCors(CorsProperties properties) {
           super(source(properties));
       }

       @Override
       public int getOrder() {
           return ORDER;
       }
   ```

2. **`TODO(lab-1.2)` The rules.** In the method `source`, below the line that creates `rules`, replace the
   TODO comment with five lines:

   ```java
           rules.setAllowedOrigins(properties.allowedOrigins());
           rules.setAllowedMethods(properties.allowedMethods());
           rules.setAllowedHeaders(properties.allowedHeaders());
           rules.setExposedHeaders(properties.exposedHeaders());
           rules.setMaxAge(properties.maxAge());
   ```

3. **`TODO(lab-1.3)` The same rules for every route.** Replace the second TODO comment of the method,
   between the line that creates `source` and the `return`, with one line. This is the "once":

   ```java
           source.registerCorsConfiguration("/api/**", rules);
   ```

4. **Enable the test.** In `api-gateway/src/test/java/com/shopcentral/gateway/cors/CorsTest.java`, delete
   the line `@Disabled("enable in Lab 1")` and its import, and run the class:

   ```
   ./mvnw test -pl api-gateway -am -Dtest=CorsTest -Dsurefire.failIfNoSpecifiedTests=false
   ```

5. **Restart the gateway**, as described in [Before the session](#before-the-session), and wait ten seconds.

### Verify

**The test:**

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 5.106 s -- in com.shopcentral.gateway.cors.CorsTest
[INFO] BUILD SUCCESS
```

Read the six test names: they are the specification of the edge's CORS.

**The preflight again**, the first request of `api-gateway/http/edge.http` or the `curl` line of the Problem:

```
HTTP/1.1 200
X-Request-Id: 8a9b5286-6c97-44c0-aad4-5ef08ec38722
Vary: Origin
Vary: Access-Control-Request-Method
Vary: Access-Control-Request-Headers
Access-Control-Allow-Origin: http://localhost:3000
Access-Control-Allow-Methods: GET,POST,PUT,DELETE
Access-Control-Allow-Headers: content-type
Access-Control-Expose-Headers: X-Request-Id, Location, Retry-After
Access-Control-Max-Age: 1800
Content-Length: 0
```

**A real request of that page** is forwarded, and its answer may be read:

```
curl -i http://localhost:8080/api/stores/in -H "Origin: http://localhost:3000"
```

```
HTTP/1.1 200
X-Request-Id: f862a2ad-e3c8-46d6-97ef-2e3360ec3892
Vary: Origin
Access-Control-Allow-Origin: http://localhost:3000
Access-Control-Expose-Headers: X-Request-Id, Location, Retry-After
x-served-by: catalog-service:8081
Content-Type: application/json

{"key":"in","name":"ShopCentral India","countryCode":"IN","currencyCode":"INR"}
```

**A page from somewhere else:**

```
curl -i http://localhost:8080/api/stores/in -H "Origin: https://elsewhere.example"
```

```
HTTP/1.1 403
X-Request-Id: d32d3f3d-e699-4091-ad02-95f161aa804a
Vary: Origin
Transfer-Encoding: chunked

Invalid CORS request
```

**Who answered?** The gateway's log has the four requests, and catalog-service saw one of them
(`grep -h "gateway.routes" logs/api-gateway.log`, Windows `findstr /C:"gateway.routes" logs\api-gateway.log`):

```
… [8a9b5286-…] gateway.routes : OPTIONS /api/orders -> answered by the gateway -> 200 (0 ms)
… [f862a2ad-…] gateway.routes : GET /api/stores/in -> route catalog -> http://localhost:8081/api/stores/in -> 200 (64 ms)
… [d32d3f3d-…] gateway.routes : GET /api/stores/in -> answered by the gateway -> 403 (0 ms)
```

The preflight is still answered at the edge, now with the headers the browser needs. And a
request without `Origin`, which is every `curl` line of the last five days, is answered as before, without
an `Access-Control-Allow-Origin`.

### Watch out

- **The `403` is plain text**, `Invalid CORS request`, not a problem document. The filter answers before
  Spring MVC and the error contract are reached. It does carry `X-Request-Id`, because the request-id filter
  is further out.
- **A missing `@Component`** compiles and changes nothing: the preflight still reaches order-service.
- **`"/api/*"` instead of `"/api/**"`** covers `/api/products` and not `/api/products/cotton-kurta`.
  `CorsTest.everyRouteHasTheSameRules` catches it.
- **The preflight's answer echoes the header that was asked for**, `content-type`, not the configured
  list of three. A browser asks about the headers of one request and is told about those. Ask for one that
  is not allowed (`Access-Control-Request-Headers: x-admin`) and the answer is the `403`.
- **A method that is not listed** (`Access-Control-Request-Method: PATCH`) is refused in the preflight,
  although order-service's own answer to `OPTIONS` listed `PATCH`. The edge decides.
- **`curl` does not enforce any of this.** The second `curl` got its answer because the *server* allowed
  the origin; a browser would also have accepted it. The third was refused by the server. What you cannot
  see with `curl` is the browser discarding an answer.
- **Do not add `@CrossOrigin` in a service "to be safe".** Two components would then answer the same
  question, and an answer that ends up with `Access-Control-Allow-Origin` twice is refused by browsers.

### Challenge

The front-end team adds a second tool, on `http://localhost:4200`. Add that origin to
`shopcentral.gateway.cors.allowed-origins` in **`local-config-repo/api-gateway.yml`**, commit
(`git -C local-config-repo commit -am "A third origin"`), and tell the gateway:
`curl -X POST http://localhost:8080/actuator/refresh`. The answer is
`["config.client.version","shopcentral.gateway.cors.allowed-origins[2]"]`: the gateway has seen the change.
Send a preflight from the new origin: `403`. Give the two reasons, both from Day 5's refresh lab, and say
what it would take to make the list of origins changeable at run time. Then decide whether it should be.
Undo it with `git -C local-config-repo revert --no-edit HEAD`.

### In the real world

The list of origins is short and exact: the production storefront, the staging one, the developers' ports,
each environment with its own list, which is why it lives in the configuration repository and not in code.
Teams that serve the storefront and the API from the same origin (the gateway or a CDN in front routes
`/api` to the API and everything else to the front end) have no CORS at all, and many choose that layout
for exactly this reason. Where cookies carry the session, `Access-Control-Allow-Credentials` comes in and
wildcards go out. And when "it works in Postman and not in the browser" is reported, the cause is CORS
nine times out of ten: Postman is not a browser.

## Lab 2 · Rate limiting with Redis (25 min)

### Problem

Anybody can send the gateway as many requests as a loop can produce, and every one of them is forwarded:

```
for i in $(seq 1 16); do curl -s -o /dev/null -w "%{http_code} " -H "X-Client-Id: lab-1" localhost:8080/api/stores/in; done
```

```
200 200 200 200 200 200 200 200 200 200 200 200 200 200 200 200
```

Sixteen here; sixteen thousand from a scraper, and each costs a gateway thread, a catalogue thread and a
database query. order-service has a rate limiter since Day 5, but it counts all callers together, per
instance, and only checkouts. Nothing limits *one client*.

### Concept

A token bucket per client: ten tokens, five back per second, one per request, `429` when it is empty. The
bucket lives in Redis so that every gateway instance counts on the same one, and a Lua script reads and
writes it in one step. When Redis does not answer, the limiter fails open: requests pass, and the log says
so. Recap in
[Study notes §2 · Rate limiting](#2--rate-limiting-the-token-bucket-redis-the-key-and-failing-open).

### Steps

Read first, three files, two minutes. `config-repo/api-gateway.yml`, the block `rate-limit`: the two
numbers, and `redis-pause`. `RateLimitProperties.java` in
`api-gateway/src/main/java/com/shopcentral/gateway/ratelimit/`: a class with setters, so a refresh can
change the limits (Day 5). `RedisRateLimiter.java` beside it: the record `Decision`, the field
`pausedUntil`, and the constructor that loads the script.

1. **Read the script**, `api-gateway/src/main/resources/ratelimit/token-bucket.lua`. Do not type it. Find
   five things in it: where the time comes from (not from the gateway); what a bucket that does not exist
   yet is taken to hold; the line that refills; the three values it returns; and the time to live it sets.

2. **`TODO(lab-2.2)` Ask Redis.** In `RedisRateLimiter`, replace the whole body of `tryTake` (the two TODO
   comments and the `return` line) with the lines of this step and the next; this is the first half. The
   key is the prefix plus the client; the two arguments are strings, because that is what Redis passes to a
   script.

   ```java
           if (!properties.isEnabled() || System.nanoTime() - pausedUntil.get() < 0) {
               return Decision.NOT_COUNTED;
           }
           try {
               List<Long> answer = redis.execute(script, List.of(properties.getKeyPrefix() + client),
                       Integer.toString(properties.getReplenishRate()),
                       Integer.toString(properties.getBurstCapacity()));
               if (answer == null || answer.size() != 3) {
                   throw new IllegalStateException("unexpected answer from the token bucket script: " + answer);
               }
               return new Decision(answer.get(0) == 1L, answer.get(1), Duration.ofMillis(answer.get(2)));
   ```

3. **`TODO(lab-2.3)` Fail open.** The second half: whatever goes wrong with Redis, the request passes. The
   pause keeps a dead Redis from costing every request a timeout, and makes the warning appear once per
   pause and not once per request.

   ```java
           } catch (RuntimeException redisFailed) {
               pausedUntil.set(System.nanoTime() + properties.getRedisPause().toNanos());
               log.warn("Rate limit NOT applied: Redis did not answer ({}). Every request passes uncounted for {} s",
                       redisFailed.getMessage(), properties.getRedisPause().toSeconds());
               return Decision.NOT_COUNTED;
           }
   ```

4. **`TODO(lab-2.4)` Only the shop's API.** In `RateLimitFilter.java`, replace the TODO comment. The
   gateway's own Actuator is not limited, or the run script's health check and your monitoring would spend
   tokens.

   ```java
       /** Only the shop's API is limited; the gateway's own Actuator is not. */
       @Override
       protected boolean shouldNotFilter(HttpServletRequest request) {
           return !request.getRequestURI().startsWith("/api/");
       }
   ```

5. **`TODO(lab-2.5)` A token, or `429`.** Replace the body of `doFilterInternal` (the TODO comment and the
   one line below it). A servlet filter is outside Spring MVC, so throwing would not reach the error
   contract; handing the exception to MVC's resolver produces the same `429` problem document, with
   `Retry-After`, that order-service's limiter produces.

   ```java
           RedisRateLimiter.Decision decision = limiter.tryTake(clientOf(request));
           if (decision.remaining() >= 0) {
               response.setHeader(REMAINING_HEADER, Long.toString(decision.remaining()));
           }
           if (decision.allowed()) {
               chain.doFilter(request, response);
               return;
           }
           errors.resolveException(request, response, null, new TooManyRequestsException(
                   "Too many requests from this client; try again shortly", decision.retryAfter()));
   ```

6. **`TODO(lab-2.6)` The key.** Replace the body of `clientOf` (the TODO comment and the `return` line).
   Read the class comment above first: the header is a classroom aid.

   ```java
           String named = request.getHeader(CLIENT_HEADER);
           return named != null && named.matches("[A-Za-z0-9._-]{1,64}") ? "client:" + named
                   : "address:" + request.getRemoteAddr();
   ```

7. **Enable the tests.** Delete `@Disabled("enable in Lab 2")` and its import in `RateLimitTest.java` and
   `RedisDownTest.java` (`api-gateway/src/test/java/com/shopcentral/gateway/ratelimit/`), and run both:

   ```
   ./mvnw test -pl api-gateway -am -Dtest='RateLimitTest,RedisDownTest' -Dsurefire.failIfNoSpecifiedTests=false
   ```

   PowerShell: `.\mvnw.cmd test -pl api-gateway -am "-Dtest=RateLimitTest,RedisDownTest" "-Dsurefire.failIfNoSpecifiedTests=false"`.

8. **Restart the gateway**, and wait ten seconds.

### Verify

**The tests:**

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 8.865 s -- in com.shopcentral.gateway.ratelimit.RateLimitTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.353 s -- in com.shopcentral.gateway.ratelimit.RedisDownTest
[INFO] BUILD SUCCESS
```

`RateLimitTest.twoGatewayInstancesShareOneBucket` is the argument for Redis as a test: two limiters, eight
attempts, four allowed.

**One request**, and the answer says what is left:

```
curl -i -H "X-Client-Id: lab-1" http://localhost:8080/api/stores/in
```

```
HTTP/1.1 200
X-Request-Id: 5ca48599-26c6-42f2-a7da-f2f1d4664f21
X-RateLimit-Remaining: 9
x-served-by: catalog-service:8081
```

**Sixteen in a row**, the loop of the Problem. In PowerShell (not run by the authors):
`1..16 | ForEach-Object { curl.exe -s -o NUL -w "%{http_code} " -H "X-Client-Id: lab-1" http://localhost:8080/api/stores/in }`.
Without a shell: the request *Rate limit: send twelve times* of the Postman folder in the Collection Runner,
16 iterations, no delay. Clicking *Send* by hand is not fast enough to empty a bucket that gets five tokens
back every second; work out why from the two numbers.

```
200 200 200 200 200 200 200 200 200 200 429 429 200 429 429 429
```

Ten pass: the burst. Then refusals, and one `200` among them: the loop takes about 200 ms for those
requests, and in 200 ms one token comes back. Your pattern after the tenth will differ. The status line
and the two headers of the ninth to twelfth answers of such a run (`curl -i` shows them):

```
HTTP/1.1 200     X-RateLimit-Remaining: 1
HTTP/1.1 200     X-RateLimit-Remaining: 0
HTTP/1.1 429     X-RateLimit-Remaining: 0     Retry-After: 1
HTTP/1.1 429     X-RateLimit-Remaining: 0     Retry-After: 1
```

**Another client** has a bucket of its own, full while `lab-1` is empty: the request "Another client" of
`edge.http`, or `curl -i -H "X-Client-Id: lab-2" http://localhost:8080/api/stores/in`, answers `200` with
`X-RateLimit-Remaining: 9`.

**A refused request, whole** (run the loop and send one more at once):

```
HTTP/1.1 429
X-Request-Id: b31f9f24-a217-46d1-8a53-dbda4a2e2bcf
X-RateLimit-Remaining: 0
Retry-After: 1
Content-Type: application/problem+json

{"detail":"Too many requests from this client; try again shortly","instance":"/api/stores/in","status":429,"title":"Too Many Requests","type":"https://api.shopcentral.example/problems/too-many-requests","requestId":"b31f9f24-a217-46d1-8a53-dbda4a2e2bcf"}
```

The gateway's log says `GET /api/stores/in -> answered by the gateway -> 429 (1 ms)`, and
`logs/catalog-service.log` has no line for it.

**The key in Redis.** Run the loop once more, send one request as `lab-2` and one without the header, and,
within two seconds:

```
docker compose exec redis redis-cli KEYS "shopcentral:rate:*"
docker compose exec redis redis-cli HGETALL shopcentral:rate:client:lab-1
docker compose exec redis redis-cli PTTL shopcentral:rate:client:lab-1
```

```
shopcentral:rate:address:0:0:0:0:0:0:0:1
shopcentral:rate:client:lab-1
shopcentral:rate:client:lab-2
tokens
0.01
at
1795859745920
2704
```

One hash per client: the tokens left (a fraction: a hundredth of a token had come back) and the instant in
milliseconds at which they were counted, by Redis's clock. 2,704 ms to live: a full bucket needs
10 / 5 = 2 seconds to refill, plus one. Ask again three seconds later and the keys are gone. The first key
is every request that did not name itself: the address of `localhost`, in its IPv6 spelling.

**Redis down.** Stop it, send the loop, look at the gateway's health and its log:

```
docker compose stop redis
for i in $(seq 1 16); do curl -s -o /dev/null -w "%{http_code} " -H "X-Client-Id: lab-1" localhost:8080/api/stores/in; done
curl http://localhost:8080/actuator/health
grep -h "Rate limit NOT applied" logs/api-gateway.log        (Windows: findstr /C:"Rate limit NOT applied" logs\api-gateway.log)
```

```
200 200 200 200 200 200 200 200 200 200 200 200 200 200 200 200
{…,"status":"UP"}
… WARN … c.s.gateway.ratelimit.RedisRateLimiter   : Rate limit NOT applied: Redis did not answer (Redis exception; the text in the brackets varies, for example `Redis command timed out`). Every request passes uncounted for 10 s
```

Sixteen requests, one warning, no `X-RateLimit-Remaining` on any answer, and the gateway is `UP`. The
request that meets the dead Redis pays for it: 0.57 s in our run, the half second of the Redis client's
timeout. The others took milliseconds, because for ten seconds Redis was not asked. Keep sending for half a
minute and there is one warning per ten seconds. Now bring Redis back, wait ten seconds, and send the loop
again:

```
docker compose start redis
```

```
200 200 200 200 200 200 200 200 200 200 200 429 429 429 429 429
```

Nothing was restarted and nothing was told: the next question after the pause got an answer.

### Watch out

- **The order of the filters is the lesson.** `RateLimitFilter.getOrder()` is `EdgeCors.ORDER + 1`. A
  preflight is answered by the CORS filter and never gets here, so it costs no token
  (`RateLimitTest.preflightsAndActuatorCostNoToken`). The logging filter is outside both, which is why a
  `429` has a line in the log.
- **`0:0:0:0:0:0:0:1` is you.** `curl` to `localhost` connects over IPv6. Every request without
  `X-Client-Id` on your machine shares that bucket: your browser, Postman, the trace script of Lab 4.
- **`X-Client-Id` is a classroom aid.** Anybody can send any value, so a client that wants more requests
  invents a name per request. It is here because in a classroom everybody has the same address. A real key
  is one the client cannot choose.
- **The catch is for `RuntimeException`, not for a Redis exception type.** A connection failure, a timeout,
  a script error and an unexpected answer all end the same way: the request passes. For a limit that
  protects capacity, that is the intention.
- **Without the pause** every request would wait half a second for Redis. Remove the `pausedUntil.set` line
  in your head: sixteen requests, eight seconds, sixteen warnings.
- **`management.health.redis.enabled: false`** in `config-repo/api-gateway.yml` is part of failing open.
  With Redis's health indicator on, a stopped Redis turns the gateway's health `DOWN`, and the next thing
  that reads it takes a working gateway out of service.
- **The bucket counts all routes together.** Sixteen requests to `/api/stores/in` leave nothing for
  `/api/orders`. A limit per route is a second bucket with the route in its key.
- **`KEYS` is for a classroom.** It walks every key of the server. On a real Redis use `SCAN`.
- **order-service's own limiter is still there**: ten checkouts a second for all callers together. A `429`
  from it carries `x-served-by: order-service`; one from the gateway has no such header.
- **Forgot to restart the gateway?** No `X-RateLimit-Remaining` on the answer. The JAR is Lab 1's.

### Challenge

Change the limit while the gateway runs. In **`local-config-repo/api-gateway.yml`**, set `burst-capacity: 3`,
commit, and `curl -X POST http://localhost:8080/actuator/refresh`. The answer names
`shopcentral.gateway.rate-limit.burst-capacity`, and six requests in a row now give
`200 200 200 429 429 429`. No restart. Why did this refresh work when the one of Lab 1's Challenge did not?
Then, in a Redis prompt, watch a bucket empty and expire: `docker compose exec redis redis-cli`, and
`HGETALL shopcentral:rate:client:lab-1` between requests. Revert the commit and refresh again.

### In the real world

Limits are rarely one number. An anonymous address gets a small bucket, a logged-in customer a larger one, a
partner's API key the bucket its contract says, and expensive routes (search, checkout, login) get buckets
of their own. In front of the gateway there is usually another limiter still, at the CDN or the cloud load
balancer, that deals with floods before they reach any JVM; the gateway's limit is about fairness between
legitimate clients. Whether a limiter may fail open is asked in every design review, and the answer for a
login endpoint differs from the answer for a product list. And Redis for this purpose is run without
persistence but with a replica: losing the buckets costs nothing, losing the node costs the limit.

## Lab 3 · A circuit breaker and fallback at the gateway (15 min)

### Problem

A product page shows a stock badge, from `GET /api/stock/{sku}`, the route with the rewritten path of this
morning. Make inventory-service fail, with the request "inventory-service fails every request" of
`api-gateway/http/edge.http` or

```
curl -X POST -H "Content-Type: application/json" -d '{"failureRate": 100}' http://localhost:8084/actuator/faults
```

and ask for the badge, `curl -i http://localhost:8080/api/stock/KURTA-M`:

```
HTTP/1.1 500
X-Gateway-Route: stock
Content-Type: application/problem+json

{"detail":"Something went wrong on our side","instance":"/api/inventory/stock/KURTA-M","status":500,"title":"Internal Server Error","type":"https://api.shopcentral.example/problems/internal-error","requestId":"8509cd40-63e7-4839-8781-c70f113b2987"}
```

The gateway passes the failure on faithfully, and a product page that could have shown a product without a
badge shows an error instead. Every such request also still travels to a service that is known to be
failing. Switch the fault off again: `curl -X DELETE http://localhost:8084/actuator/faults`.

### Concept

The gateway's `CircuitBreaker` filter puts a Resilience4j breaker around one route and, when the call fails
or the breaker is open, forwards the request inside the gateway to a fallback. A fallback is right for a
read with an honest substitute, "stock not known"; the checkout's answer to a missing inventory-service
stays in order-service, where Day 5 put it. Recap in
[Study notes §3 · A circuit breaker and a fallback at the gateway](#3--a-circuit-breaker-and-a-fallback-at-the-gateway).

### Steps

Read first. In `config-repo/api-gateway.yml`: `circuitbreakers` in the list of Actuator endpoints, and the
two switches `disable-thread-pool` and `disable-time-limiter` with the comment that says why they are the
same as in order-service. In `api-gateway/pom.xml`: `spring-cloud-starter-circuitbreaker-resilience4j`.

1. **`TODO(lab-3.1)` The filter on the route.** In `api-gateway/src/main/resources/application.yml`, in the
   route `stock`, replace the TODO comment. First in the list of filters: it has to be around the two below
   it. Mind the indentation: `args` is under `name`, not under the dash.

   ```yaml
                   - name: CircuitBreaker
                     args:
                       id: stock
                       fallbackUri: forward:/fallback/stock
                       statusCodes: 500, 502, 503, 504
   ```

2. **`TODO(lab-3.2)` The breaker's settings.** In `config-repo/api-gateway.yml`, replace the TODO comment.
   The same kind of block as order-service's on Day 5, with one difference worth a look: a call slower than
   one second counts as slow.

   ```yaml
   resilience4j:
     circuitbreaker:
       instances:
         # The breaker of the route "stock" (GET /api/stock/{sku}).
         stock:
           sliding-window-type: COUNT_BASED
           sliding-window-size: 10
           minimum-number-of-calls: 4
           failure-rate-threshold: 50
           slow-call-duration-threshold: 1s
           slow-call-rate-threshold: 100
           wait-duration-in-open-state: 10s
           automatic-transition-from-open-to-half-open-enabled: true
           permitted-number-of-calls-in-half-open-state: 2
           register-health-indicator: true
           event-consumer-buffer-size: 20
   ```

3. **`TODO(lab-3.3)` The fallback.** In
   `api-gateway/src/main/java/com/shopcentral/gateway/fallback/StockFallbackController.java`, replace the
   TODO comment and the `return` line. It is an ordinary controller of the gateway; the filter forwards to
   it, and a forward keeps the path that was asked for in a request attribute.

   ```java
           // A forward keeps the path that was asked for in this attribute: /api/stock/KURTA-M.
           Object asked = request.getAttribute("jakarta.servlet.forward.request_uri");
           String path = asked != null ? asked.toString() : request.getRequestURI();
           String sku = path.substring(path.lastIndexOf('/') + 1);
           log.warn("Fallback for {}: inventory-service did not answer, the stock of {} is reported as not known",
                   path, sku);
           Map<String, Object> body = new LinkedHashMap<>();
           body.put("sku", sku);
           body.put("available", null);
           body.put("known", false);
           return ResponseEntity.ok().header("X-Fallback", "stock").body(body);
   ```

4. **`TODO(lab-3.4)` The same route in Java.** This morning's Lab 4 declared every route a second time in
   `api-gateway/src/main/java/com/shopcentral/gateway/routes/JavaRoutes.java`, and the two declarations are
   kept equal by the same tests. In the method `stock()`, replace the TODO comment, and add the static
   import beside the others:

   ```java
   import static org.springframework.cloud.gateway.server.mvc.filter.CircuitBreakerFilterFunctions.circuitBreaker;
   ```

   ```java
                   .filter(circuitBreaker(breaker -> breaker.setId("stock")
                           .setFallbackUri("forward:/fallback/stock")
                           .setStatusCodes("500", "502", "503", "504")))
   ```

5. **Enable the tests.** Delete `@Disabled("enable in Lab 3")` and its import in `StockFallbackTest.java`
   and `StockFallbackInJavaTest.java` (`api-gateway/src/test/java/com/shopcentral/gateway/fallback/`). Both
   run the five tests of `StockFallbackContract`:

   ```
   ./mvnw test -pl api-gateway -am -Dtest='StockFallback*Test' -Dsurefire.failIfNoSpecifiedTests=false
   ```

   PowerShell: `.\mvnw.cmd test -pl api-gateway -am "-Dtest=StockFallback*Test" "-Dsurefire.failIfNoSpecifiedTests=false"`.

6. **The new settings into the served repository, then restart the gateway.** Step 2 changed `config-repo/`;
   the config server serves `local-config-repo/`:

   ```
   ./config-repo.sh --reset                                    (Windows: .\config-repo.cmd --reset)
   ```

   Then restart the gateway and wait ten seconds.

### Verify

**The tests:**

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 7.186 s -- in com.shopcentral.gateway.fallback.StockFallbackTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 1.444 s -- in com.shopcentral.gateway.fallback.StockFallbackInJavaTest
[INFO] BUILD SUCCESS
```

**While inventory-service is well**, the route is an ordinary route, and the breaker has seen one call
(`curl http://localhost:8080/api/stock/KURTA-M`, then `curl http://localhost:8080/actuator/circuitbreakers`):

```
{"sku":"KURTA-M","onHand":40,"reserved":0,"available":40}
{"circuitBreakers":{"stock":{"bufferedCalls":1,"failedCalls":0,"failureRate":"-1.0%","failureRateThreshold":"50.0%","notPermittedCalls":0,"slowCallRate":"-1.0%","slowCallRateThreshold":"100.0%","slowCalls":0,"slowFailedCalls":0,"state":"CLOSED"}}}
```

**Switch the fault on** (the `curl` line of the Problem) and ask for the badge:

```
curl -i http://localhost:8080/api/stock/KURTA-M
```

```
HTTP/1.1 200
X-Request-Id: e9cce88a-5410-42d7-aba9-c30442cba278
X-RateLimit-Remaining: 9
X-Fallback: stock
Content-Type: application/json

{"sku":"KURTA-M","available":null,"known":false}
```

A `200` the page can use, and a header that says it is a substitute. **Send it four more times**, five in
all, and look at the breaker:

```
{"circuitBreakers":{"stock":{"bufferedCalls":4,"failedCalls":3,"failureRate":"75.0%","failureRateThreshold":"50.0%","notPermittedCalls":2,"slowCallRate":"0.0%","slowCallRateThreshold":"100.0%","slowCalls":0,"slowFailedCalls":0,"state":"OPEN"}}}
```

Read the numbers against what you sent. Four calls were counted: the good one from before the fault, and
three failures. Four is the minimum, three of four is over the threshold of 50%, so the breaker opened
after your third failing request. Your fourth and fifth were **not permitted**: answered by the fallback
without inventory-service being asked, in 3 ms each in our run. inventory-service was asked three times,
not five. (Without the good call first, it takes four failures: `"failedCalls":4`,
`"failureRate":"100.0%"`, `"notPermittedCalls":1`.)

The gateway's log has a warning per fallback, and the route's line says who answered:

```
… WARN … c.s.g.fallback.StockFallbackController   : Fallback for /api/stock/KURTA-M: inventory-service did not answer, the stock of KURTA-M is reported as not known
… INFO … gateway.routes                           : GET /api/stock/KURTA-M -> answered by the gateway -> 200 (2 ms)
```

**The other route to the same service** has no breaker and no fallback:

```
curl -i http://localhost:8080/api/inventory/stock/KURTA-M
```

```
HTTP/1.1 500
```

**And the gateway's health** stays `UP`, with the open breaker in its details
(`curl http://localhost:8080/actuator/health`): `"stock":{"details":{…,"state":"OPEN"},"status":"CIRCUIT_OPEN"}`
inside, `"status":"UP"` at the end.

**Recovery.** Switch the fault off, wait ten seconds, and look at the state before and between two requests:

```
curl -X DELETE http://localhost:8084/actuator/faults
```

```
"state":"HALF_OPEN"          ten seconds after the breaker opened, by itself
"state":"HALF_OPEN"          after one request, answered by inventory-service
"state":"CLOSED"             after the second
```

After closing, the counters start from zero: `"bufferedCalls":0`.

### Watch out

- **Without `statusCodes` the fallback never happens for a `500`.** An answer with status 500 is an answer.
  Only a refused connection or a timeout is an exception by itself.
- **Forgot `config-repo --reset`, or step 2?** The fallback still works, because it is in the route. The
  breaker then runs with Resilience4j's defaults, which want a hundred calls before they judge: five
  failures leave it `CLOSED`, and inventory-service is asked every time.
- **The breaker remembers the good calls too.** That is why three failures were enough here and four are
  needed after a restart. A rate is over the window, not over "the failures".
- **The fallback is counted by the rate limiter**: the answer has `X-RateLimit-Remaining`. The request came
  from outside and took a token before the route was reached.
- **The two `disable-*` switches** keep the forwarded call on the request's thread. Without
  `disable-thread-pool` the call runs on another thread, where the logging context is empty and the request
  id is not put on the forwarded request; without `disable-time-limiter` Spring Cloud CircuitBreaker cuts
  every call off after one second of its own.
- **`/fallback/stock` is an ordinary path of the gateway.** `curl http://localhost:8080/fallback/stock`
  answers `{"sku":"stock","available":null,"known":false}`. It is not under `/api`, so no route, no CORS
  rule and no rate limit applies to it; in production the load balancer in front would not pass it.
- **The breaker's state is in the gateway's memory.** A restart closes it; a second gateway instance has
  its own.
- **Two breakers now guard calls to inventory-service**, this one and order-service's. They share nothing.
  `http://localhost:8083/actuator/circuitbreakers` was `CLOSED` all through this lab: nobody checked out.
- **Indentation in step 1.** `args` belongs to the list item that `name` opens. `StockFallbackTest` tells
  you within seconds whether the route is what you meant; a gateway that does not start tells you after a
  minute.

### Challenge

A service that is slow is worse for a gateway than one that fails. Predict what five requests for the
badge do after

```
curl -X POST -H "Content-Type: application/json" -d '{"delayMs": 2000}' http://localhost:8084/actuator/faults
```

and then send them, timing each (`curl -s -w "   %{http_code} in %{time_total} s\n" http://localhost:8080/api/stock/KURTA-M`).
Which answers are real, how long does each take, and what does `/actuator/circuitbreakers` show in
`slowCalls` and `failedCalls`? Which setting of step 2 decided it? Then say what a shopper sees during the
first eight seconds, and name two ways to make that shorter. Switch the fault off afterwards.

### In the real world

Fallbacks at an edge are used sparingly and for reads: a badge, a recommendation strip, a count. Each is
agreed with whoever builds the page, because the page has to know what `"known": false` means and draw
something sensible. Many teams prefer to put this logic into a backend-for-frontend, a small service that
composes a page's data and knows the page, and keep the gateway to routing, limits and CORS. Wherever it
lives, the open breaker is an alert: the shoppers see nothing, so the operations team must. And the
fallback is tested like a feature, because it is one that only runs on a bad day.

## Lab 4 · One request followed from the gateway to the database, by its request id (30 min)

### Problem

A shopper writes to support: "I ordered a kurta and a speaker at 16:01 and got no confirmation." Support has
the id their browser was given, `X-Request-Id`. Six processes took part in that checkout, each writes its own
log file, and the order left rows in three databases that do not know of each other. Somebody has to say,
in a few minutes, what happened to that one request, and "look at the order-service log" is not an answer
when the question is about notification-service.

### Concept

One id is born at the gateway, travels on every call as `X-Request-Id`, sits on every log line of every
process, and from today is remembered in two tables. Following a request is searching six files for one
string, then walking from row to row along the ids each service remembers. No new mechanism: this lab uses
what Days 4 to 6 built. Recap in
[Study notes §4 · Tracing one request by its id across processes](#4--tracing-one-request-by-its-id-across-processes).

### Steps

All eight processes have to be running, with MySQL and Redis. After a light start: `./run.sh` (PowerShell:
`Remove-Item Env:START`, then `.\run.cmd`); it starts what is missing. No fault may be switched on in
inventory-service: `curl http://localhost:8084/actuator/faults` shows `"delayMs":0` and `"failureRate":0`.

1. **Read the script before you run it**, `trace.sh` or `trace.cmd`, two minutes. It does three things:
   sends one order through the gateway with a header `X-Request-Id` of its own making; searches the log of
   each process, in the order a checkout travels, for that id in square brackets; and asks MySQL five
   questions. Notice which question uses the request id and which use something found by the previous one.

2. **Run it.**

   ```
   ./trace.sh                                                  (Windows: .\trace.cmd)
   ```

   If this is the first order since the services started, run it twice and read the second: the first
   request through cold JVMs takes seconds, and its trace shows that (see Watch out).

3. **Read the output with these questions**, and write the answers down; the Verify has ours.
   - Which process logged first, and which logged last? Why is the gateway's line *last* in time although
     the gateway saw the request *first*?
   - order-service's lines number the steps of the checkout. Between which two of its lines does each of
     the other services appear?
   - The gateway says how long the request took, and so does order-service. What is the difference, and
     what is it made of?
   - The confirmation was written by notification-service. Is its line before or after the gateway's? What
     does that say about what the shopper waited for?
   - Which of the five result sets were found by the request id, and how were the other three found?

4. **A second order, by hand, under an id you choose.** Use your own name in the id. With `curl` on macOS
   and Linux:

   ```
   curl -i -X POST http://localhost:8080/api/orders -H "Content-Type: application/json" -H "X-Request-Id: hand-1" -d '{"storeKey": "in", "email": "ravi@example.com", "lines": [{"sku": "PAN-26", "quantity": 1}]}'
   ```

   On Windows, or if you prefer: the request under "Lab 4" in `api-gateway/http/edge.http` (its id is
   `edge-trace-1`; change it), or *An order to trace* in the Postman folder. The answer is a `201`; note the
   order number in `location`.

5. **The logs, by hand.** Search every log file for the id in its square brackets:

   ```
   macOS, Linux:    grep -h -F "[hand-1]" logs/*.log
                    grep -c -F "[hand-1]" logs/*.log

   Windows:         findstr /L /C:"[hand-1]" logs\*.log
   ```

   The second `grep` counts per file; `findstr` puts the file name in front of every line, so you can
   count by eye.

6. **The rows, by hand.** Open a MySQL prompt. The course's one database user may read every database,
   which is what makes this possible for a person and is no licence for a service.

   ```
   docker compose exec mysql mysql -ushopcentral -pshopcentral
   ```

   Then five statements, in this order. Replace `hand-1` with your id, and `SC-1003` with the order number
   that the first answer shows in `detail`:

   ```sql
   SELECT id, email, outcome, detail, request_id FROM orders.order_attempts WHERE request_id = 'hand-1';

   SELECT order_number, email, total, status, reservation_id FROM orders.orders WHERE order_number = 'SC-1003';

   SELECT l.sku, l.quantity, l.line_total FROM orders.order_lines l
     JOIN orders.orders o ON o.id = l.order_id WHERE o.order_number = 'SC-1003';

   SELECT id, reference, status FROM inventory.reservations
    WHERE id = (SELECT reservation_id FROM orders.orders WHERE order_number = 'SC-1003');

   SELECT order_number, email, total, sent_at, request_id FROM notification.order_confirmations
    WHERE request_id = 'hand-1';
   ```

   Leave the prompt with `exit`.

7. **Check yourself against the script**: `./trace.sh hand-1` (Windows: `.\trace.cmd hand-1`) sends nothing
   and follows the request you made.

### Verify

**The script's run**, from the authors' machine (the long JSON line is cut by the script):

```
=== POST http://localhost:8080/api/orders   X-Request-Id: trace-160102
HTTP/1.1 201
X-Request-Id: trace-160102
location: /api/orders/SC-1002
x-served-by: order-service:8083
{"orderNumber":"SC-1002","storeKey":"in","email":"asha@example.com","lines":[{"sku":"KURTA-M", …

=== api-gateway: 2 line(s)
16:01:02.156 INFO gateway.routes                           : POST /api/orders -> route order -> http://localhost:8083/api/orders -> 201 (98 ms)
16:01:02.156 INFO http.requests                            : POST /api/orders -> 201 (98 ms)
=== order-service: 6 line(s)
16:01:02.091 INFO c.s.o.checkout.application.CheckoutFlow  : checkout 3ff7fd9f-0163-47e2-bd4c-0e78b3bef92a step 1/4 catalog: store in and 2 SKU(s) are known and on sale
16:01:02.109 INFO c.s.o.checkout.application.CheckoutFlow  : checkout 3ff7fd9f-0163-47e2-bd4c-0e78b3bef92a step 2/4 inventory: reservation e74e0302-8707-4227-9a27-124ed4f97d2d holds the stock
16:01:02.125 INFO c.s.o.checkout.application.CheckoutFlow  : checkout 3ff7fd9f-0163-47e2-bd4c-0e78b3bef92a step 3/4 pricing: 789412 INR to pay
16:01:02.140 INFO c.s.o.checkout.application.CheckoutFlow  : checkout 3ff7fd9f-0163-47e2-bd4c-0e78b3bef92a step 4/4 order: SC-1002 is stored
16:01:02.141 INFO order-events                             : OrderPlaced orderNumber=SC-1002 store=in email=asha@example.com total=789412 INR
16:01:02.155 INFO http.requests                            : POST /api/orders -> 201 (91 ms)
=== catalog-service: 3 line(s)
16:01:02.070 INFO http.requests                            : GET /api/stores/in -> 200 (3 ms)
16:01:02.079 INFO http.requests                            : GET /api/variants/KURTA-M -> 200 (7 ms)
16:01:02.090 INFO http.requests                            : GET /api/variants/SPEAKER-BLK -> 200 (8 ms)
=== inventory-service: 2 line(s)
16:01:02.106 INFO c.s.i.r.application.ReservationService   : Reserved e74e0302-8707-4227-9a27-124ed4f97d2d for 3ff7fd9f-0163-47e2-bd4c-0e78b3bef92a: [Line[sku=KURTA-M, quantity=3], Line[sku=SPEAKER-BLK, quantity=1]]
16:01:02.109 INFO http.requests                            : POST /api/inventory/reservations -> 201 (16 ms)
=== pricing-service: 1 line(s)
16:01:02.124 INFO http.requests                            : POST /api/pricing/quotes -> 200 (12 ms)
=== notification-service: 2 line(s)
16:01:02.147 INFO order-confirmations                      : Confirmation of SC-1002 sent to asha@example.com: 789412 INR to pay
16:01:02.154 INFO http.requests                            : POST /api/notifications/order-placed -> 201 (11 ms)

=== orders.order_attempts: the audit trail remembers the request id
+----+------------------+---------+---------+--------------+
| id | email            | outcome | detail  | request_id   |
+----+------------------+---------+---------+--------------+
|  2 | asha@example.com | PLACED  | SC-1002 | trace-160102 |
+----+------------------+---------+---------+--------------+
=== orders.orders and orders.order_lines: order SC-1002
+--------------+------------------+--------+--------+--------------------------------------+
| order_number | email            | total  | status | reservation_id                       |
+--------------+------------------+--------+--------+--------------------------------------+
| SC-1002      | asha@example.com | 789412 | PLACED | e74e0302-8707-4227-9a27-124ed4f97d2d |
+--------------+------------------+--------+--------+--------------------------------------+
+-------------+----------+------------+
| sku         | quantity | line_total |
+-------------+----------+------------+
| KURTA-M     |        3 |     449700 |
| SPEAKER-BLK |        1 |     499900 |
+-------------+----------+------------+
=== inventory.reservations: found by the reservation id the order remembers (no foreign key: another database)
+--------------------------------------+--------------------------------------+--------+
| id                                   | reference                            | status |
+--------------------------------------+--------------------------------------+--------+
| e74e0302-8707-4227-9a27-124ed4f97d2d | 3ff7fd9f-0163-47e2-bd4c-0e78b3bef92a | HELD   |
+--------------------------------------+--------------------------------------+--------+
=== notification.order_confirmations: the same request id, two services further on
+--------------+------------------+--------+----------------------------+--------------+
| order_number | email            | total  | sent_at                    | request_id   |
+--------------+------------------+--------+----------------------------+--------------+
| SC-1002      | asha@example.com | 789412 | 2026-11-28 16:01:02.146010 | trace-160102 |
+--------------+------------------+--------+----------------------------+--------------+
```

**Sixteen log lines in six files** (2, 6, 3, 2, 1, 2), then **five result sets**. `trace.cmd` prints the
whole line of each log entry and does not count; the content is the same.

**Our answers to the questions of step 3.**

- catalog-service logged first (16:01:02.070) and the gateway last (.156). Every process logs a request
  when it has *finished* it, and the gateway finishes last because everything else happens inside its
  request.
- The catalogue's three lines lie before order-service's "step 1/4" line, which is written when the step
  is done. inventory-service's two lie before "step 2/4", pricing-service's one before "step 3/4", and
  notification-service's two after `OrderPlaced` and before order-service's own summary line.
- 98 ms at the gateway, 91 ms in order-service: seven milliseconds for the gateway's filters, the lookup of
  an instance, one token from Redis and one more hop on the network.
- notification-service's lines (.147, .154) are *before* the gateway's (.156). The confirmation is made
  inside the shopper's request: the shopper waited for it. Remember this for Lab 5.
- Two by the request id: `orders.order_attempts` and `notification.order_confirmations`. The order and its
  lines by the order number that the audit entry holds; the reservation by the id that the order holds.
  The reservation's `reference` is the checkout's id of Day 5's idempotency key, the same value as in the
  `checkout …` lines of order-service's log.

**By hand**, for the order of one pan sent as `hand-1`, the counts of step 5:

```
logs/api-gateway.log:2
logs/catalog-service.log:2
logs/config-server.log:0
logs/discovery-server.log:0
logs/inventory-service.log:2
logs/notification-service.log:2
logs/order-service.log:6
logs/pricing-service.log:1
```

Fifteen lines: one SKU, so one request less to the catalogue. And two of the five answers of step 6:

```
+----+------------------+---------+---------+------------+
| id | email            | outcome | detail  | request_id |
+----+------------------+---------+---------+------------+
|  3 | ravi@example.com | PLACED  | SC-1003 | hand-1     |
+----+------------------+---------+---------+------------+
+--------------+------------------+--------+----------------------------+------------+
| order_number | email            | total  | sent_at                    | request_id |
+--------------+------------------+--------+----------------------------+------------+
| SC-1003      | ravi@example.com | 249900 | 2026-11-28 16:01:21.035645 | hand-1     |
+--------------+------------------+--------+----------------------------+------------+
```

**Through the gateway**, the same two facts without any database access: `GET
http://localhost:8080/api/order-attempts` lists the audit trail with `"requestId":"hand-1"`, and
`GET http://localhost:8080/api/notifications/confirmations?email=ravi@example.com` answers
`[{"orderNumber":"SC-1003",…,"sentAt":"2026-11-28T10:31:21.035645Z","requestId":"hand-1"}]`.

### Watch out

- **The first order after a start is slow, and its trace can look wrong.** In one of our runs, on a busy
  machine with cold JVMs, the first checkout took five seconds, and order-service logged
  `OrderPlaced orderNumber=SC-1001 did not reach notification-service (I/O error on POST request …)`
  while notification-service's log, under the same id, said `Confirmation of SC-1001 sent`. Both are true:
  order-service gave up waiting after its timeout, and the request arrived anyway. **A timeout tells the
  caller nothing about what happened on the other side.** Day 5 said so; here it is in two log files.
- **An id is searched with its brackets**, `[hand-1]`, or `hand-1` also finds `hand-10`. That is why the
  script uses a fixed-string search (`grep -F`, `findstr /L`): square brackets mean something else in a
  regular expression.
- **An id that is not usable is replaced.** Spaces, slashes, more than 64 characters: the gateway makes a
  UUID instead, and your search finds nothing. The id you were *answered* with is the one to search for.
- **With `accept` and inventory-service down** (Day 5), an order is `AWAITING_STOCK`, its `reservation_id`
  is null, and the fourth statement returns no row. Correct, and worth knowing before you report it.
- **An order that is refused early leaves lines and no rows.** We sent one for a SKU that does not exist,
  as `bad-1`: `404`, five lines in three logs (the gateway, order-service, and the catalogue's
  `GET /api/variants/NO-SUCH -> 404`), nothing in `order_attempts` under that id, and the script's last
  line is `(no order was placed under bad-1: …)`.
- **The script reads three databases in one go.** That is an operator's privilege. The reservation is
  found through the id the order remembers, not by a join that a service could make.
- **With a second catalogue instance running**, the catalogue's three lines are spread over
  `catalog-service.log` and `catalog-service-2.log`: sixteen lines in seven files.
- **`trace.cmd` has not been run on Windows by the authors.** If its `curl` line fails (the JSON in it is
  quoted for `cmd.exe`), send the order from `edge.http` or Postman under an id, and run
  `.\trace.cmd <that id>`, or do steps 5 and 6 by hand: they need only `findstr` and Docker.
- **`sent_at` in the table is the local time of the machine the service runs on** (ours is five and a half
  hours ahead of UTC); the JSON through the gateway is UTC. The same instant, written twice.
- **`mysql: [Warning] Using a password on the command line`** is MySQL being right about classrooms.

### Challenge

Follow a request that does not go well. Switch a fault on in inventory-service
(`{"failureRate": 100}`, as in Lab 3), and before you order under an id of your own, predict: how many of
the six logs will have lines, what order-service's lines will say about retries and about the decision of
Day 5 (`AWAITING_STOCK`), what the order's `reservation_id` will be, and whether notification-service is
told. Then order, run `./trace.sh <your id>`, and compare. In which log is the `500` that the shopper never
saw? Switch the fault off.

### In the real world

Nobody greps six files on six machines. Logs are shipped to one place (Elasticsearch with Kibana, Loki
with Grafana, a cloud provider's service), and "everything for this id" is one query that support staff
can run. The id is shown to the user on error pages and printed in the API's error bodies, so a complaint
arrives with its own search key. Most systems add distributed tracing on top, and then the same lookup
draws the request as a waterfall with the time of every hop. What stays the same is the discipline you
have just used: an id at the edge, passed on by every client, written by every log line, and stored where
a fact is recorded for good.

## Lab 5 · Where Camel will plug in: the supplier feed and the order events, read in the code (10 min)

### Problem

Two things in ShopCentral do not fit request and response, and both are handled today by stand-ins. A
supplier's feed is read once when the catalogue starts, from a file named in a setting, or posted by hand.
And notification-service learns of an order because order-service calls it over HTTP, inside the shopper's
request, as the trace has just shown. Tomorrow Apache Camel takes over both. Before a line of Camel is
written you should know exactly where it goes, and what it must leave alone.

### Concept

Both places are seams: one method that does the work, and small adapters around it that decide how the data
travels. Camel adds adapters; the methods do not change. The HTTP call to notification-service is a
stand-in whose weaknesses are the argument for a queue. Recap in
[Study notes §5 · Where integration with the outside world plugs in](#5--where-integration-with-the-outside-world-plugs-in).

### Steps

This lab is reading. Nothing is typed into the project; four answers are written on paper or in a file of
your own. Ten minutes: six for reading, four for writing.

1. **Read `docs/camel-seams.md`**, sections 1 and 2 with their two pictures, and section 3. Skip section 4
   today.

2. **Open the first seam**: `catalog-service/src/main/java/com/shopcentral/catalog/feed/application/SupplierFeedImporter.java`,
   the method `importFeed`. Read its loop. Then glance at its two callers,
   `feed/infrastructure/SupplierFeedFile.java` and `feed/api/SupplierFeedController.java`, and at the feed
   itself, `feeds/northfield.json`.

3. **Open the second seam**, in `order-service/src/main/java/com/shopcentral/order/order/`: the interface
   `domain/OrderEventPublisher.java` (one method), and its three implementations in `infrastructure/`:
   `OutboxOrderEventPublisher`, `NotifyingOrderEventPublisher`, `LoggingOrderEventPublisher`. In each, find
   which publisher it calls next. Then the other side:
   `notification-service/src/main/java/com/shopcentral/notification/confirmation/application/ConfirmationService.java`,
   the method `orderPlaced`.

4. **Answer in writing**, two or three sentences each.

   1. `importFeed` has two callers today. Tomorrow's Camel route will be a third. Name two things the
      route will do that `importFeed` does not, and two things it must *not* do because `importFeed`
      already does them.
   2. The same feed file is imported twice, because a second catalogue instance picked it up as well.
      What ends up in the catalogue, what does the second `FeedReport` say, and which branch of the loop
      in `importFeed` makes it so?
   3. In which order do the three publishers handle an `OrderPlaced` event, and which annotations decide
      that order? Which single line changes when a Camel adapter takes the place of
      `NotifyingOrderEventPublisher`, and which classes of the checkout change with it?
   4. notification-service is down when an order is placed. What does the shopper get, what does
      order-service log, and what is lost? Which of these does a queue repair, and name one problem a
      queue does *not* repair, with the name of the pattern that does.

5. **Compare** with your neighbour, then with the answers in [Ship it](#ship-it).

### Verify

Answer 4 can be run. Stop notification-service, place an order under an id, read the log, start the
service again:

```
macOS, Linux:    kill $(cat .run/notification-service.pid)
Windows:         jps -l                       (find the line with notification-service.jar)
                 taskkill /PID <its number> /F
```

```
curl -i -X POST http://localhost:8080/api/orders -H "Content-Type: application/json" -H "X-Request-Id: lost-1" -d '{"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "PAN-26", "quantity": 1}]}'
grep -h -F "[lost-1]" logs/order-service.log                 (Windows: findstr /L /C:"[lost-1]" logs\order-service.log)
```

```
HTTP/1.1 201
…
… INFO … [lost-1] order-events : OrderPlaced orderNumber=SC-1004 store=in email=asha@example.com total=249900 INR
… WARN … [lost-1] order-events : OrderPlaced orderNumber=SC-1004 did not reach notification-service (I/O error on POST request for "http://notification-service/api/notifications/order-placed": null): no confirmation will be sent
```

The order stands, `201` in 0.14 s in our run. The text in the brackets depends on how long the service has
been gone; the sentence around it is what to look for. `GET http://localhost:8080/api/order-events` still
lists the event for SC-1004: order-service knows that it happened. `notification.order_confirmations` has
no row for it, and nothing will ever make one. Start the service again with `./run.sh` or `.\run.cmd`: the
order is not confirmed afterwards either. That missing row is what tomorrow afternoon's queue is for.

### Watch out

- **The order of the publishers is not the order of the class names.** `OutboxOrderEventPublisher` is
  `@Primary` and therefore the one `OrderService` gets; it names the next with a `@Qualifier`.
  `NotifyingOrderEventPublisher` calls *its* next, the logging one, before it makes the HTTP request: the
  log line `OrderPlaced orderNumber=…` is written even when the request then fails.
- **`publish` must not throw.** The order is committed when it is called. An exception there would turn a
  stored order into a `500` for the shopper. The `catch` in `NotifyingOrderEventPublisher` is not
  sloppiness; tomorrow's adapter needs the same care.
- **`OrderPlaced` and `OrderPlacedNotice` are two records** with the same five fields, one in each service.
  They agree on the JSON, not on a class. A shared library with "the event class" would couple the two
  services' builds.
- **`OutboxOrderEventPublisher` has the name of the pattern and not the table.** It keeps events in memory.
  A real outbox is a table written in the order's transaction.
- **The file feed and the HTTP feed have different shapes**: the file is an object with `supplier` and
  `items`, the HTTP route takes the bare list and the supplier in the path. The seam,
  `importFeed(supplier, items)`, is the same for both.
- **Stopping a service on Windows with `taskkill /F`** is a crash, not a shutdown: it stays in the registry
  for about forty seconds. For this check that changes nothing.

### Challenge

Section 3 of `docs/camel-seams.md` says the request id does not cross a queue by itself. Find the one line
in `ConfirmationService.orderPlaced` that reads the id, and say where its value comes from today. Then
write down, in words, the two steps that will be needed tomorrow, one in order-service and one in
notification-service, to make `./trace.sh` show notification-service's lines for an order that travelled
over a queue. What will `order_confirmations.request_id` contain if the second step is forgotten?

### In the real world

Seams like these are what make an integration project small. Where the import logic is tangled into a
controller, or the "send e-mail" call sits in the middle of the order transaction, introducing a queue or a
file route means rewriting business code, and it is done under pressure, after the first lost
confirmations. Teams that expect integration, which is every team with suppliers, warehouses, payment
providers or a second system of their own, put a port in front of every way out and one method behind
every way in, long before they choose the tool. The tool then comes and goes: Camel, Spring Integration, a
cloud provider's queue with a few lines of client code. The methods stay.

## Ship it

1. **Everything as it should be left.** No fault is switched on in inventory-service
   (`curl http://localhost:8084/actuator/faults` shows zeros), Redis is running, notification-service is
   running, and `local-config-repo/` has no change of a Challenge left in it. If in doubt: `./stop.sh`,
   `./config-repo.sh --reset` (Windows: `.\stop.cmd`, `.\config-repo.cmd --reset`).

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
   [INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 94, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 63, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

3. **No leftovers.** Search the project for `TODO(lab-` and for `@Disabled`: none should be found.

4. **The system, as the checkpoint wants it.**

   ```
   ./stop.sh                                                   (Windows: .\stop.cmd)
   ./run.sh --build                                            (Windows: .\run.cmd --build)
   ```

5. **The acceptance criteria.** Walk the seven of the [feature brief](#feature-brief) with your neighbour as
   reviewer. For criterion 6, the neighbour chooses the request id.

6. **Lab 5, our answers.** Compare with yours; the wording does not matter, the points do.

   1. *The route does:* watch a folder and take each file once; turn the file's JSON or XML into
      `SupplierFeedItem`s and find the supplier's name; move the file away when it is done; cope with a
      file that cannot be read. *The route does not:* write to the catalogue's tables, and repeat the
      importer's rules (which category is valid, what is new or changed, what is rejected). It calls
      `importFeed` and takes the `FeedReport`.
   2. The catalogue is as after the first import. The second report counts every item as `unchanged`:
      `created` 0, `updated` 0. The branch is the one that finds the product and a variant with that SKU
      that equals the incoming one, `existing.get().variant(item.sku()).filter(variant::equals).isPresent()`.
      The importer is idempotent per SKU, and that is what makes two instances watching one folder
      harmless.
   3. `OutboxOrderEventPublisher` first: it is `@Primary`, so it is what `OrderService` is given. It keeps
      the event and calls `NotifyingOrderEventPublisher`, named by its `@Qualifier`; that one calls
      `LoggingOrderEventPublisher`, again by `@Qualifier`, and then makes the HTTP request. The line that
      changes is the `@Qualifier("notifyingOrderEventPublisher")` in `OutboxOrderEventPublisher`'s
      constructor. Of the checkout, nothing changes: not `OrderService`, not `CheckoutFlow`, not
      `OrderPlaced`.
   4. The shopper gets `201` and an order; order-service logs
      `… did not reach notification-service (…): no confirmation will be sent`; the confirmation is lost,
      because nobody retries and there is nowhere to keep the event. A queue repairs that (the message
      waits in the broker), and also that the shopper waits for the call and that order-service must know
      its listener by name. It does not repair the gap between the order's commit and the publish, which
      needs a **transactional outbox**; and it brings duplicates, which need an **idempotent consumer**,
      which `ConfirmationService.orderPlaced` already is: one confirmation per order number.

7. **The documents.** `docs/gateway.md`, the section "The edge", describes what you built; correct what
   does not match. `docs/modules.md` has a line for `notification-service`.

8. **Commit**, if you work in Git: one commit per lab is ideal. Labs 4 and 5 have nothing to commit.

## Wrap-up: what you can now do

- Explain what a browser does before a cross-origin request, read a preflight and its answer header by
  header, and say why "it works in Postman" proves nothing about CORS.
- Configure CORS once at a gateway with Spring's `CorsFilter`, and argue why no service should have it.
- Explain the token bucket with its two numbers, and write a rate limiter per client whose state is in
  Redis and is changed atomically by a Lua script.
- Choose a rate-limit key and say what is wrong with the others; answer a limited client with `429` and
  `Retry-After`.
- Decide between failing open and failing closed, and implement failing open with a timeout, a pause, one
  warning and a health check that does not include the helper.
- Put a circuit breaker with a fallback on one route of a gateway, read its state in Actuator, and say for
  a given request whether a fallback at the edge is honest.
- Explain how the gateway's breaker differs from the one inside a service, and why they do not see each
  other.
- Follow one request by its id through the logs of every process and to the rows it wrote, across
  databases, and say where such an id is lost.
- Point to the two seams where an integration framework plugs into this system, and say what a queue
  repairs and what it does not.
- Draw the whole system from memory: every process, its port, what it owns, and the path of a checkout.

Three questions to take home: Which of your services carry an edge's concern, CORS, a limit, a public
error format, that belongs one layer further out? If a customer gave you a request id today, how many
systems and how many minutes would it take to say what happened to that request? And where in your system
does one service tell another about something that has already happened, synchronously, and what happens
to that fact when the listener is down?

**The day's checkpoint, 13:45.** The whole Spring Cloud system behind the gateway: the config server, the
registry, five services, the gateway, MySQL and Redis, and one order traced end to end. On every machine,
before the questions:

| Check | Expected |
|---|---|
| `docker compose ps` | `sbmc-mysql-1 … (healthy)` and `sbmc-redis-1 … (healthy)` |
| `./mvnw verify` (already run in Ship it) | 367 tests, `Skipped: 0` in every module, `BUILD SUCCESS` |
| `http://localhost:8888/api-gateway/default` | The config server answers, with `shopcentral.gateway.rate-limit.burst-capacity` and `resilience4j.circuitbreaker.instances.stock.…` among the properties |
| `http://localhost:8761/` | Six applications: `API-GATEWAY`, `CATALOG-SERVICE`, `INVENTORY-SERVICE`, `NOTIFICATION-SERVICE`, `ORDER-SERVICE`, `PRICING-SERVICE` |
| `http://localhost:8080/api/products` | `200`, through the gateway, with `X-RateLimit-Remaining` |
| The preflight of Lab 1 | `200`, `Access-Control-Allow-Origin: http://localhost:3000`, and the gateway's log says `answered by the gateway` |
| The loop of sixteen of Lab 2 | Ten times `200`, then `429` |
| `http://localhost:8080/api/stock/KURTA-M`, then `http://localhost:8080/actuator/circuitbreakers` | The real stock, without `X-Fallback`; the breaker `stock` is `"state":"CLOSED"` |
| `./trace.sh` (Windows: `.\trace.cmd`, or steps 4 to 6 of Lab 4 by hand) | `201`; lines in six logs, sixteen in all; five result sets, the last a row of `notification.order_confirmations` whose `request_id` is the id of the first line |

The last row is the checkpoint of six days: one click, through every piece that was built since Day 1. If
a machine is not there, the fastest way to be ready for tomorrow is tomorrow's starter, which is today,
finished. Stop the system with `./stop.sh` or `.\stop.cmd`; leave MySQL and Redis running or stop them
with `docker compose down` (without `-v`: the data stays).

Reading for tomorrow: `docs/camel-seams.md` once more, section 1, with `feeds/northfield.json` open.

## Next session

**D7-S1 · Getting started with Apache Camel.** The supplier feed flows from a folder into the catalogue.
The Spring Cloud half of the course ends here; the integration half begins at the first seam you read
today. Tomorrow morning you write the first Camel route inside catalog-service and learn its vocabulary
(context, routes, endpoints, exchanges, components); use Spring beans and processors to transform what a
route carries; build a file route that watches a folder for the supplier's feed; and unmarshal JSON and
XML into Java beans before handing them to `importFeed`. Its starter is this session, finished.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| Every request through the gateway answers `503` with `"service":"catalog"` (or another route) right after a start | The gateway has not fetched its copy of the registry yet. Wait ten seconds. If it stays: is the service running (`http://localhost:8761/`)? With a light start, a route to a service that was not started answers `503`; that is correct. |
| `docker compose up`: `port is already allocated` for 6379 | Another Redis runs on the machine. `REDIS_PORT=16379` in every terminal you use (PowerShell: `$env:REDIS_PORT=16379`), then `docker compose up -d --wait` and the run script. |
| The first build fails in api-gateway with an error about pulling `redis:7.4-alpine` | The image is not on the machine and there is no network. `docker pull redis:7.4-alpine` with a network; the set-up guide lists it. |
| Lab 1: the preflight still answers with `Allow: GET, HEAD, …` and no `Access-Control-` header | The gateway that runs is the old JAR, or `EdgeCors` has no `@Component`. Restart the gateway as in [Before the session](#before-the-session). |
| Lab 1: every route answers `403 Invalid CORS request` from the storefront's origin | The origin in your request is not exactly one of the list: `http://localhost:3000` has no trailing slash and no path, and `https` is another origin. |
| `CorsTest.everyRouteHasTheSameRules` fails for some paths | The pattern in `registerCorsConfiguration` is `/api/*`; it must be `/api/**`. |
| Lab 2: no `X-RateLimit-Remaining` on any answer, and nothing in the log | The old JAR; or `shopcentral.gateway.rate-limit.enabled` is `false`; or the path is not under `/api/`. |
| Lab 2: no `X-RateLimit-Remaining`, and the log has `Rate limit NOT applied` every ten seconds | The gateway cannot reach Redis. `docker compose ps`: is `redis` healthy? Did you move `REDIS_PORT` for Compose but not in the terminal the gateway was started from, or the other way round? |
| Lab 2: the loop never produces a `429` | You are slower than five requests a second (a loop in a slow shell, or clicking by hand), so the bucket refills as fast as you empty it. Use the Postman Runner, or the Challenge's `burst-capacity: 3`. |
| `RateLimitTest` fails because `X-RateLimit-Remaining` is missing | `tryTake` still returns `NOT_COUNTED`, or the filter does not set the header: steps 2 and 5. |
| `RedisDownTest` finds more than one line `Rate limit NOT applied` | The `catch` does not set `pausedUntil`, so every request asks the dead Redis: step 3. |
| Lab 3: the badge still answers `500` with inventory-service failing | The filter is not on the route (step 1), or the old JAR. With the profile `java-routes`: step 4. |
| Lab 3: the fallback answers, the breaker never opens | The breaker's settings did not reach the gateway: step 2, then `config-repo --reset`, then restart the gateway. `http://localhost:8888/api-gateway/default` must show `resilience4j.circuitbreaker.instances.stock.minimum-number-of-calls`. |
| Lab 3: the fallback answers `204` without a body | `StockFallbackController` still has the starter's `return`: step 3. |
| After Lab 3 every badge answers `known: false` although the fault is off | The breaker is still open: wait ten seconds, then two requests close it. Or a fault is still on: `curl http://localhost:8084/actuator/faults`. |
| `trace`: `(no order was placed under …)`, and the answer on top is not `201` | The checkout failed, and order-service's lines above say at which step. A `429` means the bucket of your address was empty: wait a second. A `503` means a service is not running, or the gateway does not know it yet. Is a fault still on in inventory-service? |
| `trace`: the log sections are there, the tables are empty or missing | The script cannot reach MySQL through Compose. Run it from the project folder; with a Compose project name of your own, set `COMPOSE_PROJECT_NAME` in this terminal too. |
| `trace`: no log sections at all | The processes were started by hand, so their logs are in their terminals and not in `logs/`; or the id contains a character the gateway replaced. |
| `trace.cmd`: `curl` complains about the JSON, or the order is refused with `400` | The quoting of the body did not survive your shell. Send the order from `edge.http` or Postman under an id of your own, then `.\trace.cmd <id>`; or Lab 4, steps 5 and 6, by hand. Tell the trainer what was printed: the script was not tested on Windows. |
| `findstr` finds lines of other requests too | Without `/L`, `findstr` may read the square brackets as a set of characters. Use `findstr /L /C:"[your-id]"`. |
| Lab 5: order-service logs `did not reach notification-service` although notification-service is running | It answered later than order-service's timeout allows, usually on the first order after a start. Look for the same id in `logs/notification-service.log`: the confirmation may well exist. See Lab 4, Watch out. |
| A service does not start with a database or migration error, and you cannot see why | Resetting everything: `./stop.sh`, `docker compose down -v`, `./run.sh`. Every database of the course on this machine is created again and reseeded by the services. |
| A service does not start; its log ends with `Could not locate PropertySource and the fail fast property is set` | The config server is not running or was started after the service. `./stop.sh`, `./run.sh`. |
| `./run.sh` says a process is already running, and it is not the code you just built | The script leaves running processes alone. Stop first, or stop the one process (`kill $(cat .run/<name>.pid)`), then run the script. |
| The machine slows to a crawl, a service ends with `OutOfMemoryError`, or a JVM is killed while starting | Eight JVMs, two containers, an IDE and a browser. Use the light start of [Before the session](#before-the-session) for Labs 1 to 3; `JVM_ARGS=-Xmx192m`; close the IDE for Lab 4; run the tests with the system stopped. |
| `./mvnw verify` fails while the system is running, on Windows: `Failed to delete …\target\….jar` | A running JAR cannot be replaced. `.\stop.cmd` first. |
| `RefreshFromGitTest` fails after about thirteen seconds per test | `CONFIG_PORT` is set in the terminal (Day 5's Troubleshooting has the reason). Unset it for the tests, or use a second terminal. |
| Windows: `run.cmd` starts nothing, or `stop.cmd` leaves processes behind | The scripts were not tested on Windows. Use the by-hand way of [Before the session](#before-the-session); `jps -lm` lists what is running and `taskkill /PID <id> /F` ends one. Tell the trainer what the script printed. |
| Tests: `Could not find a valid Docker environment` | The Docker engine is not running, or Testcontainers cannot find it. With Colima, the build from a terminal finds it by itself (a Maven profile in the parent POM); for tests run from the IDE, set `DOCKER_HOST` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` as the comment in that profile says. |
| PowerShell: Maven reports an unknown lifecycle phase such as `.failIfNoSpecifiedTests=false` | The `-D` argument was split at the dot. Put it in double quotes. |
| PowerShell: `curl` prints an object, or fails on `-H` | `curl` is an alias there. Use `curl.exe`, the `http/` files or Postman. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the session is in the `solution` folder on the `solution` branch, but parts of it only work once every lab is done. The next session starts from its own starter, so nothing is lost. |

<!-- /portal:hands-on-lab -->
