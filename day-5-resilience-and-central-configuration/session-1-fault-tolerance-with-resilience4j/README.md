# D5-S1 · Fault tolerance with Resilience4j

**The system survives a slow or failing inventory service.** Day 5 · Session 1 · 120 minutes · about 100
minutes of labs · runs: the registry on port 8761, four services on 8081 to 8084, MySQL 8.4 in a container on
port 3306

<!-- portal:study-notes -->

## 1 · Partial failure, and breaking a service on purpose

### One of four is broken: partial failure

Inside one application a method call either returns or throws, and it does so at once. A call to another
service has more outcomes, and the caller cannot always tell them apart:

| What happened | What the caller sees |
|---|---|
| The service did the work and answered | The answer |
| The service refused: bad request, not found, not enough stock | A `4xx`. This is an **answer**, not a failure |
| The service failed while working | A `5xx` |
| Nothing listens at that address | Connection refused, at once |
| The machine is gone, or a firewall drops the packets | Nothing, until a connect timeout fires, if there is one |
| The service is working on it, slowly | Nothing, until a read timeout fires, if there is one |
| The service did the work and the **answer** was lost or late | Nothing. The same as the line above |

A system of several services is almost never completely up or completely down. It is **partially failed**:
three services are fine and one is slow, or one instance of five answers `500`. Fault tolerance is the set of
decisions a *caller* makes so that a partial failure stays partial.

The last two lines of the table are the ones that shape this session. After a timeout the caller does not
know whether the work was done. Everything about retries and idempotency keys follows from that one fact.

### Slow is worse than down

A service that is down fails fast: the connection is refused in a millisecond, the caller reports an error
and its thread is free again. A service that is **slow** holds on to the caller:

```
 30 checkouts a second arrive at order-service; each needs one reservation from inventory-service

 inventory answers in 20 ms      ->  30 × 0.02 s  =  0.6 threads busy on average
 inventory answers in 10 s       ->  30 × 10 s    =  300 threads wanted; Tomcat has 200
```

After seven seconds every request thread of order-service is waiting for inventory-service. The next request,
which only wants to *read* an order and needs no inventory at all, finds no thread. order-service is now down
for everybody, although its own code, its own database and two of the three services it calls are healthy.
Its callers start to queue for the same reason, and theirs. This is a **cascading failure**, and it travels
*against* the direction of the calls: from the broken service up to the edge.

Two more things are true of a slow service, and both make it worse than a dead one:

- **It looks healthy.** Its heartbeats to the registry come from a timer thread, and its health endpoint is
  answered by code that does not touch what is slow. The registry says `UP` and the load balancer keeps
  sending.
- **Its callers make it slower.** Every waiting caller is an open connection and a busy thread on the slow
  service as well. Callers that give up and try again add load to a service that is short of capacity.

### The patterns of this session, in the order they matter

| # | Pattern | The question it answers | What it protects |
|---|---|---|---|
| 1 | **Timeout** | How long do I wait? | The caller's threads |
| 2 | **Retry**, with backoff and jitter | The call failed. Is it worth asking again, and when? | The request, against a short fault |
| 3 | **Idempotency key** | If I ask again, can the work be done twice? | The data, against the retry |
| 4 | **Circuit breaker** | It keeps failing. Should I ask at all? | The caller's time, and the broken service |
| 5 | **Fallback** | I am not asking. What do I answer instead? | The user |
| 6 | **Bulkhead** | How many of my threads may wait for this one service? | The rest of the caller |
| 7 | **Rate limiter** | How many requests do I accept, or send, per second? | Me from my callers, or the service I call from me |

The order is not arbitrary. A retry needs something that ends an attempt, which is the timeout. A circuit
breaker counts failures and slow calls, and a call that never returns is neither. A fallback needs something
that decides *not* to call. Each pattern stands on the ones before it, and that is why timeouts come first.

### Injecting faults on purpose

Fault tolerance that has never met a fault is a guess. The only way to know what a checkout does when the
inventory service takes three seconds is to make it take three seconds, and for that the failure has to be
available on demand, repeatable and reversible.

| Where the fault is made | How | Good for |
|---|---|---|
| In a test | A stub server that answers late or with `500` (WireMock: a fixed delay, a fault, a scenario of answers) | Every case, repeatable, in the build |
| In the service itself | A switch that delays or fails requests while the service runs | Watching the real callers cope, in a running system |
| In the network | A proxy between the services (Toxiproxy), or the platform (a service mesh's fault injection, `tc` on Linux) | Faults no application can fake: lost packets, half-open connections |
| In production, deliberately | **Chaos engineering**: kill instances, add latency, in a controlled experiment with a hypothesis and a stop button | Finding what the other three did not think of |

A switch inside the service needs three properties to be safe. It is **off** at every start. It is reachable
only on the operational side of the service (in Spring Boot, under Actuator's management path, which is not
part of the public API and in production not on a public port). And it does not exist at all unless a
property says so: a conditional bean, so that leaving the property out removes the mechanism and not only its
effect.

There is a difference worth building into such a switch: a delay **before** the work and a delay **after**
it. The first imitates a service that is overloaded. The second imitates the worst case of the table at the
top, work that was done and committed whose answer does not arrive in time. Only the second one shows whether
a retry is safe.

## 2 · Timeouts first

### Two timeouts for every remote call

| Timeout | It limits | Typical value | What an expiry tells you |
|---|---|---|---|
| **Connect timeout** | Establishing the TCP connection | Short: well under a second inside a data centre, one second on laptops | The request was **never sent**. Nothing happened on the other side |
| **Read timeout** (response timeout) | Waiting for the answer once the request is sent | The slowest answer you are willing to accept, per call | The request **was sent**. Whether the work was done is unknown |

The two failures are different in kind, and good error mapping keeps them apart: "could not be reached" for
the first, "did not answer in time" for the second. Only the second leaves the outcome unknown.

A connect timeout matters most when a machine disappears from the network: nothing refuses the connection,
packets are simply not answered, and the operating system's own patience is measured in minutes. A read
timeout matters most when a service is alive and slow.

### The defaults are "for ever", or close to it

| Where | Default | 
|---|---|
| The JDK's `HttpClient`, `HttpURLConnection` | No connect timeout, no read timeout |
| `RestClient` and `RestTemplate` built without a request factory of your own | Whatever the underlying client has: usually none |
| OpenFeign | 10 s to connect, 60 s to read |
| HikariCP, waiting for a free connection from the pool | 30 s |
| A JDBC statement, a JPA query | None |
| A Spring transaction | None |
| MySQL, waiting for a row lock (`innodb_lock_wait_timeout`) | 50 s |
| Tomcat, the number of request threads | 200: not a timeout, but the size of what the missing timeouts use up |

Library authors cannot know what "too long" means for your call, so they choose not to decide. The
consequence is that **every remote call without a configured timeout is a place where one slow dependency
can hold a thread for ever**, and the table shows how many such places an ordinary service has.

The database belongs in the list. A pool that is exhausted makes every request wait 30 seconds for a
connection before it fails, which looks exactly like a slow remote service. A transaction timeout bounds the
other end: `spring.transaction.default-timeout` gives every transaction a deadline (one `@Transactional` can
set its own with `timeout`). The deadline is checked when the next statement is sent, and it is passed to the
statement as its query timeout; it does not interrupt Java code that is busy between two statements.

### Choosing the value

A timeout is a statement about the call, so it is set per call, not once for the application.

- Start from what the call normally costs. Measure the 99th percentile under load and put the timeout a
  comfortable factor above it. A lookup by key that takes 20 ms does not need two seconds of patience; a
  price calculation over a large basket may.
- **Too long** and the timeout protects nothing: threads pile up exactly as without one, only with an end.
  **Too short** and it produces failures of its own: healthy but busy answers are thrown away, and if a retry
  follows, the service gets the same work twice.
- **The caller's timeout must be longer than the callee's own.** If the gateway gives order-service two
  seconds and order-service gives inventory-service two seconds *after* having spent time on the catalogue,
  the gateway gives up first and order-service goes on working for a caller that has left.

```
 the shopper's request ────────────────────────────────────────────────────▶ budget: 6 s
   catalogue lookup   ├── 1 s ──┤
   reservation                   ├────── 2 s ──────┤
   quote                                            ├────── 2 s ──────┤
   store the order (database)                                          ├─ 1 s ─┤
```

The sum of the parts is the worst case of the whole, and retries multiply it: three attempts of two seconds
are six seconds and the waits between them. Systems that take this seriously pass a **deadline** along with
the request (gRPC does it by default; over HTTP it is a header of your own), so that a service three hops
down knows how much time is left and does not start work nobody will wait for.

### Why they come before everything else

- A **retry** repeats an attempt that has ended. Without a timeout a slow attempt never ends.
- A **circuit breaker** counts failed and slow calls. A call that hangs is counted when it returns, which is
  never.
- A **bulkhead** limits how many calls are in flight. Without a timeout they stay in flight, and the bulkhead
  is full for ever.
- The **user** has a timeout whether you set one or not: they reload the page, which sends the request again
  to a service that is still busy with the first.

A timeout turns "slow", which nothing can count, into "failed", which everything else in this session can
work with. It is also the only one of the patterns that needs no library.

## 3 · Retries, backoff, jitter and idempotency keys

### What is worth another attempt

Many faults are short: an instance that was just killed and is still in the load balancer's list, a
connection reset during a deployment, a moment of overload. The same request sent again a moment later
succeeds, and the user never knows. That is what a retry is for. It is the wrong answer for anything that
will fail the same way again:

| The failure | Retry? | Why |
|---|---|---|
| Connection refused, connection reset | Yes | The next attempt may reach another instance |
| No answer within the read timeout | Yes, **if the request is safe to repeat** | The work may have been done |
| `502`, `503`, `504`, and usually `500` | Yes | The fault is on the other side and may pass |
| `429 Too Many Requests` | Later, after the time in `Retry-After` | The service said when |
| `400`, `404`, `409`, `422` | **No** | The same question gets the same answer |
| `401`, `403` | No | Asking again does not change who you are |
| "The circuit breaker is open", "the bulkhead is full" | No | You were just told to stop asking |

A retry policy is therefore a number of attempts **and** a rule that says which failures count. A policy
without the rule retries a `404` three times and makes every "not found" three times as expensive.

### Backoff: wait longer each time

Retrying at once is right for a reset connection and wrong for an overloaded service, which needs the
opposite of an immediate second request. **Backoff** puts a wait before each new attempt, and **exponential
backoff** lets the wait grow:

```
 wait before attempt n+1  =  base × multiplier^(n-1)          base 200 ms, multiplier 2

 attempt 1 ──✗   wait 200 ms   attempt 2 ──✗   wait 400 ms   attempt 3 ──✗   give up
```

The growth gives a struggling service more room with every round. It also puts a ceiling on the cost: with
three attempts, a read timeout of two seconds and these waits, a call that never succeeds takes at most
3 × 2 s + 0.6 s. Know that number for every retried call, because it is the time a user waits for the error.

### Jitter: do not come back together

A hundred requests that fail in the same instant, because the service restarted, all wait exactly 200 ms and
return in the same millisecond. Then they wait 400 ms and return together again. The retries arrive in waves
that are as large as the original burst, and a service that was about to recover is knocked over once more.
This is the **thundering herd**.

**Jitter** makes each wait random around its value. With a factor of 0.5 the first wait is somewhere between
100 and 300 ms and the second between 200 and 600 ms, different for every request:

```
 without jitter         ████████                    ████████                            ████████
 with jitter            ████████            ▂▃▅▆▅▄▃▂▁                 ▁▂▂▃▃▄▃▃▂▂▁▁
                        t = 0               ~200 ms                   ~600 ms
```

The total load is the same; it no longer arrives all at once. Backoff without jitter is half the pattern.

### When a retry is unsafe

**Retries multiply load.** Three attempts from every caller is up to three times the traffic, at the moment
the service can least afford it. In a chain it is worse: if the gateway retries three times, order-service
three times and its HTTP client three times, one click is twenty-seven requests to the service at the bottom.
The rules that follow from this:

- Retry in **one** layer, the one closest to the failing call, and nowhere above it.
- Keep the number of attempts small. Three is a common ceiling; more attempts mostly buy a longer wait for
  the same error.
- Put a **circuit breaker** around the retry, so that retrying stops altogether when the service is clearly
  down.

**Retries repeat the work.** This is the real danger. Whether a request may be sent twice depends on what it
does, and HTTP's methods say what to expect:

| Method | Idempotent by definition? | Safe to retry |
|---|---|---|
| `GET`, `HEAD` | Yes: nothing changes | Always |
| `PUT` | Yes: "make it look like this", twice, is the same as once | Yes |
| `DELETE` | Yes: gone is gone | Yes, if the service answers the second one sensibly |
| `POST` | **No**: "do this" twice is two orders, two payments, two reservations | Only when the service makes it so |
| `PATCH` | Not necessarily: "add one" is not, "set to five" is | Depends on the operation |

**Idempotent** means that doing it several times leaves the same state as doing it once. The answer may
differ (`201` the first time, `200` the second); the state may not.

The dangerous case is the one from topic 1. The `POST` arrived, the work was done and committed, and the
answer was lost or came after the read timeout. The caller sees a timeout, retries, and the work is done
again. No amount of care in the caller prevents this, because the caller *cannot know*. The service has to
be able to recognise the second request.

### Idempotency keys

An **idempotency key** is a unique value that the **caller** chooses **before the first attempt** and sends
with every attempt of the same operation. The service remembers the keys it has processed:

```
 caller                                         service
   │  key = new id (once, before any attempt)
   │── POST …  key K ─────────────────────────▶  K unknown: do the work, store K with the result
   │        ✗ the answer is lost                                                     201
   │── POST …  key K   (the retry) ───────────▶  K known: do nothing, answer with the stored result
   │◀──────────────────────────────────────────                                       200
```

| Question | Answer |
|---|---|
| Who creates the key? | The caller. A key made by the service would be made again for the retry |
| When? | Once per operation, before the first attempt, and kept across attempts. A new key per attempt protects nothing |
| What is it? | A random UUID, or a business identifier that is unique for the operation (a checkout id, a payment reference) |
| Where does it travel? | A header (`Idempotency-Key` is the widespread convention, used by payment providers) or a field of the request |
| How does the service remember? | A column with a **unique constraint**, written in the same transaction as the work. Looking it up first is not enough: two attempts that arrive together both find nothing, and only the constraint stops the second |
| What does a repeat get? | The result of the first, with a status that may say so (`200` in the place of `201`) |
| The same key with a different body? | An error (`409` or `422`). It is a bug in the caller |
| For how long? | As long as a retry can plausibly arrive: hours to days. Then the keys are cleaned up |

A key gives the caller a second ability besides retrying. After a timeout it holds no id of whatever the
service created, because the answer never came. It does hold the key. With an operation "undo whatever you
did under this key" it can clean up without knowing whether there is anything to clean up, and that
operation is naturally idempotent too.

Keys are needed at **every** hop where a request that changes something can be repeated. The same reasoning
applies one level up: a shopper who presses "Pay" twice, or a browser that resends a `POST`, places two
orders unless the order request carries a key of its own.

### Retries in Resilience4j, and other retries you already have

Resilience4j's retry is one of its modules (topic 4). A retry has a name and these settings:

| Setting | Meaning | Default |
|---|---|---|
| `max-attempts` | Attempts **including the first**: 3 means two retries | 3 |
| `wait-duration` | The wait before the next attempt | 500 ms |
| `enable-exponential-backoff`, `exponential-backoff-multiplier` | Let the wait grow by this factor | off; 2 |
| `enable-randomized-wait`, `randomized-wait-factor` | Jitter: each wait is spread by this share of itself | off; 0.5 |
| `retry-exceptions`, `ignore-exceptions` | Lists of exception classes that are, or are not, retried | every exception is retried |
| `retry-exception-predicate` | A class of your own that decides, for the cases a list cannot express | none |
| `result-predicate` | Retry on a *result* (an answer object that says "try later") | none |

```java
@Retry(name = "exchangeRates")
public Rate rateFor(String currency) {
    return rates.get(currency);      // a GET: safe to repeat
}
```

The annotation is applied by an aspect, so it works where Spring AOP works: on a public method of a bean,
called from **another** bean. A call from inside the same class does not pass the proxy and is not retried.

Two other retries exist in a Spring Cloud application, and it matters to know that they are there:

- **Spring Cloud LoadBalancer** can retry a failed call on the *next instance*
  (`spring.cloud.loadbalancer.retry.*`). A Resilience4j retry around a load-balanced client gets the same
  effect by a side door: each attempt asks the load balancer again and is given the next instance.
- **HTTP clients** retry by themselves in narrow cases (a connection from the pool that turned out to be
  closed). These are safe, and invisible.

One rule covers all of them: know every layer that retries, and make sure it is one.

## 4 · The circuit breaker pattern and Resilience4j

### The pattern

A retry assumes that the fault is short. When it is not, retrying is the wrong reflex: every caller waits
out the full timeout, three times, to learn again what the last hundred callers learnt, and the broken
service receives three times the traffic while it tries to get up.

A **circuit breaker** is a small state machine that stands in front of a call and remembers how the recent
calls went. When too many failed, it stops making the call at all for a while and answers the caller at
once. The name is from the electrical device: it opens the circuit to protect what is behind it, and
somebody, or something, closes it again later.

It does two things, and both matter:

- **Fail fast.** The caller gets its "no" in a millisecond and not after the timeout. Its threads are free.
- **Give the service room.** A service that is failing under load gets no load from this caller until it
  has had time to recover.

### Three states

```
                  failure rate or slow-call rate
                  reaches its threshold
        ┌────────┐ ─────────────────────────────▶ ┌────────┐
        │ CLOSED │                                 │  OPEN  │   calls are refused at once
        └────────┘ ◀──────────┐       ┌──────────▶ └────────┘
   calls pass and             │       │                │
   are counted                │       │ a trial call   │ the wait in the open state is over
                              │       │ failed         ▼
                 the trial    │   ┌───────────┐
                 calls passed └── │ HALF_OPEN │   a few trial calls pass; the rest are refused
                                  └───────────┘
```

| State | Calls | The breaker | Leaves the state when |
|---|---|---|---|
| **CLOSED** | Pass through | Records every outcome in a sliding window | The failure rate, or the rate of slow calls, reaches its threshold: **OPEN** |
| **OPEN** | Are refused without being made | Waits | A configured time has passed: **HALF_OPEN** |
| **HALF_OPEN** | A fixed small number pass as trials; all others are refused | Records the trials | The trials are complete: back to **CLOSED** if they went well, **OPEN** again if not |

"Closed" is the good state and "open" the bad one, which is the opposite of what the words suggest for a
door. Think of the electrical circuit: closed means current flows.

Resilience4j has three more states for operators, none of which is entered by itself: `DISABLED` (always
lets calls through, records nothing), `FORCED_OPEN` (always refuses) and `METRICS_ONLY` (lets everything
through and keeps counting, for observing a breaker before trusting it).

### The sliding window: what "too many" is measured over

The breaker does not react to a single failure, and it must forget old ones. It keeps the outcomes of
**recent** calls in a sliding window, and there are two kinds:

| | Count-based | Time-based |
|---|---|---|
| The window is | The last N calls | The calls of the last N seconds |
| Kept as | A ring of N outcomes: each new call pushes out the oldest | N buckets of one second each: every second the oldest bucket is dropped |
| Good for | Calls with a steady or low rate; easy to reason about, and to demonstrate | High traffic, where "the last hundred calls" is a few milliseconds and says little |
| Its weakness | With little traffic the window can hold outcomes from long ago | Needs enough calls per window to mean anything |

Four numbers decide when the breaker opens:

| Setting | Meaning | Resilience4j's default |
|---|---|---|
| `sliding-window-size` | N: calls, or seconds | 100 |
| `minimum-number-of-calls` | Nothing is concluded from fewer recorded calls than this | 100 |
| `failure-rate-threshold` | Open when this percentage of the recorded calls failed, or more | 50 |
| `slow-call-duration-threshold`, `slow-call-rate-threshold` | A call slower than the first is "slow", whether it succeeded or not; open when this percentage is slow | 60 s; 100 |

`minimum-number-of-calls` is the one that is forgotten. Without it, one failure after a start is a failure
rate of 100% and the breaker opens on the first error of the day.

A worked example with a window of 10, a minimum of 4 and a threshold of 50%:

```
 calls so far (newest right)     recorded   failed   rate    state
 ✓ ✓                             2          0        -       CLOSED   (fewer than 4: no conclusion)
 ✓ ✓ ✗                           3          1        -       CLOSED
 ✓ ✓ ✗ ✗                         4          2        50%     OPEN     (2 of 4 is the threshold)

 after a fresh start:
 ✗ ✗ ✗                           3          3        -       CLOSED   (still fewer than 4)
 ✗ ✗ ✗ ✗                         4          4        100%    OPEN
```

The first half is worth a second look: two failures were enough, because two earlier successes had already
filled half of the minimum. "The breaker opens after four failures" is true only for an empty window.

The slow-call rate is the breaker's answer to topic 1. A service that answers every request correctly after
1.9 seconds, just inside a two-second timeout, never fails and never trips a failure rate. It still ties up
its callers. Counting *slow* as a reason to open catches the service that is drowning before it starts to
fail.

### What counts as a failure

By default every exception is a failure and every return is a success. Both defaults are wrong often enough
to need attention:

- **A refusal is not a failure.** "Not enough stock" (`409`) and "no such product" (`404`) are correct
  answers from a healthy service. If they count, a popular product that sells out opens the breaker and cuts
  the shop off from a service that works. Such exceptions go into `ignore-exceptions`: they are not counted
  at all, neither as failure nor as success.
- **`record-exceptions`** is the opposite list: only these count as failures, everything else as success.
- A result can be a failure too (`record-result-predicate`), for clients that return an error object instead
  of throwing.

The same distinction as for retries, made once more: what the *service* did wrong counts; what the *caller*
asked wrong does not.

### Half-open: the probe

An open breaker has to find out whether the service is back, and the only way to find out is to call it.
After `wait-duration-in-open-state` (60 s by default) the breaker becomes half-open and lets
`permitted-number-of-calls-in-half-open-state` calls through (10 by default). These are **real requests of
real users**, used as probes. Every further call that arrives while the probes are out is refused, exactly
as in the open state.

When the probes have all returned, their failure rate is compared with the same threshold: below it, the
breaker closes and the window starts empty; at or above it, the breaker opens again and waits another full
period.

Two details:

- The move from open to half-open normally happens **with the next call** that arrives after the wait. A
  breaker nobody calls stays `OPEN` on every dashboard. With
  `automatic-transition-from-open-to-half-open-enabled: true` a timer thread makes the move on time.
- The wait is a compromise. Short, and a service that is still starting is hit by probes it cannot serve and
  the breaker flaps between open and half-open. Long, and the caller keeps refusing users for a service that
  recovered a minute ago. A wait that grows with every failed probe (an interval function, in Java
  configuration) is the refinement.

### Fallbacks

When the breaker refuses a call, the caller's code still has to return something. A **fallback** is what it
returns instead of the real answer. There are not many kinds:

| Fallback | Example | Honest when |
|---|---|---|
| A cached or stale value | The price list of ten minutes ago | Old data is better than none, and you say that it is old |
| A default | No recommendations; standard delivery time | The feature is optional |
| A reduced answer | The product without its stock level | The caller can show "availability unknown" |
| Accept now, finish later | Take the order, confirm the stock afterwards | The business accepts the risk, and something really finishes it later |
| Another provider | A second payment gateway | You have one |
| **Fail fast, clearly** | `503` with `Retry-After` | Nothing else is true. This is a fallback too |

The last line is underrated. A fallback that invents an answer, say "in stock" when nobody was asked, turns
a visible outage into silent wrong data. When there is no honest substitute, the right fallback is a fast,
well-formed error that tells the caller what happened and when to come back: `503 Service Unavailable` with
a `Retry-After` header, in the same error format as every other error of the API. The decision what the
*user* gets in that case belongs to the use case, not to the client code that talks to the broken service.

A fallback is called for **every** failure of the protected call, not only for an open breaker: the last
failed attempt of a retry arrives there too. It has to tell the cases apart.

### Resilience4j and its modules

**Resilience4j** is a fault-tolerance library for Java. It is a set of small modules, each one pattern, each
usable alone, with no dependency on Spring and no threads of its own unless a module needs them. Each module
has the same three parts: a **configuration**, a **registry** that creates and keeps named instances, and
the instance itself, which *decorates* a call.

| Module | Pattern | What it limits or counts | Says "no" with |
|---|---|---|---|
| `resilience4j-circuitbreaker` | Circuit breaker | Outcomes of recent calls | `CallNotPermittedException` |
| `resilience4j-retry` | Retry | Attempts and the waits between them | The last attempt's own exception |
| `resilience4j-bulkhead` | Bulkhead | Calls in flight at once: a semaphore (`Bulkhead`) or a thread pool with a queue (`ThreadPoolBulkhead`) | `BulkheadFullException` |
| `resilience4j-ratelimiter` | Rate limiter | Calls per period of time | `RequestNotPermitted` |
| `resilience4j-timelimiter` | Time limiter | How long a call that runs **on another thread** may take | `TimeoutException` |

Supporting modules add Micrometer metrics, the annotations, and the Spring Boot integration.

A time limiter is not the same thing as a read timeout. It waits for a `Future` or a `CompletionStage` and
gives up on it; the call therefore has to run on a different thread from the one that waits, and giving up
does not by itself stop the HTTP request that is still under way. For a blocking HTTP client the client's
own read timeout is the simpler and the more exact tool; a time limiter is for asynchronous calls and for
code that has no timeout of its own.

Without Spring, the library is used like this:

```java
CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
        .slidingWindowSize(20)
        .failureRateThreshold(50)
        .waitDurationInOpenState(Duration.ofSeconds(30))
        .build());
CircuitBreaker breaker = registry.circuitBreaker("payments");

Supplier<Receipt> protectedCall = CircuitBreaker.decorateSupplier(breaker, () -> gateway.charge(payment));
Receipt receipt = protectedCall.get();      // or throws CallNotPermittedException without calling
```

`decorateSupplier` returns a new function that asks the breaker first, runs the original, and reports the
outcome. Decorators nest, and **the nesting is the design**: the innermost one is closest to the call.

```
 circuit breaker ( bulkhead ( retry ( the call, with its own timeout ) ) )

 breaker outside the retry   three attempts of one request count as ONE failure, and an open breaker
                             stops the retries as well
 retry outside the breaker   every attempt is counted separately, and the retry keeps knocking on an
                             open breaker unless that exception is excluded from retrying
```

Neither order is wrong in general. It has to be chosen, and it should be visible in the code.

### Configuration by properties

With `resilience4j-spring-boot` on the classpath (version 4 of the integration for Spring Boot 4), every
instance is configured by name under `resilience4j.<module>.instances.<name>`, and shared settings go into
a named base configuration:

```yaml
resilience4j:
  circuitbreaker:
    configs:
      default:                          # for every breaker that says nothing else
        sliding-window-size: 50
        minimum-number-of-calls: 20
        wait-duration-in-open-state: 30s
    instances:
      payments:
        base-config: default
        failure-rate-threshold: 30      # stricter for this one
      recommendations: {}               # the default as it is
  retry:
    instances:
      exchangeRates:
        max-attempts: 3
        wait-duration: 200ms
  timelimiter:
    instances:
      payments:
        timeout-duration: 3s
```

Durations take a unit (`200ms`, `10s`); a bare number is milliseconds. The code refers to an instance only
by its name, so thresholds can be changed per environment, and with central configuration (the next
session) without a new build. A name that has no configuration still works: it gets the defaults of the
table above, which is a classic way to end up with a breaker that needs a hundred calls before it reacts.

With the annotations the same instance is used declaratively:

```java
@CircuitBreaker(name = "payments", fallbackMethod = "payLater")
@Retry(name = "payments")
public Receipt charge(Payment payment) { … }

private Receipt payLater(Payment payment, CallNotPermittedException open) { … }
```

The fallback method has the same parameters plus the exception, and several fallbacks can exist for
different exception types. When several annotations are on one method their order is fixed by the library,
not by the order in the source: `Retry ( CircuitBreaker ( RateLimiter ( TimeLimiter ( Bulkhead ( method )
) ) ) )`, the retry outermost. It can be changed with properties (`resilience4j.retry.retry-aspect-order`
and its siblings). When the order matters and should be read in the code, compose the decorators by hand as
in the diagram above.

### How Spring Cloud CircuitBreaker wraps it

**Spring Cloud CircuitBreaker** is not a circuit breaker. It is a small abstraction with two types, so that
application code does not depend on one library:

```java
public interface CircuitBreakerFactory {                 // simplified
    CircuitBreaker create(String id);
}
public interface CircuitBreaker {
    <T> T run(Supplier<T> toRun, Function<Throwable, T> fallback);
}
```

```java
Receipt receipt = breakers.create("payments")
        .run(() -> gateway.charge(payment),          // the protected call
             failure -> Receipt.pending(payment));   // the fallback, for any failure
```

| Piece | What it is |
|---|---|
| `spring-cloud-starter-circuitbreaker-resilience4j` | The implementation backed by Resilience4j, for blocking code. It also brings Resilience4j's own Spring Boot integration: registries as beans, the `resilience4j.*` properties, the Actuator endpoints |
| `spring-cloud-starter-circuitbreaker-reactor-resilience4j` | The same for reactive code (`ReactiveCircuitBreakerFactory`) |
| `spring-cloud-circuitbreaker-spring-retry` | A second implementation, on Spring Retry |
| `Customizer<Resilience4JCircuitBreakerFactory>` | Configuration in Java, for what properties cannot say |
| Other Spring Cloud projects | OpenFeign (`spring.cloud.openfeign.circuitbreaker.enabled`) and the gateway's circuit-breaker filter use the same factory |

A breaker created with `create("payments")` is the Resilience4j breaker named `payments`: it reads
`resilience4j.circuitbreaker.instances.payments`, lives in the `CircuitBreakerRegistry` and appears in
Actuator under that name.

The wrapper adds two behaviours of its own, and both surprise:

- **A time limiter of one second.** Every `run` is wrapped in a Resilience4j `TimeLimiter`, whose default is
  one second, whether or not you configured any timeout. A call with a read timeout of two seconds is cut
  off at one.
- **Another thread.** Because a time limiter needs a `Future`, the call runs on a thread of a pool that the
  factory owns. Everything that lives on the request's thread is missing there: the logging context with the
  request id, the security context, an open transaction.

Both can be switched off (`spring.cloud.circuitbreaker.resilience4j.disable-time-limiter` and
`disable-thread-pool`), and for a blocking client that has timeouts of its own that is usually right. The
alternative is to keep them and configure the time limiter per instance, and to carry the context over to
the pool's threads.

Older material uses "circuit breaker" in Spring Cloud to mean **Hystrix**: Netflix's library, with
`@EnableCircuitBreaker`, `@HystrixCommand(fallbackMethod = …)`, a thread pool per command and the Hystrix
dashboard. Netflix stopped developing it in 2018 and Spring Cloud removed its support with the 2020.0
release train. The ideas are the ones of this topic; Resilience4j is what took its place.

### What Actuator shows

Resilience4j's Spring Boot integration adds endpoints, a health indicator and metrics. The endpoints have to
be exposed like any other (`management.endpoints.web.exposure.include`).

| Endpoint | Shows |
|---|---|
| `/actuator/circuitbreakers` | Every breaker: state, failure rate, slow-call rate, buffered, failed, slow and not-permitted calls |
| `/actuator/circuitbreakerevents`, `…/{name}`, `…/{name}/{type}` | The last events of a breaker: `SUCCESS`, `ERROR`, `IGNORED_ERROR`, `NOT_PERMITTED`, `STATE_TRANSITION` (how many are kept: `event-consumer-buffer-size`) |
| `/actuator/retries`, `/actuator/retryevents` | The names of the retries; their events: `RETRY` (an attempt failed and another follows), `SUCCESS` (it worked after a retry), `ERROR` (given up) |
| `/actuator/bulkheads`, `/actuator/bulkheadevents` | The names; calls permitted, rejected and finished |
| `/actuator/ratelimiters`, `/actuator/ratelimiterevents` | The names; successful and failed acquisitions |
| `/actuator/health` | A component `circuitBreakers`, for breakers with `register-health-indicator: true`, when `management.health.circuitbreakers.enabled` is `true` |
| `/actuator/metrics` | `resilience4j.circuitbreaker.state`, `.calls`, `.failure.rate`, `.slow.call.rate`, `.buffered.calls`, `.not.permitted.calls`; `resilience4j.retry.calls`; `resilience4j.bulkhead.available.concurrent.calls`; `resilience4j.ratelimiter.available.permissions` |

One decision hides in the health indicator. By default an open breaker is reported in the details
(`CIRCUIT_OPEN`) and does **not** make the service's own health `DOWN`. That is deliberate: an open breaker
means the service is coping with somebody else's failure. If it turned the service `DOWN`
(`allow-health-indicator-to-fail: true`), a platform that restarts unhealthy instances, or a registry that
drops them, would take a working service away because one of its dependencies is ill, and the outage would
spread by exactly the mechanism the breaker exists to stop.

The metrics are what alerts are built on. An alert on a breaker that has been open for five minutes is one
of the cheapest and most useful a team can have, because it names the broken dependency directly.

## 5 · Bulkheads, rate limiters and graceful degradation

### Bulkheads: one compartment per dependency

A ship's hull is divided by walls, the bulkheads, so that a leak floods one compartment and not the ship. In
a service the thing that floods is the pool of request threads, and the leak is a slow dependency.

A **bulkhead** limits how many calls to *one* dependency may be in flight at the same time. With a limit of
five, the sixth caller is told "no room" immediately and its thread is free again. However slow that
dependency becomes, it can never hold more than five of the two hundred threads, and everything that does
not need it keeps working.

| | Semaphore bulkhead | Thread-pool bulkhead |
|---|---|---|
| How | A counter of permits; the call runs on the caller's own thread | A separate, bounded pool with a queue; the call runs there |
| Settings | `max-concurrent-calls` (default 25), `max-wait-duration` (default 0: do not wait for a permit) | `core-thread-pool-size`, `max-thread-pool-size`, `queue-capacity` |
| Cost | Almost none | Threads, and a hand-over per call |
| The request's context (logging, security, transaction) | Stays | Is left behind on the caller's thread |
| Can the caller stop waiting for a call that hangs? | No: it needs the client's own timeout | Yes: the caller waits for a `Future` and can give up |

For a blocking HTTP client that has timeouts, the semaphore is the simple and sufficient choice. The
thread-pool form is what Hystrix did for every command, and it is the right one when the call cannot be
given a timeout any other way.

The limit follows from arithmetic, not taste: calls per second times the time one call normally takes is the
number in flight on a good day. A limit a few times that leaves room for a burst and still caps the damage.
`max-wait-duration: 0` is the bulkhead's version of failing fast; with a wait, the bulkhead becomes a queue,
and a queue in front of a slow service is another place for threads to pile up.

### Timeout, bulkhead and circuit breaker are not three names for one thing

| | Limits | Reacts | Remembers |
|---|---|---|---|
| Timeout | How **long** one call may take | During that call | Nothing |
| Bulkhead | How **many** calls are in flight | At the moment a call starts | Nothing but the current count |
| Circuit breaker | Whether calls are made **at all** | After enough calls have gone badly | The recent past |

A slow dependency with a two-second timeout and no bulkhead still holds a thread for two seconds per
request; at a hundred requests a second that is the whole pool. With a bulkhead of five it holds five. With
a breaker as well, after a few of those calls it holds none.

### Rate limiters: a budget per period

A bulkhead counts calls that are running. A **rate limiter** counts calls that **start**, per period of
time: ten per second and no more. It has two uses that point in opposite directions:

- **In front of your own API**, to protect the service from its callers: a client with a bug, a script, a
  retry storm, a sale that brings ten times the traffic. The answer for a refused request is
  **`429 Too Many Requests`** with a `Retry-After` header.
- **Around an outgoing call**, to protect a dependency from you: a partner API with a contract of a hundred
  calls a minute, a legacy system that falls over at twenty requests a second.

| Resilience4j setting | Meaning | Default |
|---|---|---|
| `limit-for-period` | Permits per period | 50 |
| `limit-refresh-period` | The length of a period; the permits are refilled at its start | 500 ns |
| `timeout-duration` | How long a caller waits for a permit before it is refused | 5 s |

The defaults are not usable as they are: fifty permits every half microsecond is no limit, and five seconds
of waiting turns a limiter into a queue. A limiter in front of an API usually refuses at once
(`timeout-duration: 0`).

Resilience4j's limiter refills all permits at the start of each period, which allows a burst at the boundary
(ten at the end of one second and ten at the start of the next). Other algorithms smooth that: a **token
bucket** refills continuously and allows a bounded burst, a **sliding window** counts the last second
whenever a request arrives. For protecting a service from a flood the difference rarely matters; for
enforcing a contract it can.

Two limits of an in-memory limiter decide where it belongs. It counts **all callers together**, so one
greedy client uses up the budget of everybody. And it counts **per instance**, so three instances allow
three times the rate. A limit per client that holds across instances needs a shared counter, typically in
Redis, and its natural place is the API gateway, where every request passes and the client is known. Inside
one service, a limiter is a last line of defence, not a fair-use policy.

### `503` or `429`: telling the caller what to do next

The status code is an instruction to the caller, and a retrying client reads it as one:

| Status | Meaning | The caller should |
|---|---|---|
| `429 Too Many Requests` | **You** are sending too much | Slow down, and come back after `Retry-After` |
| `503 Service Unavailable` | **I** cannot do it now: something I need is unavailable or overloaded | Try again after `Retry-After`, or tell the user |
| `502 Bad Gateway` | Something behind me answered with an error | Possibly retry |
| `504 Gateway Timeout` | Something behind me did not answer in time | Possibly retry, if the request is safe to repeat |
| `500 Internal Server Error` | A bug | Nothing useful. No fault-tolerance mechanism should ever produce this |

`Retry-After` is the number of seconds to wait (or a date). It turns "it failed" into "it failed, ask again
in ten seconds", which is exactly what a well-behaved client's backoff wants to know.

### Graceful degradation: what the user sees

All of the above is machinery. The question it leads to is a product question: **when a part is missing,
what is the best thing the whole can still do?**

A page of a shop needs the catalogue, prices, stock, recommendations and reviews. If recommendations are
down, an empty strip is a far better page than an error. If stock is unknown, "availability is being
checked" keeps the product visible. Degrading gracefully means that the response gets *worse in proportion
to what is missing*, in the place of failing as a whole.

| What is missing | Degraded answer | What it costs |
|---|---|---|
| An optional feature (recommendations, reviews) | Leave it out | Nothing worth mentioning |
| Fresh data (a price, a stock level) | Show the last known value, marked as such | It may be wrong |
| A step that confirms something (stock, a fraud check) | Accept now, confirm later, and tell the user the state honestly | Some accepted requests will have to be cancelled |
| A step that must not be skipped (taking the payment) | Refuse, quickly and clearly | A lost sale now; no worse damage later |

Three rules keep degradation honest:

1. **It is a business decision, made in advance.** "Do we take orders when we cannot reserve stock?" has an
   owner, and it is not the developer of the HTTP client. In the code it is a setting with a name, not a
   `catch` block that happens to swallow an exception.
2. **The answer says that it is degraded.** A status of its own, a field, a header. An order that is taken
   without a reservation must not look like one that has stock.
3. **Something finishes the job.** "Accept now, confirm later" is a promise. Without the process that comes
   back to those orders when the service has recovered, the system has only moved the failure to a place
   where nobody is looking.

The decision between refusing and accepting is the one from every row of the table: refusing turns customers
away for a fault that is yours; accepting may sell what is not there. Neither is right everywhere. What is
wrong everywhere is not having decided.

## Interview questions

1. **Why is a slow service more dangerous than one that is down?**
   A dead service fails fast and frees the caller's thread. A slow one holds a thread per request for as long
   as the caller is willing to wait; with enough requests the caller runs out of threads and fails for
   everybody, including requests that never needed the slow service. The slow service also still looks
   healthy to the registry.

2. **What is a cascading failure?**
   A failure that spreads from a service to its callers and on to theirs, because each caller ties up its own
   resources (threads, connections) waiting. It travels against the direction of the calls.

3. **Which two timeouts does a remote call have, and what does each tell you when it fires?**
   A connect timeout: the request was never sent, nothing happened. A read timeout: the request was sent and
   no answer came in time, so the outcome is unknown.

4. **Why do timeouts come before retries and circuit breakers?**
   A retry repeats an attempt that ended, and a breaker counts calls that returned. Without a timeout a slow
   call does neither. Many defaults are "no timeout" (the JDK's HTTP client) or far too long (Feign: 60 s to
   read; Hikari: 30 s for a connection).

5. **Which failures should be retried and which not?**
   Retry what may pass: connection failures, timeouts (if the request is safe to repeat), `502`, `503`,
   `504`. Do not retry answers that will not change: `400`, `404`, `409`; and not "the breaker is open" or
   "the bulkhead is full".

6. **What are backoff and jitter, and what does each prevent?**
   Backoff makes the wait grow from attempt to attempt, giving a struggling service more room. Jitter spreads
   each wait at random, so that requests which failed together do not all come back together (the thundering
   herd).

7. **When is a retry unsafe?**
   When the request is not idempotent and its outcome is unknown: a `POST` that timed out may have been
   processed, and a retry does the work twice. Also when several layers retry, because the attempts
   multiply.

8. **What is an idempotency key, who creates it and when?**
   A unique value the caller chooses once, before the first attempt, and sends with every attempt. The
   service stores it with the result, under a unique constraint, and answers a repeat with the stored result
   in the place of doing the work again.

9. **Why is "look the key up, then insert" not enough on the server?**
   Two attempts that arrive together both find nothing and both insert. Only a unique constraint, in the
   same transaction as the work, makes the second one fail.

10. **Describe the states of a circuit breaker.**
    Closed: calls pass and are counted. Open: calls are refused at once, for a configured time. Half-open: a
    few trial calls pass; if they go well the breaker closes, if not it opens again.

11. **What is the sliding window, and what is `minimum-number-of-calls` for?**
    The recent calls the breaker judges by: the last N calls (count-based) or the calls of the last N seconds
    (time-based). The minimum keeps the breaker from concluding anything from too few calls; without it one
    failure after a start is a rate of 100%.

12. **A product is sold out and the inventory service answers `409` to every reservation. Should the
    breaker open?**
    No. A `409` is a correct answer of a healthy service. Such exceptions are listed in `ignore-exceptions`
    so that they are not counted.

13. **What is the slow-call rate for?**
    To open the breaker for a service that still answers correctly but too slowly. Such calls never count as
    failures and still exhaust the caller.

14. **What is a fallback, and what is a good fallback when there is no substitute for the answer?**
    What the caller returns when the protected call is not made or fails: a cached value, a default, a
    reduced answer. When none of those would be true, a fast and well-formed error: `503` with
    `Retry-After`.

15. **What are Resilience4j's modules?**
    Circuit breaker, retry, bulkhead (semaphore or thread pool), rate limiter and time limiter; each has a
    configuration, a registry of named instances and a decorator, and each can be used alone.

16. **How does Spring Cloud CircuitBreaker relate to Resilience4j?**
    It is an abstraction, `CircuitBreakerFactory.create(id).run(call, fallback)`, with Resilience4j as one
    implementation. The breaker it creates is the Resilience4j breaker of that name, configured under
    `resilience4j.circuitbreaker.instances.<id>`. By default it also runs the call on its own thread pool
    with a time limit of one second.

17. **In which order should a circuit breaker and a retry be nested?**
    Usually the breaker outside: the attempts of one request count as one failure, and an open breaker stops
    the retries. With the annotations Resilience4j's default is the other way round, the retry outermost, so
    the order has to be configured or composed by hand.

18. **What does somebody mean by Hystrix?**
    Netflix's circuit-breaker library, the original implementation in Spring Cloud (`@HystrixCommand`). It
    has been in maintenance since 2018 and was removed from Spring Cloud in 2020.0; Resilience4j replaced it.

19. **What does Actuator show about a circuit breaker, and should an open breaker make the service `DOWN`?**
    `/actuator/circuitbreakers` (state, rates, counts), `/actuator/circuitbreakerevents` (transitions and
    refused calls), a health component and Micrometer metrics. No: an open breaker means the service is
    coping. Reporting `DOWN` would let the platform remove a working instance.

20. **What is a bulkhead, and how does it differ from a rate limiter?**
    A bulkhead limits how many calls to one dependency are in flight at once, so that a slow dependency
    cannot take all threads. A rate limiter limits how many calls start per period of time. The first is
    about concurrency, the second about rate.

21. **When do you answer `429` and when `503`?**
    `429` when the caller sends too much: it should slow down. `503` when the service cannot do the work now
    because of something on its own side. Both should carry `Retry-After`.

22. **What does "degrade gracefully" mean, and what makes it honest?**
    The response gets worse in proportion to what is missing in the place of failing as a whole. It is honest
    when the decision was made by the business in advance, the answer says that it is degraded, and
    something completes the work later.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

ShopCentral, with an order-service that copes when inventory-service does not:

- inventory-service has a switch, `/actuator/faults`, that makes it slow or failing while it runs.
- Every remote call of order-service has a connect and a read timeout that is written down, the catalogue
  has a shorter one of its own, and the database has two.
- Lookups in the catalogue and the reservation of stock are retried, up to three attempts, with waits that
  grow and are spread at random. The reservation is a `POST` and still safe to repeat, because its
  `reference` is an idempotency key; after a reservation that got no answer, the checkout releases by that
  key.
- A circuit breaker stands in front of the reservation. After enough failures it stops asking
  inventory-service, answers in milliseconds, tries again by itself after ten seconds, and shows all of it
  in Actuator.
- At most five checkouts wait for inventory-service at once, and order-service accepts ten checkouts a
  second.
- A shopper is not turned away because of a service they cannot see: with inventory-service unavailable the
  order is taken as `AWAITING_STOCK`. One property turns that into a `503` with `Retry-After`.

Only inventory-service is protected in this way. pricing-service has its timeout and nothing else: it is
where you repeat the patterns on your own.

## Feature brief

**As** the team that runs ShopCentral, **we want** a checkout that survives a slow or failing inventory
service, **so that** one broken service does not take the shop down, a shopper gets an answer in a second
and not in ten, and no stock is held for an order that does not exist.

Acceptance criteria:

1. `./mvnw verify` is green with **268 tests, none skipped**: 17 in the starter, 8 in discovery-server, 109
   in catalog-service, 24 in pricing-service, 22 in inventory-service, 88 in order-service.
2. `POST http://localhost:8084/actuator/faults` with `{"delayMs": 3000}` makes every request of
   `/api/inventory/**` take three seconds while `/actuator/health` stays fast and `UP`; `DELETE` switches it
   off.
3. No client of order-service waits for ever: `TimeoutsTest` is green, and you can name the timeout of each
   of the three services and the two of the database.
4. With `{"delayMs": 3000, "delayAt": "after", "requests": 1}` a checkout is `201` and `PLACED` after a
   little over two seconds, and the stock is reserved once.
5. With `refuse` and inventory-service failing every request, checkouts are `502` until the breaker opens;
   the next one is `503` with `Retry-After: 10` in well under a tenth of a second.
   `GET /actuator/circuitbreakers` says `OPEN`, ten seconds after the fault is switched off `HALF_OPEN`, and
   after two orders `CLOSED`.
6. Of eight checkouts sent at once against a slow inventory-service, five wait for it and three are answered
   at once; of sixteen sent at once, six are answered `429` with `Retry-After: 1`.
7. With `accept` and inventory-service failing, a checkout is `201` with `"status": "AWAITING_STOCK"` and
   `"reservationId": null`, and the audit trail says `DEGRADED`.
8. Nothing Resilience4j does is ever answered as a `500`.

How you work: a copy of the starter (or a branch), a green build after every lab, a commit after every lab if
you use Git.

## Before the session

**Stop the previous session's system first.** Run `./stop.sh` (Windows: `.\stop.cmd`) in the folder of the
session you worked in last. Its processes keep their ports otherwise, and the run script would report today's
services as up because the old ones answer its health check, while today's have failed with `Port … was
already in use`.

**You need** JDK 17 or newer, your IDE, and a running Docker engine with the `mysql:8.4` image, as installed
with the course's [set-up guide](../../SETUP.md).

**Open the starter.** Copy this session's `starter/` folder to a place of your own **inside your home
directory** (Colima and Rancher Desktop share only that with containers), and open the copy in your IDE as a
Maven project. The starter is the previous session, finished, plus some code that is not today's lesson.

**Start MySQL with fresh data**, in the folder that holds `compose.yaml`. Today's labs place many orders,
and yesterday's are still there: the stock of the product you order most (forty of `KURTA-M`) and the daily
limit of orders per e-mail address (25) would both run out in the middle of a lab. Stop yesterday's
services if they still run, then:

```
docker compose down -v
docker compose up -d --wait
docker compose ps
```

```
NAME           IMAGE       …   STATUS                    PORTS
sbmc-mysql-1   mysql:8.4   …   Up 10 seconds (healthy)   127.0.0.1:3306->3306/tcp
```

`down -v` deletes the data volume. The databases are created again by the container, and their tables and
seed data by each service's Flyway migrations at its next start.

**The commands of the session.**

| | macOS, Linux | Windows (PowerShell) |
|---|---|---|
| Build and test everything | `./mvnw verify` | `.\mvnw.cmd verify` |
| Run one test class | `./mvnw test -pl order-service -am -Dtest=TimeoutsTest -Dsurefire.failIfNoSpecifiedTests=false` | `.\mvnw.cmd test -pl order-service -am "-Dtest=TimeoutsTest" "-Dsurefire.failIfNoSpecifiedTests=false"` |
| Build the JARs without tests | `./mvnw -q package -DskipTests` | `.\mvnw.cmd -q package -DskipTests` |
| Start the registry and the four services | `./run.sh` | `.\run.cmd` |
| Build again, then start | `./stop.sh` then `./run.sh --build` | `.\stop.cmd` then `.\run.cmd --build` |
| Stop everything except MySQL | `./stop.sh` | `.\stop.cmd` |

`-pl order-service -am` builds one module and the modules it needs; the last option keeps Maven from
complaining that those other modules have no test of that name. For a test in inventory-service the module
is `inventory-service`. Running a test class from your IDE is equivalent and quicker. In PowerShell, put
every `-D…` argument that contains a dot in double quotes.

**Run the first build.** The tests start a MySQL container of their own, so they need Docker but not the
Compose container. The first build of today also downloads the Resilience4j libraries: do it before the
session, with a network. Expected, after about a minute and a half once the libraries are there:

```
[INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 109, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 10
[INFO] Tests run: 88, Failures: 0, Errors: 0, Skipped: 28
[INFO] BUILD SUCCESS
```

The 38 skipped tests are today's work: eight test classes and one single test carry
`@Disabled("enable in Lab N")`, and each lab's Verify removes some.

**Start the system** and send one order, so that you know it works before you break it:

```
./run.sh                                                    (Windows: .\run.cmd)
```

```
Starting discovery-server on port 8761 ...
discovery-server is up: http://localhost:8761/actuator/health
Starting catalog-service on port 8081 ...
Starting pricing-service on port 8082 ...
Starting inventory-service on port 8084 ...
Starting order-service on port 8083 ...
catalog-service is up: http://localhost:8081/actuator/health
pricing-service is up: http://localhost:8082/actuator/health
inventory-service is up: http://localhost:8084/actuator/health
order-service is up: http://localhost:8083/actuator/health
The registry: http://localhost:8761/  (give the services ten seconds to find each other)
```

Wait the ten seconds, then send **the order of today**. It is in `order-service/http/resilience.http` and
in the Postman collection (folder *Fault tolerance*), and every lab sends it again:

```
POST http://localhost:8083/api/orders
Content-Type: application/json

{"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}
```

```
macOS, Linux:    curl -s -w "\n%{http_code} %{time_total}s\n" -X POST http://localhost:8083/api/orders -H "Content-Type: application/json" -d '{"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}'
```

```
{"orderNumber":"SC-1001", … ,"total":{"currencyCode":"INR","centAmount":789412},"status":"PLACED","placedAt":"…","reservationId":"b6f87f0d-d3d1-4394-851c-dba6164e6754"}
201 1.017570s
```

The first request after a start takes about a second, because the JVMs are cold; the next ones take well
under a tenth. **Today the time a request takes is half of what you verify.** The IntelliJ HTTP client, the
VS Code REST Client and Postman all show it beside the status; with `curl`, the `-w` option above prints
it. In PowerShell `curl` is an alias for something else: type `curl.exe`, or use the `http/` files.

**How the system is run today.** As yesterday:

- `run.sh` / `run.cmd` build the JARs if they are missing, start MySQL, start the registry and wait for it,
  then start the four services and wait until each answers its health endpoint. Logs go to `logs/`. A
  service that is already running is left alone.
- After a change to the code: **stop first, then `--build`**. A JAR that is running cannot be replaced on
  Windows, and on macOS and Linux the script would find the old process and leave it alone. Stopping and
  starting takes about a minute; every lab from Lab 3 on does it once.
- A restart also empties everything Resilience4j remembers: a circuit breaker's window, the retry events.
  The fault switch of inventory-service is off again after its restart as well.
- **By hand**, without any script: build the JARs once, then one terminal per application, the registry
  first.

  ```
  ./mvnw -q package -DskipTests                               (Windows: .\mvnw.cmd -q package -DskipTests)

  terminal 1:   java -Xmx256m -jar discovery-server/target/discovery-server.jar
  terminal 2:   java -Xmx256m -jar catalog-service/target/catalog-service.jar
  terminal 3:   java -Xmx256m -jar pricing-service/target/pricing-service.jar
  terminal 4:   java -Xmx256m -jar inventory-service/target/inventory-service.jar
  terminal 5:   java -Xmx256m -jar order-service/target/order-service.jar
  ```

  Stop one with Ctrl+C in its terminal. Only order-service changes from Lab 2 on, so by hand it is enough to
  stop, rebuild and start terminal 5. `spring-boot:run` does not work in a build of several modules: it also
  runs in the parent and in the two library modules, which have no `main` class.
- **The Windows scripts have not been run on a Windows machine by the authors.** If `run.cmd` or `stop.cmd`
  misbehaves on yours, use the by-hand way.

**Watching the log.** Most of today is read in `logs/order-service.log`. Keep it open and following:

```
macOS, Linux:    tail -f logs/order-service.log
PowerShell:      Get-Content logs\order-service.log -Wait -Tail 20
```

**Sending several requests at once.** Lab 5 needs eight and sixteen checkouts that arrive together, which no
`.http` file can do. Paste one of these into the terminal you will use, once; it defines a command. Each
request orders another product for another shopper, so that the requests do not get in each other's way in
inventory-service.

```bash
at_once() {
  n=0
  for sku in KURTA-S KURTA-L SCARF-BLU SHIRT-M SHIRT-L JACKET-M JACKET-L SPEAKER-BLK SPEAKER-BLU \
             HEADPHONES-BLK HEADPHONES-WHT PAN-26 PAN-30 KNIFE-20 BOOK-JAVA-PB BOOK-JAVA-HB; do
    n=$((n + 1)); [ "$n" -le "$1" ] || break
    curl -s -o /dev/null -w "%{http_code} %{time_total}s\n" -X POST "${ORDERS:-http://localhost:8083}/api/orders" \
      -H "Content-Type: application/json" \
      -d "{\"storeKey\":\"in\",\"email\":\"load-$n@example.com\",\"lines\":[{\"sku\":\"$sku\",\"quantity\":1}]}" &
  done
  wait
}
```

```powershell
function At-Once($count) {
  Add-Type -AssemblyName System.Net.Http
  [System.Net.ServicePointManager]::DefaultConnectionLimit = 64
  $orders = if ($env:ORDERS) { $env:ORDERS } else { 'http://localhost:8083' }
  $skus = 'KURTA-S','KURTA-L','SCARF-BLU','SHIRT-M','SHIRT-L','JACKET-M','JACKET-L','SPEAKER-BLK','SPEAKER-BLU',
          'HEADPHONES-BLK','HEADPHONES-WHT','PAN-26','PAN-30','KNIFE-20','BOOK-JAVA-PB','BOOK-JAVA-HB'
  $client = [System.Net.Http.HttpClient]::new()
  $tasks = 1..$count | ForEach-Object {
    $body = '{"storeKey":"in","email":"load-' + $_ + '@example.com","lines":[{"sku":"' + $skus[$_ - 1] + '","quantity":1}]}'
    $client.PostAsync("$orders/api/orders", [System.Net.Http.StringContent]::new($body, [System.Text.Encoding]::UTF8, 'application/json'))
  }
  [System.Threading.Tasks.Task]::WaitAll($tasks)
  $tasks | ForEach-Object {
    $answer = $_.Result
    if ([int]$answer.StatusCode -eq 201) { '201 ' + ($answer.Content.ReadAsStringAsync().Result | ConvertFrom-Json).status }
    else { [string][int]$answer.StatusCode }
  } | Group-Object | Select-Object Count, Name
}
```

`at_once 8` prints one line per request, the status and the seconds it took. `At-Once 8` in PowerShell
prints how many requests got which answer (`201 PLACED`, `201 AWAITING_STOCK`, `503`, `429`), without the
times. The bash function is the one the numbers in this guide were measured with. **The PowerShell function has
not been run on a Windows machine by the authors.** If it does not work on yours, watch the experiment on
the trainer's screen: the test `BulkheadAndRateLimiterTest` proves the same on every machine.

**Memory.** Each JVM is started with `-Xmx256m`; that is the scripts' default and can be changed with the
variable `JVM_ARGS`. Five JVMs take about 1.2 GB beside MySQL's container, the IDE and the browser.

**Ports and other settings.** Every port can be set from the environment, and the tests are not affected by
any of it.

| Variable | Default | Read by |
|---|---|---|
| `MYSQL_PORT` | 3306 | `compose.yaml` (the port published on your machine) and the four services |
| `DISCOVERY_PORT` | 8761 | discovery-server, and the four services to find it |
| `CATALOG_PORT`, `PRICING_PORT`, `ORDER_PORT`, `INVENTORY_PORT` | 8081, 8082, 8083, 8084 | each service, for its own port |
| `JVM_ARGS` | `-Xmx256m` | the scripts: options for every JVM they start |
| `MYSQL_HOST`, `MYSQL_USER`, `MYSQL_PASSWORD` | `localhost`, `shopcentral`, `shopcentral` | the services; the last two also `compose.yaml` |
| `SHOPCENTRAL_CHECKOUT_WHENINVENTORYISUNAVAILABLE` | not set | order-service: `refuse` or `accept`, over what `application.yml` says (Labs 4 and 5) |
| `ORDERS` | `http://localhost:8083` | `at_once` / `At-Once` |

```
macOS, Linux:    export MYSQL_PORT=13306 DISCOVERY_PORT=18761 ORDER_PORT=18083 INVENTORY_PORT=18084
                 ./run.sh

PowerShell:      $env:MYSQL_PORT=13306; $env:DISCOVERY_PORT=18761; $env:ORDER_PORT=18083; $env:INVENTORY_PORT=18084
                 .\run.cmd
```

Set them **once per terminal window, in every terminal you use**. With other ports, change the `@host` and
`@inventory` lines at the top of the files in the `http/` folders and the `…Url` variables of the Postman
environment. The last-but-one line of the table is how any property is set from outside, and it is how this
session changes a setting without editing a file: the property's name in capitals, dots as underscores,
dashes left out. Central configuration arrives in the next session.

**What is already there.** So that the labs stay on today's subject, the starter has:

- In inventory-service, the package `fault`: the settings (`FaultSettings`), the switch (`FaultSwitch`), the
  Actuator endpoint `/actuator/faults` (`FaultsEndpoint`; a custom endpoint was Day 3) with `faults` in the
  exposure list, and a filter that does not apply anything yet. Also `DELETE
  /api/inventory/reservations?reference=`, the release by key that Lab 3 calls.
- In `shopcentral-starter`: `UpstreamException` knows whether it is worth a retry (`worthRetrying()`),
  whether the outcome is unknown (`outcomeUnknown()`) and how long to wait (`retryAfter()`);
  `TooManyRequestsException`; the error contract sets `Retry-After`; and `RequestIdFilter` has an order, so
  that it runs before every other filter.
- In order-service's POM: `spring-cloud-starter-circuitbreaker-resilience4j`, `resilience4j-retry`,
  `resilience4j-bulkhead`, `resilience4j-ratelimiter` and `spring-boot-starter-aspectj`. Read the comments
  there. The disabled tests need them to compile.
- In order-service: `ResilienceLogging` (one log line per retry and per change of a breaker's state, logger
  `resilience`), `ResilienceErrors` and `ResilienceExceptionHandler` (Resilience4j's exceptions become
  `503` and `429` in the error contract), `CheckoutProperties` with the setting
  `shopcentral.checkout.when-inventory-is-unavailable`, the order status `AWAITING_STOCK`, the retry named
  `catalog` in `application.yml` as a worked example, the Actuator exposure list, and in
  `HttpExchangeInventory` the constructor parameters, the imports and `releaseByReference`.
- `order-service/http/resilience.http`, `inventory-service/http/faults.http` and the Postman folders *Fault
  tolerance* and *Fault injection*. Their comments describe the finished session.
- `docs/resilience.md`: every setting of today, the status codes, and what was measured.

**Finding your way.** The starter has `TODO(lab-x.y)` comments, x the lab and y the step. IntelliJ IDEA lists
them under *View → Tool Windows → TODO*; in VS Code search for `TODO(lab-`. Where a step says "replace the
TODO comment", the comment goes and the code comes in its place. `…/order/` below stands for
`order-service/src/main/java/com/shopcentral/order/`, and `application.yml` without a folder is
order-service's from Lab 2 on.

**For the trainer: the clock.** Lab minutes include the few minutes of teaching from the study notes that
open each lab.

| Time | Block |
|---|---|
| 09:10 | Opening: yesterday's dead instance, the feature brief (5) |
| 09:15 | Lab 1 (10) |
| 09:25 | Lab 2 (15) |
| 09:40 | Lab 3 (25) |
| 10:05 | Reserve (5): Lab 3 is the one that runs over |
| 10:10 | **Break.** `./mvnw verify` is green, the system runs with retries |
| 10:25 | Lab 4 (30) |
| 10:55 | Lab 5 (20) |
| 11:15 | Ship it and wrap-up (10) |
| 11:25 | End of the session |

The break comes 60 minutes into the session, at the end of Lab 3. If the room is behind at 10:00, do the
tests of Lab 3 before the break and its restart and "lost answer" request after it: the build is green
either way. In Lab 5 the two experiments with requests sent at once can be done on the trainer's screen
alone if time is short; the code and the tests cannot.

## Lab 1 · Break it on purpose: latency and failures injected into the inventory service (10 min)

### Problem

Yesterday you killed an instance and watched its callers fail. A dead process is the easy case. Nothing in
ShopCentral can be made **slow**, or made to fail every second request, and those are the faults that take
a system down. Before order-service can learn to cope with a sick inventory-service, somebody has to be able
to make inventory-service sick, on demand, and well again.

### Concept

A partial failure is one service of several being slow or wrong while the rest work, and slow is worse than
down, because a slow service holds its callers' threads. To test what a caller does, the fault has to be
available on demand: here a switch in the service itself, off at every start, reachable only through
Actuator, and absent unless a property says so. Recap in
[Study notes §1 · Partial failure, and breaking a service on purpose](#1--partial-failure-and-breaking-a-service-on-purpose).

### Steps

Read first, in `inventory-service/src/main/java/com/shopcentral/inventory/fault/`: `domain/FaultSettings`
(what can be injected: a delay before or after the work, a failure rate, a number of requests),
`application/FaultSwitch` (the settings, in memory; `forThisRequest()` counts down) and `api/FaultsEndpoint`
(`GET`, `POST` and `DELETE /actuator/faults`).

1. **`TODO(lab-1.1)` Switch it on.** In `inventory-service/src/main/resources/application.yml`, at the end,
   replace the TODO comment (two lines) with:

   ```yaml
     fault-injection:
       # A teaching aid, never a production setting. Off at every start, until somebody asks at /actuator/faults.
       enabled: true
   ```

   It belongs under `shopcentral:`, beside `database:`. Look at `FaultInjectionFilter`: its
   `@ConditionalOnProperty` names this property. Without it the filter is not a bean.

2. **`TODO(lab-1.2)` Apply the fault.** In
   `inventory-service/src/main/java/com/shopcentral/inventory/fault/infrastructure/FaultInjectionFilter.java`,
   in `doFilterInternal`, replace the TODO comment (two lines) with:

   ```java
           if (!fault.active()) {
               chain.doFilter(request, response);
               return;
           }
           if (fault.delaysBeforeTheWork()) {
               log.warn("Injected: {} waits {} ms before the work", what, fault.delayMs());
               sleep(fault.delayMs());
           }
           if (fault.failureRate() > 0 && ThreadLocalRandom.current().nextInt(100) < fault.failureRate()) {
               log.warn("Injected: {} fails", what);
               // A filter is outside Spring MVC: no @ExceptionHandler sees an exception thrown here. MVC's own
               // resolver gives the same problem document as a failure in a controller.
               errors.resolveException(request, response, null, new InjectedFaultException());
               return;
           }
   ```

   Read the lines below what you typed: the delay **after** the work lets the request through, keeps the
   answer in a buffer, sleeps, and sends it. The work is done and committed while the caller is still
   waiting. Lab 3 needs exactly that.

3. **Enable the test.** In
   `inventory-service/src/test/java/com/shopcentral/inventory/fault/FaultInjectionTest.java`, delete the line
   `@Disabled("enable in Lab 1")` and the import of `Disabled`.

### Verify

Run `FaultInjectionTest`, from the IDE or with:

```
./mvnw test -pl inventory-service -am -Dtest=FaultInjectionTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 1.648 s -- in com.shopcentral.inventory.fault.FaultInjectionTest
[INFO] BUILD SUCCESS
```

Now the running system. Stop, build, start:

```
./stop.sh                                                   (Windows: .\stop.cmd)
./run.sh --build                                            (Windows: .\run.cmd --build)
```

The requests are in `inventory-service/http/faults.http`. What is injected now:

```
GET http://localhost:8084/actuator/faults
```

```
{"delayMs":0,"delayAt":"before","failureRate":0,"requests":null}
```

Make it slow, then ask for a stock level and for the service's health:

```
POST http://localhost:8084/actuator/faults
Content-Type: application/json

{"delayMs": 3000}
```

```
GET http://localhost:8084/api/inventory/stock/KURTA-M      200 after 3.01 s   {"sku":"KURTA-M","onHand":40,"reserved":3,"available":37}
GET http://localhost:8084/actuator/health                   200 after 0.006 s  "status":"UP"
```

A service that takes three seconds for everything and reports itself healthy: the registry and the load
balancer see nothing wrong with it. Its log, `logs/inventory-service.log`:

```
… WARN … [inventory-service] … c.s.i.fault.application.FaultSwitch      : Fault injection is ON: FaultSettings[delayMs=3000, delayAt=before, failureRate=0, requests=null]
… WARN … [inventory-service] … c.s.i.f.i.FaultInjectionFilter           : Injected: GET /api/inventory/stock/KURTA-M waits 3000 ms before the work
```

Now make it fail, and send the order of today:

```
POST http://localhost:8084/actuator/faults
Content-Type: application/json

{"failureRate": 100}
```

```
GET  http://localhost:8084/api/inventory/stock/KURTA-M     500   {"detail":"Something went wrong on our side", … ,"type":"https://api.shopcentral.example/problems/internal-error", … }
POST http://localhost:8083/api/orders                      502 after 0.03 s
```

```
{"detail":"inventory-service answered with status 500","instance":"/api/orders","status":502,"title":"Bad Gateway","type":"https://api.shopcentral.example/problems/upstream-failure","requestId":"fail-1","service":"inventory-service"}
```

One service of four fails, and the shop takes no orders. Switch the fault off:

```
DELETE http://localhost:8084/actuator/faults
```

Leave the system running.

### Watch out

- **`POST /actuator/faults` answers `200` and nothing becomes slow:** the property of step 1 is missing or
  wrongly indented, so the filter does not exist. The endpoint and the switch are there regardless. This is
  the state of the starter as shipped.
- **`404` for `/actuator/faults`:** the request went to order-service (8083). The switch is in
  inventory-service (8084).
- **The switch is per instance and in memory.** A restart of inventory-service clears it; a second instance
  would have a switch of its own.
- **Only `/api/inventory/**` is affected** (`shouldNotFilter`). Actuator is left alone on purpose: that is
  what makes the service look healthy.
- **`{"delayMs": -1}` is a `400`, not a `500`.** An Actuator operation says "bad request" by throwing
  `InvalidEndpointRequestException`; any other exception from it is a `500`. Find the `catch` in
  `FaultsEndpoint`.
- **A `500` from the filter is still a problem document.** A servlet filter runs outside Spring MVC, where
  no `@ExceptionHandler` reaches; the filter hands the exception to MVC's `HandlerExceptionResolver`.

### Challenge

`{"failureRate": 50}` fails every second request, at random. Send the order six times and count. Then
`{"failureRate": 100, "requests": 2}`, the order three times, and `GET /actuator/faults` afterwards: the
switch has turned itself off. Find the line in `FaultSwitch.forThisRequest` that does it, and say why it
uses `getAndUpdate` on an `AtomicReference` and not a field and an `if`.

### In the real world

Nobody ships a fault switch like this one in a production service; the property that removes it exists so
that it cannot be forgotten there. Teams that inject faults in production do it from outside the code: a
proxy such as Toxiproxy between two services in a test environment, the fault-injection rules of a service
mesh (delay five percent of the requests to one service by two seconds), or a chaos tool that kills
instances on a schedule. What they share with this lab is the method: say in advance what you expect the
system to do, inject one fault, compare, and have a way to stop.

## Lab 2 · Timeouts everywhere, and why they come first (15 min)

### Problem

Switch the three-second delay on again (`{"delayMs": 3000}`) and send the order. It fails with `504` after
two seconds, not three: order-service has had a read timeout of two seconds for every client since Day 3.
That is one number for three very different calls. A lookup of a store by its key gets the same patience as
a price calculation. And two places have no limit that anybody chose: a request waits up to thirty seconds
for a database connection, and a transaction may stay open for ever.

### Concept

Every remote call has a connect timeout and a read timeout, and the libraries' defaults are "for ever" or
close to it. A timeout is set per call, from what that call normally costs, and the database needs them
too. They come first because every other pattern of today counts calls that have ended, and without a
timeout a slow call does not end. Recap in [Study notes §2 · Timeouts first](#2--timeouts-first).

### Steps

1. **`TODO(lab-2.1)` A service may have timeouts of its own.** Open
   `…/order/shared/infrastructure/ClientProperties.java`. The record `Service` already has the two optional
   components `connectTimeout` and `readTimeout`. Replace the two methods that carry the TODO comments with:

   ```java
       public Duration connectTimeout(Service service) {
           return service.connectTimeout() != null ? service.connectTimeout() : connectTimeout;
       }

       public Duration readTimeout(Service service) {
           return service.readTimeout() != null ? service.readTimeout() : readTimeout;
       }
   ```

   `requestFactory(Service)` below them builds the HTTP client's request factory with these two values.

2. **`TODO(lab-2.2)` Every client asks for its own.** Four clients still call `clients.requestFactory()`,
   which gives the defaults. In each place delete the TODO line and change the line under it:

   ```java
   // …/order/catalog/infrastructure/CatalogClientConfiguration.java, in catalogHttpApi
                   .requestFactory(clients.requestFactory(clients.catalog()))

   // the same file, in catalogRestTemplate
                   .requestFactory(() -> clients.requestFactory(clients.catalog()))       // the timeouts are in there

   // …/order/pricing/infrastructure/RestClientPricing.java
                   .requestFactory(clients.requestFactory(clients.pricing()))

   // …/order/inventory/infrastructure/HttpExchangeInventory.java
                   .requestFactory(clients.requestFactory(clients.inventory()))
   ```

3. **`TODO(lab-2.3)` One second for the catalogue.** In `order-service/src/main/resources/application.yml`,
   under `shopcentral.clients.catalog`, replace the TODO comment with:

   ```yaml
         # A lookup by key: an answer that takes longer than a second is not coming.
         read-timeout: 1s
   ```

4. **`TODO(lab-2.4)` The same for Feign.** The checkout looks SKUs up with a Feign client, and Feign has
   timeouts of its own. In the same file, under `spring.cloud.openfeign.client.config`, replace the TODO
   comment with:

   ```yaml
           # ... and one client's own. The name is the one in @FeignClient(name = ...).
           catalog-service:
             read-timeout: 1000
   ```

5. **`TODO(lab-2.5)` The database.** At the top of the same file, under `spring.datasource`, replace the
   TODO comment (two lines) with:

   ```yaml
       hikari:
         # Waiting for a connection from the pool, in milliseconds. Hikari's default: 30 s.
         connection-timeout: 3000
     transaction:
       # A transaction that is still open after this long is rolled back. Spring's default: none.
       default-timeout: 5s
   ```

   Mind the indentation: `hikari` belongs to `datasource`, `transaction` to `spring`.

6. **Enable the test.** In `order-service/src/test/java/com/shopcentral/order/resilience/TimeoutsTest.java`,
   delete the line `@Disabled("enable in Lab 2")` and the import of `Disabled`.

### Verify

Run `TimeoutsTest`:

```
./mvnw test -pl order-service -am -Dtest=TimeoutsTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 18.38 s -- in com.shopcentral.order.resilience.TimeoutsTest
[INFO] BUILD SUCCESS
```

Read the five tests: every client has both timeouts and none is longer than five seconds; the catalogue has
its own; the database has two; and a pricing-service that takes three seconds costs the shopper the read
timeout, not three seconds.

Now the running system. It still runs the build from before this lab, and for inventory-service nothing has
changed: it uses the default of two seconds. Note the stock first, make inventory slow, send the order of
today, switch the fault off:

```
GET    http://localhost:8084/api/inventory/stock/KURTA-M     "reserved":3      (your number may differ)
POST   http://localhost:8084/actuator/faults                 {"delayMs": 3000}
POST   http://localhost:8083/api/orders                      504 after 2.03 s
DELETE http://localhost:8084/actuator/faults
```

```
{"detail":"inventory-service did not answer in time","instance":"/api/orders","status":504,"title":"Gateway Timeout","type":"https://api.shopcentral.example/problems/upstream-failure","requestId":"slow-1","service":"inventory-service"}
```

The timeout did its job: the shopper waited two seconds, not three, and the thread of order-service is
free. Now ask for the stock once more:

```
GET    http://localhost:8084/api/inventory/stock/KURTA-M     "reserved":6
```

Three more are reserved, for an order that does not exist. `logs/inventory-service.log` says why: the
request arrived, waited its three seconds and was then carried out, one second after order-service had
stopped listening.

```
… [slow-1] c.s.i.f.i.FaultInjectionFilter           : Injected: POST /api/inventory/reservations waits 3000 ms before the work
… [slow-1] c.s.i.r.application.ReservationService   : Reserved … for …: [Line[sku=KURTA-M, quantity=3], Line[sku=SPEAKER-BLK, quantity=1]]
```

**A read timeout ends the waiting. It does not undo the request.** That is the problem Lab 3 solves.

### Watch out

- **`TimeoutsTest.aServiceCanHaveATimeoutOfItsOwn` fails:** step 1 is not done; the
  methods still return the defaults.
- **order-service does not start: `Binding validation errors on shopcentral.clients`** after you added a
  second constructor to the record `Service`. With two constructors Spring Boot does not know which one to
  bind through. That is why the record has the static factory `Service.at(url)` and not a short constructor.
- **Feign's timeouts are in milliseconds without a unit** (`1000`), the ones under `shopcentral.clients`
  are durations (`1s`), and Hikari's is milliseconds again. Three libraries, three habits.
- **A connect timeout that fires is reported as "could not be reached" (`503`), a read timeout as "did not
  answer in time" (`504`).** `UpstreamErrors.ofFailure` tells them apart, and from Lab 3 on the difference
  decides whether stock may be held.
- **The transaction timeout does not interrupt Java code.** It is checked when the next statement is sent
  to the database.
- **Not given a timeout: the checkout as a whole.** Its worst case is the sum of its calls, and from Lab 3
  on of their retries.

### Challenge

Give inventory-service half a second without editing a file. Stop the system, set the environment variable
and start again (bash: `SHOPCENTRAL_CLIENTS_INVENTORY_READTIMEOUT=500ms ./run.sh --build`; PowerShell:
`$env:SHOPCENTRAL_CLIENTS_INVENTORY_READTIMEOUT="500ms"` before `.\run.cmd --build`). With the
three-second delay the order now fails after 0.55 seconds. Remove the variable again afterwards (PowerShell:
`Remove-Item Env:SHOPCENTRAL_CLIENTS_INVENTORY_READTIMEOUT`). Which of the three calls of the checkout would
you give the longest timeout, and what would you measure before deciding?

### In the real world

Timeouts are set from measurements, not from round numbers: the 99th percentile of the call under load,
plus a margin, reviewed when the service behind it changes. The budget is set from the outside in. If the
edge gives a request three seconds, the services below share those three seconds, and a client that waits
two seconds for a call inside a request that has one second left is working for nobody. And the most common
finding in a review of a production incident is still the simplest one: a client that somebody added
without a request factory, with no timeout at all.

## Lab 3 · Retries with backoff and jitter; idempotency keys so a retried POST is safe (25 min)

### Problem

Two things are wrong after Lab 2. A single failed call ends the checkout, although the same call a moment
later would often work: yesterday's dead catalogue instance cost every second request. And the reservation
that timed out left stock held that nobody will ever release. The obvious cure for the first, sending the
request again, looks as if it makes the second worse: a repeated `POST` reserves twice.

### Concept

A retry repeats a call that may succeed the next time: after a connection failure, a timeout, a `5xx`;
never after an answer that will not change. The waits grow (backoff) and are spread at random (jitter). A
`POST` may be retried only when the service can recognise the repeat, by an idempotency key that the caller
chose before the first attempt; the same key lets the caller undo what it cannot see. Recap in
[Study notes §3 · Retries, backoff, jitter and idempotency keys](#3--retries-backoff-jitter-and-idempotency-keys).

In ShopCentral the key is already there. The checkout creates an id before step 1 and sends it as the
`reference` of the reservation; inventory-service keeps it in a column with a unique constraint and answers
a second request with the same reference with the reservation the first one made (`200` in the place of
`201`).

### Steps

Read first, in `application.yml`: `resilience4j.retry.instances.catalog`, seven settings with their
comments. And `ResilienceLogging`, which writes one log line per retry.

1. **`TODO(lab-3.1)` Which failures are worth another attempt.** In
   `…/order/shared/infrastructure/WorthRetrying.java`, replace the TODO comment and the `return false;`
   under it with:

   ```java
           return failure instanceof UpstreamException upstream && upstream.worthRetrying();
   ```

   The class is named in `application.yml` as the `retry-exception-predicate`. Open
   `UpstreamException` in `shopcentral-starter`: `worthRetrying` is `true` for "could not be reached", "did
   not answer in time" and a `5xx`, and `false` for a `4xx`. A `404` or a `409` never reaches the predicate
   as an `UpstreamException` at all.

2. **`TODO(lab-3.2)` Retry the three lookups.** In `RestTemplateStoreLookup.find`,
   `FeignProductLookup.bySku` and `HttpExchangeProductLookup.bySku` (all in
   `…/order/catalog/infrastructure/`), replace the TODO comment with:

   ```java
       @Retry(name = "catalog")     // a GET: asking twice is as good as asking once
   ```

   The import of `io.github.resilience4j.retry.annotation.Retry` is already there.

3. **`TODO(lab-3.3)` A retry for inventory.** In `application.yml`, under the retry `catalog`, replace the
   TODO comment with:

   ```yaml
         # Reserving and releasing stock: a POST and a DELETE, safe to repeat because inventory-service makes
         # them so (the reference is an idempotency key).
         inventory:
           max-attempts: 3
           wait-duration: 200ms
           enable-exponential-backoff: true
           exponential-backoff-multiplier: 2
           enable-randomized-wait: true
           randomized-wait-factor: 0.5
           retry-exception-predicate: com.shopcentral.order.shared.infrastructure.WorthRetrying
   ```

4. **`TODO(lab-3.4)` Get that retry by its name.** The reservation is not retried with an annotation: Lab 4
   puts a circuit breaker around it, and the order of the two is to be read in the code. In
   `…/order/inventory/infrastructure/HttpExchangeInventory.java`, replace the TODO comment among the fields
   with the first line and the TODO comment in the constructor with the second:

   ```java
       private final Retry retry;
   ```

   ```java
           this.retry = retries.retry(NAME);
   ```

   `retries` is Resilience4j's `RetryRegistry`, a bean; `NAME` is `"inventory"`. Leave the lines for Labs 4
   and 5.

5. **`TODO(lab-3.5)` Reserve and release inside the retry.** In the same class, in `reserve`, delete the
   `TODO(lab-3.5)` line and change the `return` to:

   ```java
           return retry.executeSupplier(() -> call(() -> inventory.reserve(request)));
   ```

   In `release`, replace the TODO comment and the statement under it with:

   ```java
           retry.executeSupplier(() -> call(() -> {
               inventory.release(reservationId);
               return reservationId;
           }));
   ```

   `call` turns "no answer" into an `UpstreamException`; it has to be inside, so that the retry sees the
   exception its predicate knows. `releaseByReference` below stays one attempt: read its comment.

6. **`TODO(lab-3.6)` Release by the key.** In `…/order/checkout/application/CheckoutFlow.java`, in
   `releaseWhateverIsHeld`, replace the TODO comment (two lines) with:

   ```java
           try {
               inventory.releaseByReference(checkoutId);
               log.warn("checkout {}: the reservation request got no answer; whatever was held under the reference "
                       + "is released", checkoutId);
           } catch (RuntimeException failure) {
               log.error("checkout {}: the reservation request got no answer and the release by reference failed "
                       + "too ({}): stock may still be held under reference {}", checkoutId, failure.getMessage(),
                       checkoutId);
               attempts.record(email, "STRANDED", "stock may still be held under reference " + checkoutId);
           }
   ```

7. **`TODO(lab-3.7)` ... when the outcome is unknown, and only then.** In the same class, in `reserve`, in
   the `catch`, replace the `TODO(lab-3.7)` comment (two lines) with:

   ```java
               if (unavailable.outcomeUnknown()) {
                   releaseWhateverIsHeld(checkoutId, email);
               }
   ```

   Leave the `TODO(lab-5.6)` line and the `throw` under it. `outcomeUnknown()` is `true` only after a
   timeout. A refused connection never delivered the request, and an error status is an answer: in both
   cases there is nothing to release.

8. **Enable the tests.** Delete `@Disabled("enable in Lab 3")` and the import of `Disabled` in three files:
   `order-service/src/test/java/com/shopcentral/order/resilience/RetryTest.java`,
   `inventory-service/src/test/java/com/shopcentral/inventory/reservation/IdempotentReservationTest.java`,
   and, above its last test, `order-service/src/test/java/com/shopcentral/order/discovery/LoadBalancingTest.java`.

### Verify

Run the tests of order-service, then the one of inventory-service:

```
./mvnw test -pl order-service -am -Dtest=RetryTest,LoadBalancingTest -Dsurefire.failIfNoSpecifiedTests=false
./mvnw test -pl inventory-service -am -Dtest=IdempotentReservationTest -Dsurefire.failIfNoSpecifiedTests=false
```

(PowerShell: `"-Dtest=RetryTest,LoadBalancingTest"` in double quotes.)

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 18.26 s -- in com.shopcentral.order.discovery.LoadBalancingTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.449 s -- in com.shopcentral.order.resilience.RetryTest
[INFO] BUILD SUCCESS

[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 24.38 s -- in com.shopcentral.inventory.reservation.IdempotentReservationTest
[INFO] BUILD SUCCESS
```

Read three of them. `IdempotentReservationTest.theSameKeyThreeTimesHoldsTheStockOnceAndAnswersTheSameReservation` (the first test of the
class) is the key seen from the service that honours it.
`RetryTest.aReservationThatTimedOutIsAskedForAgainUnderTheSameKey` is the caller's side: two `POST`s, one
reference, one order. And `LoadBalancingTest.withARetryTheDeadInstanceCostsAWaitAndNoFailure` is yesterday's
Lab 5 with a retry: each attempt asks the load balancer again and gets the next instance, the one that is
alive.

Now the case that could not be handled before: **the lost answer**. Stop, build, start, and send the order
of today once so that the JVMs are warm. Then note the stock, and tell inventory-service to do the work of
the next request and to answer three seconds late, once:

```
./stop.sh                                                   (Windows: .\stop.cmd)
./run.sh --build                                            (Windows: .\run.cmd --build)
```

```
GET  http://localhost:8084/api/inventory/stock/KURTA-M      "reserved":9      (note your number)

POST http://localhost:8084/actuator/faults
Content-Type: application/json

{"delayMs": 3000, "delayAt": "after", "requests": 1}

POST http://localhost:8083/api/orders                       201 after 2.38 s, "status":"PLACED"
GET  http://localhost:8084/api/inventory/stock/KURTA-M      "reserved":12
```

Two seconds of waiting for an answer that did not come, about 0.3 seconds of backoff, a second attempt that
was answered at once. Three more are reserved, not six. `logs/order-service.log`:

```
… [retry-1] c.s.o.checkout.application.CheckoutFlow  : checkout ffbe35a0-… step 1/4 catalog: store in and 2 SKU(s) are known and on sale
… [retry-1] resilience                               : retry 'inventory': attempt 1 failed (inventory-service did not answer in time), next attempt in 289 ms
… [retry-1] c.s.o.checkout.application.CheckoutFlow  : checkout ffbe35a0-… step 2/4 inventory: reservation 64bdee14-… holds the stock
… [retry-1] http.requests                            : POST /api/orders -> 201 (2375 ms)
```

and `logs/inventory-service.log`, where the second request (`200`, 10 ms) overtakes the first (`201`, three
seconds):

```
… [retry-1] c.s.i.r.application.ReservationService   : Reserved 64bdee14-… for ffbe35a0-…: [Line[sku=KURTA-M, quantity=3], Line[sku=SPEAKER-BLK, quantity=1]]
… [retry-1] c.s.i.f.i.FaultInjectionFilter           : Injected: POST /api/inventory/reservations is done, its answer waits 3000 ms
… [retry-1] http.requests                            : POST /api/inventory/reservations -> 200 (10 ms)
… [retry-1] http.requests                            : POST /api/inventory/reservations -> 201 (3023 ms)
```

Your wait will not be 289 ms: it is somewhere between 100 and 300, at random. What the retries did is also
in Actuator:

```
GET http://localhost:8083/actuator/retryevents
```

```
{"retryEvents":[{"creationTime":"…","errorMessage":"com.shopcentral.shared.domain.UpstreamException: inventory-service did not answer in time","numberOfAttempts":1,"retryName":"inventory","type":"RETRY"},{"creationTime":"…","errorMessage":"…","numberOfAttempts":1,"retryName":"inventory","type":"SUCCESS"}]}
```

Leave the system running. **This is the break:** `./mvnw verify` is green, with 15 tests still skipped in
order-service.

### Watch out

- **A retry multiplies what a failure costs.** Make inventory-service slow for every request
  (`{"delayMs": 3000}`) and send the order: `504` after **8.6 seconds**. Three attempts of two seconds, two
  waits, and then two more seconds for a release by reference that did not get an answer either; the audit
  trail (`GET /api/order-attempts`) says `STRANDED`. Switch the fault off afterwards. This is the argument
  for Lab 4.
- **`STRANDED` means "may still be held", not "is held".** In that experiment inventory-service carried out
  all four late requests in the end, the release last, and the stock was back a few seconds after the audit
  trail was written. Nobody in order-service can know that.
- **The retry does nothing: `WorthRetrying` still returns `false`** (step 1), or the retry was put around
  the wrong thing. Without `call(…)` inside it, the retry sees a `ResourceAccessException`, which the
  predicate does not accept.
- **`@Retry` is an aspect.** It works on a call that comes from another bean. A method that calls a
  `@Retry` method of its own class goes past the proxy, and nothing is retried.
- **`max-attempts: 3` is three attempts, not three retries.**
- **Releasing after every failure would double the damage.** With inventory-service answering `500`, a
  checkout that released by reference would first retry the reservation three times and then ask a broken
  service to release stock that was never held. That is what `outcomeUnknown()` is for.
- **`POST /api/orders` itself has no key.** Send the order of today twice and there are two orders. The
  retry you built is between order-service and inventory-service; a shopper's double click is one level up.

### Challenge

Make `POST /api/orders` idempotent. Design it before you write anything: the caller sends a header
`Idempotency-Key`; where is the key stored, in which transaction, and under which constraint? What does a
second request with the same key get: the status, the body, the `Location`? What if its body differs from
the first? And what does the checkout do when the first request with that key is still running? If time
allows, build the simple part: a column `idempotency_key` with a unique constraint in a new Flyway
migration of the `orders` table, and a lookup before step 1.

### In the real world

Payment providers made the idempotency key a habit: every request that moves money carries an
`Idempotency-Key`, and their client libraries retry with it by themselves. Inside a company the same idea
appears as "the caller supplies the id" (a `PUT` to an id the client chose is idempotent by construction)
and, with messaging, as the consumer that remembers which message ids it has processed, because every queue
delivers a message twice now and then. Large systems also budget their retries: a client may retry only as
long as retries are a small share of its traffic, so that a general outage cannot triple the load.

## Lab 4 · The circuit breaker pattern and fallbacks with Resilience4j, watched in Actuator (30 min)

### Problem

With inventory-service failing, every checkout now takes three attempts to fail, and with it slow, eight
and a half seconds. Each of those checkouts holds a thread of order-service all that time, and
inventory-service gets three times the requests while it is in trouble. After the first few failures
order-service has all the information it needs: asking again is pointless for now. Nothing acts on that
information.

### Concept

A circuit breaker records the outcomes of the last calls in a sliding window. Closed, it lets calls pass.
When the failure rate or the rate of slow calls reaches its threshold it opens: calls are refused at once,
without being made. After a wait it half-opens and lets a few trial calls through; they decide whether it
closes or opens again. A fallback is what the caller answers when the call was not made. Resilience4j is
the library; Spring Cloud CircuitBreaker is a thin abstraction over it,
`factory.create(name).run(call, fallback)`. Recap in
[Study notes §4 · The circuit breaker pattern and Resilience4j](#4--the-circuit-breaker-pattern-and-resilience4j).

The fallback of this lab has no substitute reservation to offer. It turns "not asked" into an exception
the error contract knows, a `503` with `Retry-After`. Whether the shopper really gets that `503` is the
checkout's decision, the setting `shopcentral.checkout.when-inventory-is-unavailable`. **This lab needs it
to be `refuse`**, and that is what the starter's `application.yml` says; Lab 5 changes it.

### Steps

1. **`TODO(lab-4.1)` Tell Spring Cloud CircuitBreaker to stay out of the way.** In `application.yml`, under
   `spring.cloud`, replace the TODO comment (two lines) with:

   ```yaml
     circuitbreaker:
       resilience4j:
         # Left alone, Spring Cloud CircuitBreaker runs every protected call on a thread of a pool of its own
         # and cuts it off after ONE second. Our read timeouts are the time limit, and the call stays on the
         # request's thread, where the request id is.
         disable-thread-pool: true
         disable-time-limiter: true
       bulkhead:
         resilience4j:
           # Its built-in bulkhead is a thread pool again. Lab 5 uses a semaphore bulkhead, explicitly.
           enabled: false
   ```

   `circuitbreaker` is at the same depth as `loadbalancer` and `openfeign` above it.

2. **`TODO(lab-4.2)` The breaker's numbers.** In the same file, under `resilience4j`, replace the
   `TODO(lab-4.2)` comment with:

   ```yaml
     circuitbreaker:
       instances:
         inventory:
           # CLOSED: calls pass and are counted. The window is the last 10 calls ...
           sliding-window-type: COUNT_BASED
           sliding-window-size: 10
           # ... and nothing is concluded from fewer than 4.
           minimum-number-of-calls: 4
           # OPEN when half of them failed: no call is made, the caller is answered at once.
           failure-rate-threshold: 50
           # A call slower than this is "slow"; when all calls in the window are slow, the breaker opens too.
           slow-call-duration-threshold: 1500ms
           slow-call-rate-threshold: 100
           # After this long, HALF_OPEN: a few calls are let through as a trial ... (default: 60 s)
           wait-duration-in-open-state: 10s
           automatic-transition-from-open-to-half-open-enabled: true
           # ... this many. If half of them fail, OPEN again; otherwise CLOSED.
           permitted-number-of-calls-in-half-open-state: 2
           # "Not enough stock" is an answer, not a failure of the service: it must not open the breaker.
           ignore-exceptions:
             - com.shopcentral.shared.domain.ConflictException
             - com.shopcentral.shared.domain.NotFoundException
           register-health-indicator: true
           # How many events /actuator/circuitbreakerevents keeps.
           event-consumer-buffer-size: 20
   ```

   `circuitbreaker` here is at the same depth as `retry`. A window of ten and a minimum of four are numbers
   for a classroom, where you send requests by hand.

3. **`TODO(lab-4.3)` Get the breaker by its name.** In `HttpExchangeInventory`, replace the TODO comment
   among the fields with the first line and the one in the constructor with the second:

   ```java
       private final CircuitBreaker breaker;
   ```

   ```java
           this.breaker = breakers.create(NAME);
   ```

   Look at the imports: this `CircuitBreaker` and the `CircuitBreakerFactory` are Spring Cloud's
   (`org.springframework.cloud.client.circuitbreaker`), not Resilience4j's.

4. **`TODO(lab-4.4)` The retry inside the breaker.** In `reserve`, delete the `TODO(lab-4.4)` line and
   change the `return` to:

   ```java
           return breaker.run(
                   () -> retry.executeSupplier(
                           () -> call(() -> inventory.reserve(request))),
                   this::fallback);
   ```

   The breaker is outside: three attempts of one checkout count as **one** failed call, and an open breaker
   stops the retries as well. `release` stays as it is: the compensation is never stopped by the breaker.

5. **`TODO(lab-4.5)` The fallback.** In the same class, replace the TODO comment (two lines) above `call`
   with the method. Type the `TODO(lab-5.3)` line as it is; Lab 5 fills it.

   ```java
       /**
        * What run() calls when the call did not succeed: the breaker is open (the call was never made), or the
        * last attempt failed. There is no reservation to offer in the place of the real one, so the answer is an
        * exception the error contract knows. What to do then is the checkout's decision, not this adapter's.
        */
       private StockReservation fallback(Throwable failure) {
           if (failure instanceof CallNotPermittedException open) {
               log.warn("reserve: the circuit breaker '{}' is open, {} was not asked", NAME, SERVICE);
               throw errors.notAsked(SERVICE, open);
           }
           // TODO(lab-5.3) the bulkhead is full
           if (failure instanceof RuntimeException alreadyOurs) {
               throw alreadyOurs;      // not enough stock (409), or an UpstreamException after the last attempt
           }
           throw new IllegalStateException(failure);
       }
   ```

   Open `ResilienceErrors.notAsked`: it asks the breaker's configuration how long it stays open and puts
   that into the exception, which the error contract answers as `Retry-After`.

6. **`TODO(lab-4.6)` The breaker in the health endpoint.** In `application.yml`, under `management`,
   replace the TODO comment with:

   ```yaml
     health:
       circuitbreakers:
         # A component "circuitBreakers" in /actuator/health, for every breaker with register-health-indicator.
         enabled: true
   ```

   `health` is at the same depth as `info` above it. The exposure list further up already names
   `circuitbreakers`, `circuitbreakerevents`, `retries`, `retryevents`, `bulkheads` and `ratelimiters`.

7. **Enable the tests.** Delete `@Disabled("enable in Lab 4")` and the import of `Disabled` in
   `order-service/src/test/java/com/shopcentral/order/resilience/CircuitBreakerTest.java` and in
   `order-service/src/test/java/com/shopcentral/order/shared/api/ResilienceErrorContractTest.java`.

### Verify

```
./mvnw test -pl order-service -am -Dtest=CircuitBreakerTest,ResilienceErrorContractTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 12.68 s -- in com.shopcentral.order.shared.api.ResilienceErrorContractTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.172 s -- in com.shopcentral.order.resilience.CircuitBreakerTest
[INFO] BUILD SUCCESS
```

Read `CircuitBreakerTest.theBreakerOpensAfterFailuresFailsFastHalfOpensAndClosesAgain`: it is the script of
what you do by hand now. Note the line that counts the requests inventory received: twelve after four
checkouts, and still twelve after the fifth.

Now the running system. **Check the setting first:** `shopcentral.checkout.when-inventory-is-unavailable`
at the end of `application.yml` must say `refuse`. (If you come back to this lab after Lab 5, when the file
says `accept`, set it for this run from outside: bash
`SHOPCENTRAL_CHECKOUT_WHENINVENTORYISUNAVAILABLE=refuse ./run.sh --build`; PowerShell
`$env:SHOPCENTRAL_CHECKOUT_WHENINVENTORYISUNAVAILABLE="refuse"` before `.\run.cmd --build`. With `accept`
you would see orders taken as `AWAITING_STOCK` and never the `503`.)

```
./stop.sh                                                   (Windows: .\stop.cmd)
./run.sh --build                                            (Windows: .\run.cmd --build)
```

**Do not send a normal order first.** The breaker's window is empty after a restart, and the count below
depends on it. The requests are under "Lab 4" in `order-service/http/resilience.http`. The state before:

```
GET http://localhost:8083/actuator/circuitbreakers
```

```
{"circuitBreakers":{"inventory":{"bufferedCalls":0,"failedCalls":0,"failureRate":"-1.0%","failureRateThreshold":"50.0%","notPermittedCalls":0,"slowCallRate":"-1.0%","slowCallRateThreshold":"100.0%","slowCalls":0,"slowFailedCalls":0,"state":"CLOSED"}}}
```

`-1.0%` is "no rate yet": fewer than four calls. Make inventory-service fail every request and send the
order of today **five times**, watching the time of each:

```
POST http://localhost:8084/actuator/faults                  {"failureRate": 100}
POST http://localhost:8083/api/orders                       five times
```

```
502 0.821338s    {"detail":"inventory-service answered with status 500", … ,"status":502, … }
502 0.641181s
502 0.435071s
502 0.550236s
503 0.023941s    Retry-After: 10
```

```
HTTP/1.1 503
X-Request-Id: breaker-5
X-Served-By: order-service:8083
Retry-After: 10
Content-Type: application/problem+json

{"detail":"inventory-service is not available at the moment","instance":"/api/orders","status":503,"title":"Service Unavailable","type":"https://api.shopcentral.example/problems/upstream-failure","requestId":"breaker-5","service":"inventory-service"}
```

Four checkouts took between 0.4 and 0.8 seconds each (three attempts and two waits of 100 to 300 and 200 to
600 ms), and the fifth was answered in 24 milliseconds without inventory-service being asked.
`logs/order-service.log`:

```
… [breaker-4] resilience                               : retry 'inventory': gave up after 3 attempts (inventory-service answered with status 500)
… [breaker-4] resilience                               : circuit breaker 'inventory': CLOSED -> OPEN
… [breaker-5] resilience                               : circuit breaker 'inventory' is open: call not made
… [breaker-5] c.s.o.i.i.HttpExchangeInventory          : reserve: the circuit breaker 'inventory' is open, inventory-service was not asked
```

Actuator, and the health endpoint:

```
GET http://localhost:8083/actuator/circuitbreakers
GET http://localhost:8083/actuator/health
```

```
{"circuitBreakers":{"inventory":{"bufferedCalls":4,"failedCalls":4,"failureRate":"100.0%","failureRateThreshold":"50.0%","notPermittedCalls":1,"slowCallRate":"0.0%","slowCallRateThreshold":"100.0%","slowCalls":0,"slowFailedCalls":0,"state":"OPEN"}}}

"status":"UP", … "circuitBreakers":{"details":{"inventory":{"details":{"failureRate":"100.0%", … ,"failedCalls":4,"notPermittedCalls":1,"state":"OPEN"},"status":"CIRCUIT_OPEN"}},"status":"UNKNOWN"}
```

order-service is `UP`: an open breaker is order-service coping, not order-service broken.

Now let inventory-service recover, and tell nobody:

```
DELETE http://localhost:8084/actuator/faults
```

Wait ten seconds from the moment the breaker opened, and ask for the state again: `"state":"HALF_OPEN"`.
The log has the line, without a request id, because a timer thread made the move:

```
… [ransitionThread] [] resilience                      : circuit breaker 'inventory': OPEN -> HALF_OPEN
```

Send the order twice. Both are `201`, and the second closes the breaker:

```
… resilience                               : circuit breaker 'inventory': HALF_OPEN -> CLOSED
```

Its history:

```
GET http://localhost:8083/actuator/circuitbreakerevents/inventory
```

```
{"circuitBreakerEvents":[{"circuitBreakerName":"inventory","creationTime":"…","durationInMs":547,"errorMessage":"com.shopcentral.shared.domain.UpstreamException: inventory-service answered with status 500","stateTransition":null,"type":"ERROR"}, … ,{ … "stateTransition":"State transition from CLOSED to OPEN","type":"STATE_TRANSITION"},{ … "type":"NOT_PERMITTED"}, … ]}
```

Leave the system running.

### Watch out

- **"Four checkouts" is true only for an empty window.** With one successful order in the window, three
  failures are enough: four calls, 75% failed. With two, two failures are enough: 50% is the threshold.
  When your count differs from the guide's, read `bufferedCalls` and `failedCalls` in
  `/actuator/circuitbreakers`.
- **Without step 1, two things break that look unrelated.** Spring Cloud CircuitBreaker runs every
  protected call on a thread of its own pool and limits it to **one second**. On that thread the logging
  context is empty, so the reservation request goes out without `X-Request-Id` (`CorrelationIdTest` fails),
  and a reservation that takes longer than a second, such as one that is being retried, ends as a
  `TimeoutException` that nothing translates: a `500` (`RetryTest` expects `504` and gets `500`).
  `disable-time-limiter` alone is not enough; the pool stays.
- **`UpstreamException.notAsked` has no cause, on purpose.** Spring MVC looks for an `@ExceptionHandler`
  for an exception *and for its causes*. With the `CallNotPermittedException` as the cause, the handler of
  `ResilienceExceptionHandler` for that type would be found first, and the answer would name the breaker
  (`"service":"inventory"`) in the place of the service.
- **A `409` does not open the breaker**, because `ConflictException` is in `ignore-exceptions`. Order three
  red scarves (there are two) eight times: eight `409`s, and the breaker stays `CLOSED` with nothing
  counted.
- **The `HALF_OPEN` log line has no request id**: with `automatic-transition-from-open-to-half-open-enabled`
  a scheduler thread makes the move. Without that setting the breaker would stay `OPEN` in Actuator until
  the next checkout arrives, however long that takes.
- **A breaker's memory survives a test.** Test classes that share one application share its breakers; a
  test that makes inventory fail leaves the breaker open for the next class. `Upstreams.reset()` resets
  every breaker before each test.
- **The health component says `UNKNOWN`, the service `UP`.** `allow-health-indicator-to-fail: true` would
  make an open breaker turn order-service `DOWN`, and a platform that removes unhealthy instances would
  then remove a working one.

### Challenge

Make a trial call fail. Open the breaker as above, but leave the fault on. After ten seconds the state is
`HALF_OPEN`; send the order twice (`502`, `502`) and look again: `OPEN`, for another ten seconds. Then
predict before you try: with `{"delayMs": 1700}` no call fails, each takes 1.7 seconds. What does the
breaker do after four orders, and which two settings of step 2 decide it?

### In the real world

Production breakers use time-based windows and far larger numbers: the failures of the last minute, at
least fifty calls, a wait of thirty seconds to a minute. Their settings come from the configuration server
so that they can be changed during an incident without a deployment. Every breaker has an alert on "open
for longer than a few minutes", which is the fastest way a team learns that a dependency is down. And
breakers are per *dependency and operation*, not one for the whole application: a breaker shared by a
critical call and an optional one lets the optional one switch the critical one off.

## Lab 5 · Bulkheads and rate limiters; checkout degrades gracefully (20 min)

### Problem

Three things are still open. While the breaker is closed, a slow inventory-service can hold as many threads
of order-service as there are checkouts in flight; the breaker reacts only after several of them have
finished badly. Nothing limits how many checkouts order-service accepts, so a burst is passed on to three
other services at full size. And a shopper is refused, with a correct and polite `503`, because of a
service they have never heard of.

### Concept

A bulkhead limits how many calls to one dependency are in flight at once; one more is refused immediately
and its thread is free. A rate limiter limits how many requests start per period, and answers `429` with
`Retry-After` to the rest. Degrading gracefully is a business decision about what the whole still does when
a part is missing: here, take the order without a reservation and say so in its status. Recap in
[Study notes §5 · Bulkheads, rate limiters and graceful degradation](#5--bulkheads-rate-limiters-and-graceful-degradation).

### Steps

1. **`TODO(lab-5.1)` Get the bulkhead by its name.** In `HttpExchangeInventory`, replace the TODO comment
   among the fields with the first line and the one in the constructor with the second:

   ```java
       private final Bulkhead bulkhead;
   ```

   ```java
           this.bulkhead = bulkheads.bulkhead(NAME);
   ```

2. **`TODO(lab-5.2)` Between the breaker and the retry.** In `reserve`, delete the TODO line and change the
   `return` to:

   ```java
           return breaker.run(
                   () -> bulkhead.executeSupplier(
                           () -> retry.executeSupplier(
                                   () -> call(() -> inventory.reserve(request)))),
                   this::fallback);
   ```

   Read it from the outside in, and compare it with the comment at the top of the class. The bulkhead is
   outside the retry: a checkout keeps its place for all three attempts.

3. **`TODO(lab-5.3)` A full bulkhead in the fallback.** In `fallback`, replace the TODO comment with:

   ```java
           if (failure instanceof BulkheadFullException full) {
               log.warn("reserve: the bulkhead '{}' is full, {} was not asked", NAME, SERVICE);
               throw errors.tooBusy(SERVICE, full);
           }
   ```

4. **`TODO(lab-5.4)` Five at once.** In `application.yml`, under `resilience4j`, replace the
   `TODO(lab-5.4)` comment with:

   ```yaml
     bulkhead:
       instances:
         # At most this many checkouts wait for inventory-service at the same time; one more is refused at once
         # (max-wait-duration 0) and does not take another of Tomcat's threads.
         inventory:
           max-concurrent-calls: 5
           max-wait-duration: 0
   ```

5. **`TODO(lab-5.5)` Ten checkouts a second.** In `…/order/order/api/OrderController.java` (on `place`) and
   in `…/order/cart/api/CartController.java` (on `checkout`), replace the TODO comment with:

   ```java
       @RateLimiter(name = "checkout")     // so many checkouts a second and no more; then 429
   ```

   and in `application.yml` replace the `TODO(lab-5.5)` comment with:

   ```yaml
     ratelimiter:
       instances:
         # The checkout routes of this service, all callers together: so many per period; one more is refused
         # at once (timeout-duration 0) with a 429.
         checkout:
           limit-for-period: 10
           limit-refresh-period: 1s
           timeout-duration: 0
   ```

   The aspect throws `RequestNotPermitted` before the controller method runs;
   `ResilienceExceptionHandler` turns it into the `429`.

6. **`TODO(lab-5.6)` The decision.** In `CheckoutFlow.reserve`, in the `catch`, replace the TODO comment
   and the `throw unavailable;` under it with:

   ```java
               if (properties.getWhenInventoryIsUnavailable() == WhenInventoryIsUnavailable.REFUSE) {
                   throw unavailable;
               }
               log.warn("checkout {} step 2/4 inventory: NOT AVAILABLE ({}), the order goes on without a reservation",
                       checkoutId, unavailable.getMessage());
               attempts.record(email, "DEGRADED", "no reservation: " + unavailable.getMessage());
               return StockReservation.unconfirmed(checkoutId);
   ```

   A `ConflictException`, "not enough stock", is not caught here: it is an answer, and still ends the
   checkout with a `409`. Follow the unconfirmed reservation: `OrderRecorder` stores an order without a
   reservation id as `AWAITING_STOCK`, and the `catch` further up in `run` compensates only a reservation
   that is `confirmed()`.

7. **`TODO(lab-5.7)` Accept.** At the end of `application.yml`, delete the TODO line and change the
   setting:

   ```yaml
       when-inventory-is-unavailable: accept
   ```

8. **Enable the tests.** Delete `@Disabled("enable in Lab 5")` and the import of `Disabled` in
   `BulkheadAndRateLimiterTest.java` and `GracefulDegradationTest.java`, both in
   `order-service/src/test/java/com/shopcentral/order/resilience/`.

### Verify

```
./mvnw test -pl order-service -am -Dtest=BulkheadAndRateLimiterTest,GracefulDegradationTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 17.90 s -- in com.shopcentral.order.resilience.BulkheadAndRateLimiterTest
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.540 s -- in com.shopcentral.order.resilience.GracefulDegradationTest
[INFO] BUILD SUCCESS
```

Read `theBulkheadLetsFiveCheckoutsWaitForInventoryAndRefusesTheRestAtOnce`: eight at once, five `201`,
three `503` with `Retry-After: 1`, and inventory received five requests. Those tests set `refuse`; the
running system below has `accept`.

Stop, build, start (no variable set), and send the order of today once: `201`, `"status":"PLACED"`.

**Degrading.** Make inventory-service fail and send the order five times:

```
POST http://localhost:8084/actuator/faults                  {"failureRate": 100}
POST http://localhost:8083/api/orders                       five times
```

```
201 0.812261s    { … "status":"AWAITING_STOCK","placedAt":"…","reservationId":null}
201 0.727430s    { … "status":"AWAITING_STOCK", … }
201 0.740917s    { … "status":"AWAITING_STOCK", … }
201 0.057139s    { … "status":"AWAITING_STOCK", … }
201 0.050692s    { … "status":"AWAITING_STOCK", … }
```

Every shopper has an order. Three waited for the retries; then the breaker opened (the successful order
before them was the fourth call in its window) and the rest were served as fast as on a good day.
`logs/order-service.log` and the audit trail:

```
… c.s.o.checkout.application.CheckoutFlow  : checkout f41f12e6-… step 2/4 inventory: NOT AVAILABLE (inventory-service answered with status 500), the order goes on without a reservation
… c.s.o.checkout.application.CheckoutFlow  : checkout fa0828ac-… step 2/4 inventory: NOT AVAILABLE (inventory-service is not available at the moment), the order goes on without a reservation
```

```
GET http://localhost:8083/api/order-attempts

[{"email":"asha@example.com","outcome":"PLACED","detail":"SC-1006","at":"…"},{"email":"asha@example.com","outcome":"DEGRADED","detail":"no reservation: inventory-service is not available at the moment","at":"…"}, … ]
```

Switch the fault off (`DELETE http://localhost:8084/actuator/faults`), wait ten seconds, send the order
twice: the breaker is `CLOSED` again and both orders are `PLACED`.

**The bulkhead.** First five ordinary checkouts, so that the breaker's window has successes in it (the
Watch out says why), then a slow inventory-service, then eight at once:

```
at_once 5                                                   (PowerShell: At-Once 5)
POST http://localhost:8084/actuator/faults                  {"delayMs": 1000}
at_once 8
```

```
201 0.041570s
201 0.047628s
201 0.061568s
201 1.059997s
201 1.073597s
201 1.078331s
201 1.086476s
201 1.087738s
```

Five waited their second for inventory-service. Three were turned away by the bulkhead in a few
milliseconds, never sent, and, with `accept`, taken as orders without a reservation:

```
… c.s.o.i.i.HttpExchangeInventory          : reserve: the bulkhead 'inventory' is full, inventory-service was not asked

GET http://localhost:8083/api/order-attempts
… {"email":"load-4@example.com","outcome":"DEGRADED","detail":"no reservation: Too many requests are waiting for inventory-service", … }
```

Switch the fault off.

**The rate limiter.** Sixteen at once, against a healthy system:

```
at_once 16
```

```
201 0.090263s
201 0.099850s
   … eight more 201 …
429 0.003438s
429 0.003667s
429 0.004439s
429 0.004674s
429 0.005012s
429 0.006477s
```

Ten passed and six did not, and one of the six in full:

```
HTTP/1.1 429
Retry-After: 1
Content-Type: application/problem+json

{"detail":"Too many requests; try again shortly","instance":"/api/orders","status":429,"title":"Too Many Requests","type":"https://api.shopcentral.example/problems/too-many-requests","requestId":"76d89fc8-…"}
```

`GET /actuator/bulkheads` and `GET /actuator/ratelimiters` list the two by name:
`{"bulkheads":["inventory"]}`, `{"rateLimiters":["checkout"]}`.

### Watch out

- **With `{"delayMs": 1500}` the bulkhead experiment opens the breaker.** Every call is then "slow"
  (`slow-call-duration-threshold: 1500ms`, `slow-call-rate-threshold: 100`), and the open breaker answers
  the next experiment in the bulkhead's place. Use 1000.
- **A refusal by the bulkhead is a failed call for the breaker**, because the bulkhead is inside it. Three
  refusals and one success are four calls with 75% failed: on an empty window the eight checkouts alone
  open the breaker. That is what the five checkouts before the experiment prevent (after them: ten calls,
  three failed, 30%, `CLOSED`). After `at_once 16` you may well find the breaker `OPEN` for the same
  reason: ten checkouts at once are more than five. Look at `/actuator/circuitbreakers` whenever a result
  surprises you.
- **`at_once 16` shows fewer than ten `201`:** other checkouts used up permits in the same second. Wait two
  seconds and send again.
- **The rate limiter is one bucket for all callers of this instance, in memory.** One greedy client uses
  up everybody's ten, and a second instance of order-service would allow another ten. A limit per client
  across instances needs a shared counter and belongs at the gateway; that is tomorrow.
- **`CheckoutProperties` is bound once, at start-up.** Changing the setting means a restart today. Changing
  it while the service runs is the next session.
- **Nothing turns an `AWAITING_STOCK` order into a `PLACED` one.** The job that comes back to those orders
  when inventory-service has recovered, reserves for them or cancels them, is not built. Until it is, the
  system has made a promise it does not keep.
- **Rarely, one of many checkouts sent at once is a `500` after three seconds**, with `Connection is not
  available, request timed out after 3001ms (total=10, active=10 …)` in the log. Each checkout holds a
  database connection while it stores the order and asks for a second one for the audit trail
  (`REQUIRES_NEW`); ten of them at the same moment hold all ten connections of the pool and wait for an
  eleventh. Lab 2's `connection-timeout` is what ended it after three seconds and not thirty.

### Challenge

Protect the quote. pricing-service has a timeout and nothing else. Give `RestClientPricing.quote` a retry
and a circuit breaker of its own, both named `pricing`, with their settings in `application.yml`, and
decide what the fallback is: can a checkout go on without a price? Then decide whether the rate limiter of
this lab should stand before or after Bean Validation of the request, and why.

### In the real world

Which of `accept` and `refuse` is right is decided by people who do not write code: a shop that sells
concert tickets must never sell a seat twice, a shop that sells books can apologise for one late parcel in
a thousand. What engineering owes them is that the choice exists, has a name, can be changed without a
release, and that degraded orders are counted, visible on a dashboard and followed up. Bulkhead sizes and
rate limits are derived from load tests, not guessed, and rate limits that are part of a contract with a
client are enforced at the edge, per client, with the limit and the remaining budget in response headers.

## Ship it

1. **The whole build from scratch**, with nothing skipped. Stop the system first on Windows, where a running
   JAR cannot be replaced:

   ```
   ./mvnw clean verify                              (Windows: .\mvnw.cmd clean verify)
   ```

   ```
   [INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 109, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 88, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

2. **No leftovers.** Search the project for `TODO(lab-` and for `@Disabled`: none should be found. The
   setting at the end of order-service's `application.yml` says `accept`.

3. **Both answers, one build.** Start the finished system with `refuse` from outside and repeat the
   breaker of Lab 4: four `502`, then `503` with `Retry-After: 10`.

   ```
   macOS, Linux:    ./stop.sh
                    SHOPCENTRAL_CHECKOUT_WHENINVENTORYISUNAVAILABLE=refuse ./run.sh

   PowerShell:      .\stop.cmd
                    $env:SHOPCENTRAL_CHECKOUT_WHENINVENTORYISUNAVAILABLE="refuse"
                    .\run.cmd
                    Remove-Item Env:SHOPCENTRAL_CHECKOUT_WHENINVENTORYISUNAVAILABLE
   ```

   With `refuse`, a slow inventory-service (`{"delayMs": 1000}`), `at_once 5` first (it fills the breaker's
   window; on an empty window eight at once open the breaker, see Lab 5) and then `at_once 8`, the three that the
   bulkhead turns away are `503` with `"detail":"Too many requests are waiting for inventory-service"` and
   `Retry-After: 1`. Then stop and start once more without the variable: the system you leave running
   accepts.

4. **The acceptance criteria.** Walk the eight of the [feature brief](#feature-brief) with your neighbour as
   reviewer. For criterion 8, search `logs/order-service.log` for `-> 500`.

5. **The document.** Read `docs/resilience.md` and put your own times beside the ones measured there.

6. **Commit**, if you work in Git: one commit per lab is ideal.

## Wrap-up: what you can now do

- Explain why a slow service is more dangerous than a dead one, and make a service slow or failing on
  purpose to see what its callers do.
- Give every remote call and the database a timeout, say what each one's expiry means, and argue why
  timeouts come before every other pattern.
- Configure a Resilience4j retry with backoff and jitter, decide which failures it may repeat, and name the
  cost of a retry in seconds.
- Say when a retry is unsafe, and make a `POST` safe to repeat with an idempotency key, including the
  clean-up after a request whose outcome is unknown.
- Describe a circuit breaker's states, sliding window, thresholds and half-open probes, configure one by
  properties, and use it through Spring Cloud CircuitBreaker with a fallback.
- Read a breaker's state, numbers and history in Actuator, and say why an open breaker should not take its
  service down.
- Limit the calls in flight with a bulkhead and the requests per second with a rate limiter, and choose
  between `429` and `503`.
- Tell a fallback from a business decision, and put the decision where it can be changed.

Three questions to take home: Which client in your own system has no timeout, and which one retries a
`POST`? If your slowest dependency took ten seconds for every answer from now on, how many seconds until
your service stops answering anybody? And who in your organisation decides what a customer sees when that
dependency is down?

## Next session

**D5-S2 · Spring Cloud Config.** Every service reads its configuration from one Git repository. Today you
changed a business setting by restarting a service with an environment variable, and the thresholds of a
circuit breaker live in a file inside a JAR. In the next session a config server serves one file per
service and profile from a Git repository, the services fetch their configuration at start-up, a secret is
stored encrypted, and `when-inventory-is-unavailable` changes from `accept` to `refuse` while order-service
keeps running. Its starter is this session, finished.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| The breaker stays `HALF_OPEN` although inventory-service is healthy again | The trial orders are answered `409` (out of stock or the daily limit), and a `409` is ignored by the breaker, so the trials never complete. Order another product or use another e-mail address, or reset the database (`docker compose down -v`, `up -d --wait`). `KURTA-M` (40 in stock, 3 per order) can run out by Lab 5 if you did the Challenges. |
| `409` with `"detail":"Only 1 of KURTA-M available, 3 wanted"` for the order of today | The stock is used up: there are forty, and every order of today takes three. Order `KURTA-L` in its place, or start from fresh data: `./stop.sh`, `docker compose down -v`, `./run.sh`. |
| `409` that mentions the daily limit | An e-mail address may place 25 orders in 24 hours, and yesterday's count. Use another address in the request, or start from fresh data as above. |
| `docker compose up`: `port is already allocated`, or a service: `Port 8083 was already in use` | Something else holds the port; often a service of an earlier run. `./stop.sh` or `.\stop.cmd`, then look for stray `java` processes with `jps -lm`. For a port you cannot free, use the variables in [Before the session](#before-the-session), in every terminal. |
| A service: `Communications link failure` | MySQL is not running, or the service looks at another port than Compose published. `docker compose ps`; check `MYSQL_PORT` in **this** terminal. |
| A service fails at start with a Flyway error after `docker compose down -v` | The container was started again before the old one was gone, or by another Compose project. `docker compose down -v`, `docker compose up -d --wait`, then `./run.sh`. |
| `503` with `"detail":"inventory-service could not be reached"` in the first seconds after a start | The load balancer has no instance yet. Wait ten seconds. |
| `POST /actuator/faults` is `200` and nothing changes | Lab 1 step 1: `shopcentral.fault-injection.enabled` is missing or wrongly indented in inventory-service's `application.yml`, or the JAR is older than the file (`--build`). |
| Everything is slow or failing and you did not ask for it | A fault is still switched on. `DELETE http://localhost:8084/actuator/faults`. |
| Orders are `AWAITING_STOCK` although inventory-service is well | The breaker is open or half-open. `GET http://localhost:8083/actuator/circuitbreakers`; wait ten seconds and send two orders. |
| Lab 4: orders are `201` `AWAITING_STOCK`, never `503` | The setting is `accept`: you are past Lab 5 step 7. Start with `SHOPCENTRAL_CHECKOUT_WHENINVENTORYISUNAVAILABLE=refuse`. |
| Lab 5: orders are `503`, never `AWAITING_STOCK` | The variable `SHOPCENTRAL_CHECKOUT_WHENINVENTORYISUNAVAILABLE` is still set in this terminal, or step 7 is not done, or the JAR is older than the file. |
| The breaker opens after two or three checkouts, not four | Earlier successful calls are in its window. See the first Watch out of Lab 4. |
| order-service does not start: `Failed to bind properties under 'resilience4j…'` or a YAML error | An indentation mistake in `application.yml`. `retry`, `circuitbreaker`, `bulkhead` and `ratelimiter` are all two spaces under `resilience4j`; the second `circuitbreaker` block belongs under `spring.cloud`. |
| order-service does not start: `ClassNotFoundException: …WorthRetrying` | The class name in `retry-exception-predicate` is misspelt. |
| A test of Lab 3 or 4 answers `500` where `502` or `504` is expected, or `CorrelationIdTest` fails | Lab 4 step 1 is missing: Spring Cloud CircuitBreaker's thread pool and one-second limit are active. |
| `CircuitBreakerTest`: `NullPointerException` at `get("circuitBreakers")` | Lab 4 step 6 (`management.health.circuitbreakers.enabled`) or `register-health-indicator` in step 2 is missing. |
| `at_once`: `command not found` | The function lives in the terminal it was pasted into. Paste it again in this one. |
| `At-Once` prints nothing useful or throws | It was not tested on Windows. Tell the trainer what it printed, and watch the two experiments on the trainer's screen; the tests of Lab 5 prove the same. |
| The machine slows to a crawl, or a JVM is killed while starting | Five JVMs, MySQL, an IDE and a browser on 8 GB. Close what you can, then give each JVM less: `JVM_ARGS=-Xmx192m ./run.sh` (PowerShell: `$env:JVM_ARGS="-Xmx192m"` before `.\run.cmd`). Run the tests with the system stopped. |
| `./mvnw verify` fails while the system is running, on Windows: `Failed to delete …\target\….jar` | A running JAR cannot be replaced. `.\stop.cmd` first. |
| Windows: `run.cmd` starts nothing, or `stop.cmd` leaves processes behind | The scripts were not tested on Windows. Use the by-hand way of [Before the session](#before-the-session); `jps -lm` lists what is running and `taskkill /PID <id> /F` ends one. |
| Tests: `Could not find a valid Docker environment` | The Docker engine is not running, or Testcontainers cannot find it. With Colima, the build from a terminal finds it by itself (a Maven profile in the parent POM); for tests run from the IDE, set `DOCKER_HOST` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` as the comment in that profile says. |
| PowerShell: Maven reports an unknown lifecycle phase such as `.failIfNoSpecifiedTests=false` | The `-D` argument was split at the dot. Put it in double quotes. |
| PowerShell: `curl` prints an object, or fails on `-H` | `curl` is an alias there. Use `curl.exe`, the `http/` files or Postman. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the session is in the `solution` folder on the `solution` branch, but parts of it only work once every lab is done. The next session starts from its own starter, so nothing is lost. |

<!-- /portal:hands-on-lab -->
