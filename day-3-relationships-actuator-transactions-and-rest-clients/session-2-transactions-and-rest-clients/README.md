# D3-S2 · Transactions and REST clients

**Orders arrive, and the services start calling each other.** Day 3 · Session 2 · 110 minutes · about 95 minutes
of labs · runs: three services, `catalog-service` on 8081, `pricing-service` on 8082 and `order-service` on
8083, MySQL 8.4 in a container on port 3306

<!-- portal:study-notes -->

## 1 · Transactions: `@Transactional`, rollback rules and propagation

### What a transaction promises, and what it costs

Placing an order writes several rows: the order, its lines, the cart that is now closed, the counter that hands
out order numbers. A transaction makes those writes **one** change: all of them are in the database afterwards,
or none of them is. That is the A of ACID, and it is the property this topic is about.

| Letter | Promise | Who keeps it |
|---|---|---|
| Atomicity | All the writes of the transaction, or none | The database: `COMMIT` or `ROLLBACK` |
| Consistency | Constraints hold before and after | The database (keys, `NOT NULL`) and your code (business rules) |
| Isolation | Concurrent transactions do not see each other's half-done work | The database; how strictly is the isolation level. MySQL's InnoDB default is `REPEATABLE READ` |
| Durability | What was committed survives a crash | The database's log |

The cost is easy to forget. A transaction is bound to **one database connection** from its start to its
commit. While it is open the connection cannot serve anybody else, and the rows it changed are locked. A
connection pool has ten connections by default. A transaction should therefore be as short as the work that
has to be atomic, and no longer.

In plain JDBC a transaction is three calls on a connection, and the difficulty is making sure that every
method involved uses the same connection:

```java
connection.setAutoCommit(false);
try {
    insertOrder(connection, order);
    closeCart(connection, cartId);
    connection.commit();
} catch (Exception e) {
    connection.rollback();
    throw e;
}
```

### The proxy: where `@Transactional` actually runs

`@Transactional` is not a keyword and does nothing by being written. It is metadata. When Spring creates a
bean whose class or methods carry it, it does not hand out the object itself but a **proxy**: a generated
subclass that holds the real object. Every caller that got the bean by injection calls the proxy.

```
caller ──► proxy (generated subclass)                         the real object
            1. ask the transaction manager for a transaction
               (take a connection, setAutoCommit(false),
               bind it to the current thread)
            2. ───────────────────────────────────────────►   your method runs; every repository,
                                                              JdbcTemplate and EntityManager on this
            3. ◄───────────────────────────────────────────   thread finds the bound connection
               returned normally: commit
               threw: look at the rollback rules, then
               roll back or commit
            4. release the connection
```

The transaction manager is `JpaTransactionManager` in an application with JPA; Spring Boot configures it. It
binds the connection (and the JPA persistence context) to the **thread**, which is how `JdbcTemplate` and a
Spring Data repository called from the same method end up in the same transaction without being told.

Everything that surprises people about `@Transactional` follows from the proxy:

| Situation | What happens | Why |
|---|---|---|
| A method of the class calls another method of the same class that has `@Transactional` | The annotation of the second method is ignored | The call is `this.other()`. It never passes the proxy. This is **self-invocation** |
| `@Transactional` on a `private` method | Ignored, silently | A subclass cannot override a private method |
| `@Transactional` on a `final` method or class | Ignored, or the application fails to start | The same reason |
| The object was made with `new` | No transaction | Nobody made a proxy for it |
| Work handed to another thread inside the method | Runs outside the transaction | The transaction is bound to the calling thread |

The usual cure for self-invocation is to move the transactional method into a bean of its own, so that the
call crosses a proxy. It is also the better design: a class whose only job is "the atomic part" is easy to
read and to test.

```java
@Service
class TransferService {                 // not transactional: validates, calls other systems
    private final TransferWriter writer;
    …
    void transfer(Transfer t) {
        check(t);
        writer.write(t);                // through the proxy of TransferWriter
    }
}

@Service
class TransferWriter {
    @Transactional
    public void write(Transfer t) { … } // the atomic part, and nothing else
}
```

### Rollback rules: which exceptions undo the work

When the method throws, the proxy decides between rollback and commit by the **type** of the exception:

| The method ends with | Default |
|---|---|
| A normal return | Commit |
| A `RuntimeException` or an `Error` | Rollback |
| A **checked** exception (`Exception` that is not a `RuntimeException`) | **Commit** |

The third line is the one that bites. The rule was taken over from EJB, where a checked exception meant "a
business outcome the caller will handle" and an unchecked one meant "something is broken". Whatever one thinks
of the reasoning, it is the default, and code that throws a checked business exception from a transactional
method commits everything it wrote before the `throw`.

Two attributes change the rule for one method or class:

```java
@Transactional(rollbackFor = InsufficientFundsException.class)      // a checked exception that must undo
@Transactional(noRollbackFor = AuditWarningException.class)         // an unchecked one that must not
```

Three more things belong here:

- **A caught exception rolls nothing back.** The proxy only sees what leaves the method. If the method
  catches the exception and returns normally, the transaction commits.
- **`setRollbackOnly`.** Code that wants a rollback without throwing can mark the transaction:
  `TransactionAspectSupport.currentTransactionStatus().setRollbackOnly()`. Rare, and a throw is clearer.
- **`UnexpectedRollbackException`.** An inner method that joined the transaction throws a
  `RuntimeException`; the outer method catches it and returns normally. The inner proxy had already marked the
  shared transaction rollback-only, so the outer commit cannot happen, and the outer caller gets this
  exception. It means: somebody caught an exception that had already doomed the transaction.

Spring also honours `jakarta.transaction.Transactional`, the annotation of the Jakarta specification. Its
attributes differ (`rollbackOn`, `dontRollbackOn`, no `readOnly`). Pick one of the two per code base; this
course uses Spring's.

### Propagation: what happens when a transactional method calls another

Propagation answers one question: this method needs to run, and the caller may or may not have a transaction
already; what now?

| Propagation | The caller has a transaction | The caller has none | Use it for |
|---|---|---|---|
| `REQUIRED` (default) | Join it | Start one | Almost everything |
| `REQUIRES_NEW` | Suspend it, start a second one on a **second connection**, commit that, resume the first | Start one | Work that must survive the caller's rollback: an audit trail, a counter of attempts |
| `MANDATORY` | Join it | Throw `IllegalTransactionStateException` | A method that is only correct as part of somebody's larger unit of work |
| `SUPPORTS` | Join it | Run without | Reads that do not care |
| `NOT_SUPPORTED` | Suspend it, run without | Run without | A slow read that must not hold the caller's locks |
| `NEVER` | Throw | Run without | A guard: "this must not be called inside a transaction" |
| `NESTED` | A savepoint inside the same transaction | Start one | Partial rollback. Works with plain JDBC; not with JPA and Hibernate |

"Join" means exactly that: there is still **one** transaction, with one commit at the outermost method. A
`REQUIRED` method that throws a `RuntimeException` therefore rolls back the caller's work as well.

`REQUIRES_NEW` has a price that is invisible in the code: while the inner transaction runs, the request holds
two connections. With a pool of ten, ten concurrent requests that are each inside an outer transaction and now
ask for a second connection wait for each other for ever (until the pool's timeout). Use it where it is
needed, not as a habit.

### Where the transaction boundary belongs

- **On the use case, not on the repository alone.** A repository method per statement, each with its own
  transaction, is the same as no transaction: the first write commits before the second is tried. The
  boundary belongs on the method that knows what "one change" is.
- **Not around a call to another system.** A request to another service can take seconds; a transaction that
  waits for it holds a connection and row locks for those seconds. Do the remote calls first, without a
  transaction, then write in one short transaction.
- **`readOnly = true` for reads.** It lets Hibernate skip dirty checking and tells the driver and the
  database that no write will come. It is a hint, not a lock.
- **On the class or on the method.** On the class it applies to every public method; a method-level
  annotation replaces the class-level one for that method, attribute for attribute. It does not merge.
- **Isolation and timeout** exist as attributes too (`isolation = …`, `timeout = 5`). Leave isolation at the
  database's default unless you can name the anomaly you are preventing.

A transaction ends at the database. What happened in another service, in a message broker or in an e-mail
that was sent is not rolled back by it. That gap is the subject of Day 4 (compensation) and Day 7 (events).

## 2 · Optimistic locking with `@Version`

### The lost update

Two people, or two browser tabs of one person, read the same row, each changes it, each writes it back. The
second write is based on what was read **before** the first write, and overwrites it. Nobody gets an error.
One change is gone.

```
tab one:  read quantity = 1                      write quantity = 1 + 1 = 2
tab two:       read quantity = 1                                           write quantity = 1 + 5 = 6
                                                                           seven were put in; six are there
```

A transaction around each "read, change, write" does not help when the read and the write happen in different
requests, minutes apart, with a person thinking in between. No database transaction can stay open across
that, and none should.

### Two ways to prevent it

| | Pessimistic locking | Optimistic locking |
|---|---|---|
| Idea | Lock the row when reading it; others wait | Lock nothing; when writing, check that nobody else wrote in between |
| In SQL | `SELECT … FOR UPDATE` | `UPDATE … SET …, version = 4 WHERE id = ? AND version = 3` |
| In JPA | `@Lock(LockModeType.PESSIMISTIC_WRITE)` on a repository method | `@Version` on a field of the entity |
| A conflict looks like | A wait, then a timeout or a deadlock | An exception for the one who came second |
| Works across requests | No: the lock ends with the transaction | Yes: the version is a number, it can travel to a browser and back |
| Good when | Conflicts are frequent and the work is short (taking the last seat, a balance) | Conflicts are rare and the "think time" is long (editing a cart, a form, a document) |

Most web applications want the optimistic kind for anything a person edits.

### What `@Version` does

One field of the entity, an `int`, a `long` or a timestamp, is marked `@Version`. From then on Hibernate does
two things on every update of that entity:

```sql
update carts set status=?, updated_at=?, version=? where id=? and version=?
```

It sets the version to the old value plus one, and it adds the old value to the `WHERE` clause. Then it reads
the number of rows the statement changed. One row: fine. No row: the row is no longer at the version this
transaction read, so somebody else wrote first. Hibernate throws, and Spring translates the exception into
`ObjectOptimisticLockingFailureException`, a subclass of `OptimisticLockingFailureException`.

Rules that follow:

- **The application never sets the version.** It reads it and hands it around; Hibernate counts.
- **A change to a collection the entity owns counts** as a change to the entity. A cart whose lines changed
  gets a new version although no column of the cart's own row did.
- **Bulk statements bypass it.** `update Cart c set c.status = …` in JPQL, or plain SQL, changes rows without
  touching the version unless the statement does so itself.
- **Nothing waits.** There is no lock, so there is no deadlock and no timeout. The cost of a conflict is paid
  only when one happens, by the one who came second.

### The version has to travel

`@Version` alone protects against two transactions that overlap **in time**: both read version 3, both try to
write `where version = 3`, one of them finds no row.

The two browser tabs do not overlap. Tab two sends its change long after tab one's transaction is over. The
server then reads the row again (now at version 4), applies tab two's change and writes
`where version = 4`, which succeeds. The check passed because the server compared the row with itself.

For the check to mean something, the version the **client saw** must come back with the change, and the
server must compare *that* with the row:

```
GET  /api/documents/7          → {"id": 7, "title": "Draft", "version": 3}
PUT  /api/documents/7            {"title": "Final", "version": 3}       ← the version the client saw
                               → 200 {"…", "version": 4}                 or 409 when the row is no longer at 3
```

So there are two checks, for two different races: the version from the request against the row as loaded
(the second tab, minutes later), and Hibernate's `where version = ?` at the flush (two requests in the same
millisecond that both passed the first check).

HTTP has a standard way to carry the version in headers instead of the body: the server sends
`ETag: "3"` with the resource, the client sends `If-Match: "3"` with the change, and a mismatch is answered
`412 Precondition Failed`. Both designs are common. A version in the body is simpler to use from a form; the
headers keep the representation clean and work with caches.

### What the caller sees, and what to do about it

An optimistic-locking failure is not a server error. Nothing is broken; the caller's picture of the data is
out of date. The honest status is `409 Conflict` (or `412` with `If-Match`), with a body that says what to do:
read again, show the person the current state, repeat the change if it still makes sense.

Whether the server should retry by itself depends on the operation. "Add one to the stock" can be retried
blindly: it means the same on any version. "Set the quantity to 3 because I saw 1" cannot: the person decided
on the basis of what they saw. When in doubt, tell the caller.

## 3 · REST clients: `RestClient`, `RestTemplate`, headers, timeouts and error mapping

### The clients a Java service can use

A REST client is the mirror image of a controller: it builds a request, sends it, reads the status, the
headers and the body of the response, and turns the body into an object.

| Client | Since | Style | Status today |
|---|---|---|---|
| `HttpURLConnection` | JDK 1.1 | Low level, blocking | Works; nobody writes it by choice |
| `java.net.http.HttpClient` | JDK 11 | Builder API, blocking or `CompletableFuture`, HTTP/2 | Current; no JSON mapping of its own |
| Apache HttpClient, OkHttp, Jetty client | | Libraries with connection pools and many knobs | Current; often used *underneath* Spring's clients |
| **`RestTemplate`** | Spring 3.0 (2009) | Template methods: `getForObject`, `postForEntity`, `exchange` | The client of most existing Spring code. In maintenance mode for years; **deprecated from Spring Framework 7.1** and marked for removal |
| `WebClient` | Spring 5.0 (2017) | Fluent, reactive (`Mono`, `Flux`) | Current; the choice in a reactive application |
| **`RestClient`** | Spring 6.1 (2023) | Fluent, blocking | **The current client for Spring MVC applications** |
| `@HttpExchange` interfaces | Spring 6.0 | Declarative: an interface, no implementation | Current; sits on top of `RestClient` or `WebClient` (topic 4) |
| OpenFeign | Spring Cloud | Declarative | Widely used with service discovery (Day 4) |

`RestTemplate`, `RestClient` and `WebClient` do not open sockets themselves. They delegate to a **request
factory**, which wraps one of the HTTP libraries above. What you choose in Spring is the programming model;
what is underneath decides about connection pooling, HTTP/2 and timeouts.

### The request: method, URI, headers, body

An HTTP request has four parts, and a client call names each of them.

```
POST /api/pricing/quotes HTTP/1.1            method and URI
Host: localhost:8082
Content-Type: application/json               the media type of the body I am sending
Accept: application/json                     the media types I am able to read in the answer
                                             (blank line)
{"currencyCode": "INR", "lines": […]}        body
```

The two headers are a pair that is often confused:

| Header | Says | Set on | The server's answer when it cannot comply |
|---|---|---|---|
| `Content-Type` | "The body of **this message** is in this format" | Any message with a body: a POST or PUT request, and every response with a body | `415 Unsupported Media Type` |
| `Accept` | "In the **response**, I can read these formats", in order of preference | Requests | `406 Not Acceptable` |

A GET has no body and therefore no `Content-Type`. Every request that expects a body back should send
`Accept`. Leaving it out works until the day the server learns a second format and picks the other one. This
exchange of preferences is **content negotiation**; on the server side the same two headers select the
message converter, as you saw with `@RequestBody` and `@ResponseBody` on Day 2.

Errors have a media type of their own: a service that answers errors as `ProblemDetail` sends
`Content-Type: application/problem+json`. A client that asks for `application/json` has to be ready to
receive that as well, and to read the status before it reads the body.

### `RestClient`: the fluent API

A `RestClient` is built once, with everything that is the same for every call to one service, and is then
used for many requests. It is immutable and safe to share between threads.

```java
RestClient inventory = builder                       // a RestClient.Builder, see below
        .baseUrl("http://localhost:8084")
        .defaultHeader("X-Client", "order-service")
        .build();

// GET, with a path variable and a query parameter
StockLevel level = inventory.get()
        .uri("/api/stock/{sku}?warehouse={w}", "KURTA-M", "blr")
        .accept(MediaType.APPLICATION_JSON)
        .retrieve()
        .body(StockLevel.class);

// POST with a body; the answer with its status and headers
ResponseEntity<Reservation> answer = inventory.post()
        .uri("/api/reservations")
        .contentType(MediaType.APPLICATION_JSON)
        .accept(MediaType.APPLICATION_JSON)
        .body(new ReserveRequest("KURTA-M", 3))
        .retrieve()
        .toEntity(Reservation.class);
URI created = answer.getHeaders().getLocation();

// A generic type needs a type reference, because List<StockLevel>.class does not exist
List<StockLevel> all = inventory.get().uri("/api/stock").retrieve()
        .body(new ParameterizedTypeReference<List<StockLevel>>() { });
```

Read the chain as the four parts of the request, then `retrieve()`, then what you want from the response:
`body(Type)`, `toEntity(Type)` or `toBodilessEntity()`. The request is sent when one of those three is called,
not at `retrieve()`.

**Where the builder comes from matters.** In a Spring Boot application, inject `RestClient.Builder` instead of
calling `RestClient.builder()`:

- Boot's builder is pre-configured with the application's JSON mapper, with metrics and tracing
  (`http.client.requests`), and with every `RestClientCustomizer` bean of the application.
- It is a **prototype** bean: every injection point gets a fresh copy, so the base URL one client sets does
  not leak into another.
- If you declare a `RestClient.Builder` bean of your own, Boot's steps back, and its customizers with it.
  A builder of your own that should still be configured the Boot way is made with Boot's
  `RestClientBuilderConfigurer`: `configurer.configure(RestClient.builder())`.

### Timeouts: the first thing a client needs

Called through a method, another module answers or throws. Called over a network, another service has a third
option: it says nothing. A client without a timeout then waits, and the thread that waits is one of the
server's request threads. Enough waiting threads and the calling service stops answering as well. One slow
service has taken a second one down.

| Timeout | Limits | Typical value between services in one data centre |
|---|---|---|
| Connect timeout | The time to open the TCP connection | Short, well under a second to one second: an address that does not answer the handshake is down |
| Read timeout | The time to wait for the response once the request is sent | From the slowest acceptable answer of that call: one to a few seconds |

The uncomfortable fact: **the default of most Java HTTP clients is no timeout at all.** That includes the
JDK's `HttpClient`, which Spring uses when no other library is on the classpath. Timeouts are set on the
request factory:

```java
ClientHttpRequestFactory factory = ClientHttpRequestFactoryBuilder.detect()
        .build(HttpClientSettings.defaults().withTimeouts(Duration.ofSeconds(1), Duration.ofSeconds(2)));

RestClient client = builder.baseUrl(url).requestFactory(factory).build();
```

Spring Boot can also set them for every client it configures, with `spring.http.clients.connect-timeout` and
`spring.http.clients.read-timeout`. A service that calls several others usually wants its own properties, so
that the patience with each can differ.

A read timeout tells you that no answer came. It does **not** tell you that nothing happened: the other
service may have done the work and been slow to say so. For a GET that is harmless. For a POST it is the
reason idempotency keys exist (Day 5).

### Error mapping: from another service's answer to your own contract

By default `retrieve()` throws when the status is an error:

| What happened | Exception of Spring's clients |
|---|---|
| Status 4xx | `HttpClientErrorException` (with subclasses such as `…NotFound`) |
| Status 5xx | `HttpServerErrorException` |
| No response: connection refused, reset, timeout | `ResourceAccessException`, wrapping the `IOException` |
| The body could not be read into the type | `RestClientException` |

If such an exception travels up through the use case into the controller advice, the caller of *your* service
gets `500 Internal Server Error`. That is wrong twice: it hides what happened, and it blames your service for
something another one did. A client therefore **maps** errors into the vocabulary of its own service, in one
place:

| The other service | Your service tells its caller | Reasoning |
|---|---|---|
| answers 404 | 404, in your own error format | What your caller asked for does not exist; whose database says so is a detail |
| answers 409 | 409 | The same conflict is yours |
| answers another 4xx | **502 Bad Gateway** | *You* sent the other service something wrong. That is your bug, not your caller's mistake; a 400 would send them looking for an error in their request |
| answers 5xx | 502 Bad Gateway | Something behind you is broken |
| does not answer in time | **504 Gateway Timeout** | |
| cannot be reached | **503 Service Unavailable** | |

`RestClient` has a hook for the status part, per request or once for the whole client:

```java
.retrieve()
.onStatus(HttpStatusCode::is4xxClientError, (request, response) -> {
    throw new StockRejectedException(response.getStatusCode());      // per request
})

builder.defaultStatusHandler(HttpStatusCode::isError, (request, response) -> { … })   // for the client
```

The handler receives the raw response, so it can read the other service's problem document and keep its
`detail`. The "no response" cases never reach a status handler, because there is no status; they are a
`catch (ResourceAccessException e)` around the call.

With `ProblemDetail` as the error format of every service, the mapped error is one more problem document, with
a `type` such as `…/problems/upstream-failure` and an extra member that names the service that failed. Name
the service; do not forward its stack trace or its body.

### `RestTemplate`: reading existing code

Most Spring applications written before 2023 use `RestTemplate`, and you will read far more of it than you
write. For years its documentation said "in maintenance mode": bug fixes, no new features. **From Spring
Framework 7.1 the class is deprecated and marked for removal**, and so is Spring Boot's `RestTemplateBuilder`;
the compiler says so on every use. Existing code keeps working until the major version that removes it, and
the compiler warnings are the migration list.

Its API is a set of template methods. The name says the HTTP method and what comes back:

| Method | Sends | Returns |
|---|---|---|
| `getForObject(url, Type, vars…)` | GET | The body |
| `getForEntity(url, Type, vars…)` | GET | `ResponseEntity<Type>`: status, headers, body |
| `postForObject(url, request, Type, vars…)` | POST | The body |
| `postForEntity(…)`, `postForLocation(…)` | POST | The entity, or the `Location` header |
| `put(url, request, vars…)`, `delete(url, vars…)` | PUT, DELETE | Nothing |
| `exchange(url, method, HttpEntity, Type, vars…)` | Anything | `ResponseEntity<Type>` |

The short methods have no parameter for headers. **As soon as a request needs a header, it becomes
`exchange`**, with the headers wrapped in an `HttpEntity`. That is the idiom to recognise:

```java
HttpHeaders headers = new HttpHeaders();
headers.setContentType(MediaType.APPLICATION_JSON);                 // Content-Type
headers.setAccept(List.of(MediaType.APPLICATION_JSON));             // Accept
HttpEntity<ReserveRequest> request = new HttpEntity<>(new ReserveRequest("KURTA-M", 3), headers);

ResponseEntity<Reservation> answer = restTemplate.exchange(
        "/api/reservations", HttpMethod.POST, request, Reservation.class);
```

The same call, side by side:

| | `RestTemplate` | `RestClient` |
|---|---|---|
| Creating it | `restTemplateBuilder.rootUri(url).build()` | `restClientBuilder.baseUrl(url).build()` |
| GET a body | `t.getForObject("/x/{id}", X.class, id)` | `c.get().uri("/x/{id}", id).retrieve().body(X.class)` |
| Headers | `HttpHeaders` + `HttpEntity` + `exchange` | `.contentType(…)`, `.accept(…)`, `.header(…)` in the chain |
| Errors | One `ResponseErrorHandler` for the template | `onStatus` per request, `defaultStatusHandler` per client |
| Timeouts | On the request factory | On the request factory: the same one |
| In tests | `MockRestServiceServer` | `MockRestServiceServer`, or a real HTTP stub such as WireMock |

Three things to look for when you review `RestTemplate` code:

- **`new RestTemplate()`** somewhere in a method or a field. It has no timeouts, none of the application's
  converters and no metrics. A template should come from `RestTemplateBuilder` and be a bean.
- **No error handler.** Then every 4xx and 5xx of the other service is an exception nobody mapped.
- **`getForObject` for a call that needs `Accept` or an authorisation header.** The header was probably added
  later by an interceptor somewhere else; find it.

Migrating is mechanical, call by call, because both sit on the same request factories and converters.
`RestClient.create(restTemplate)` builds a `RestClient` that reuses an existing template's set-up, so a code
base can move one call at a time.

### One service calling another: what changes

Inside one application, the order module asked the pricing module by calling a method. The answer came in
microseconds, as a Java object, or an exception came. Between two services the same question is an HTTP
request, and five things are different:

| | A method call | A call to another service |
|---|---|---|
| Time | Microseconds | Milliseconds at best; sometimes seconds; sometimes never |
| Failure | An exception, or it worked | Those two, plus **"I do not know whether it worked"** |
| Types | The same class on both sides | JSON on the wire; each side has its own class for it |
| Transaction | One, around both | None across the call. Each service commits on its own |
| Finding the other | The compiler | An address in configuration (from Day 4: a registry) |

Habits that keep this manageable, all of them practised today:

- **A port in the domain, the client in infrastructure.** The use case depends on an interface such as
  `Pricing`; that the answer travels over HTTP is a detail of one class. The use case is then tested without
  a network, and the transport can change.
- **Your own type for the answer.** The caller declares a small record with the fields it needs and ignores
  the rest (Jackson skips unknown properties by default in Spring Boot). The other service can then add
  fields without breaking anybody. This is the *tolerant reader*. Sharing the other service's class instead
  couples the two releases.
- **Timeouts on every client**, from the first day.
- **Errors mapped at the edge**, as above.
- **Remote calls outside the database transaction.**
- **A stub for the other service in tests.** A real HTTP server that answers what the test tells it to
  (WireMock) proves the headers, the JSON and the timeouts; a mock of the port proves none of them.

## 4 · Declarative clients with `@HttpExchange`

### An interface instead of a client class

A hand-written client repeats the same four lines for every call: method, URI, headers, read the body. The
declarative style writes down only what differs, as annotations on an interface, and lets a library generate
the rest:

```java
@HttpExchange(url = "/api/stock", accept = "application/json")
public interface StockApi {

    @GetExchange("/{sku}")
    StockLevel level(@PathVariable String sku, @RequestParam String warehouse);

    @PostExchange(url = "/reservations", contentType = "application/json")
    ResponseEntity<Reservation> reserve(@RequestBody ReserveRequest request,
                                        @RequestHeader("Idempotency-Key") String key);

    @DeleteExchange("/reservations/{id}")
    void release(@PathVariable String id);
}
```

Nobody writes a class that implements `StockApi`. The annotations deliberately mirror those of a controller:

| On a controller (server) | On an HTTP interface (client) |
|---|---|
| `@RequestMapping` on the class | `@HttpExchange` on the interface: the common path prefix, `accept`, `contentType` |
| `@GetMapping`, `@PostMapping`, `@PutMapping`, `@DeleteMapping`, `@PatchMapping` | `@GetExchange`, `@PostExchange`, `@PutExchange`, `@DeleteExchange`, `@PatchExchange` |
| `@PathVariable`, `@RequestParam`, `@RequestHeader`, `@RequestBody` on parameters | The same four annotations, with the same meaning in the other direction |
| Returns the body, `ResponseEntity<T>` or `void` | Returns the body, `ResponseEntity<T>`, `HttpHeaders` or `void` |

### The proxy factory and the adapter

The implementation is a JDK dynamic proxy, made at start-up by `HttpServiceProxyFactory`. The proxy turns
each method call into a description of a request and hands it to an **adapter**, which sends it with a real
client:

```
stockApi.level("KURTA-M", "blr")
   │   proxy: reads @GetExchange("/{sku}"), @PathVariable, @RequestParam
   ▼
HttpRequestValues  (GET /api/stock/KURTA-M?warehouse=blr, Accept: application/json)
   │   adapter: RestClientAdapter (blocking) or WebClientAdapter (reactive)
   ▼
RestClient  ──►  base URL, request factory with timeouts, status handler  ──►  HTTP
```

```java
@Bean
StockApi stockApi(RestClient.Builder builder) {
    RestClient client = builder.baseUrl("http://localhost:8084").build();
    return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client)).build()
            .createClient(StockApi.class);
}
```

The division of labour is the point. The **interface** says what the API looks like: paths, parameters,
types. The **`RestClient`** underneath says how to talk to that service: where it is, how long to wait, what
an error status becomes. Base URL, timeouts and error mapping do not appear in the interface at all, which is
why one interface can be used against a test stub and the real service unchanged.

Recent Spring versions can also register groups of such interfaces without a `@Bean` method per interface
(`@ImportHttpServices`, with the base URL of each group in configuration). The mechanism underneath is the
one shown here.

### When to choose which style

| | `RestClient` directly | An `@HttpExchange` interface |
|---|---|---|
| One or two calls to a service | Good: everything in one place | Works, slightly more set-up |
| A dozen calls to one API | Repetitive | Good: the interface reads like the API's documentation |
| Unusual handling per call (streaming, a special status) | Full control | Possible through `ResponseEntity`, less direct |
| Reading the code in a review | The request is spelled out | The request is in annotations; the behaviour is in the bean that builds the client |

Two cautions. First, the errors and the timeouts are not visible in the interface: a reviewer has to open the
configuration that builds the proxy. Second, it is tempting to put the interface into a shared library and
let the server's controller implement it, so that "client and server cannot drift". They cannot drift, and
they also cannot be released separately any more: every change to the interface is a change to both. Let
each caller own the interface for the part of the API **it** uses.

OpenFeign, which you meet on Day 4, is the older library with the same idea (`@FeignClient`, Spring MVC
annotations on an interface) and built-in integration with service discovery and load balancing.

## 5 · Microservices with Spring Boot: three services calling each other

### What splitting an application means in practice

A microservice in Spring Boot terms is unremarkable: one Spring Boot application, with its own `main` class,
its own port, its own configuration, its own database, built into its own JAR and started on its own. Three
services are three of those. What makes them a system is what they agree on and what they refuse to share.

| Each service has its own | Why |
|---|---|
| Process and port | It can be started, stopped, scaled and replaced alone |
| Database (here: one MySQL server, one database per service) | Nobody else can read or change its tables, so it can change them |
| Schema history (one `flyway_schema_history` per database) | A migration is part of one service's release |
| Package root and component scan (`com.shopcentral.<service>`) | A service cannot inject another service's bean by accident |
| Model of the data it gets from others | A small record for what it reads from the other's JSON; no shared `Product` class |
| HTTP clients for the services it calls | The caller owns the client, behind a port in its own domain |

| All services share | Why it is safe to share |
|---|---|
| The error contract (`ProblemDetail` with the same members) | It is a rule of the whole system, and a rule that is copied drifts |
| The request id on every request and log line | The same |
| Two value types that are part of every API's wire format (money, a page) | They have no behaviour that belongs to one service |
| Test support | It never runs in production |

The test for anything proposed as shared code: **would two services have to be released together if this
changed?** If yes, it is not shared code; it is a hidden dependency between two services.

### Following one request through three services

Placing an order used to be three method calls inside one application. It is now this:

```
client ──POST /api/orders──► order-service :8083
                               │ GET  /api/stores/in            ──► catalog-service :8081 ──► catalog DB
                               │ GET  /api/variants/KURTA-M     ──► catalog-service
                               │ GET  /api/variants/SPEAKER-BLK ──► catalog-service
                               │ POST /api/pricing/quotes       ──► pricing-service :8082 ──► pricing DB
                               │
                               │ one local transaction: close the cart, take the order number,
                               │ insert the order and its lines                             ──► orders DB
                               │
                               │ after the commit: publish "OrderPlaced"
           ◄── 201 Created ────┘
```

Read three design decisions off the picture:

- **Remote first, then one short transaction.** Four requests happen before any transaction is open. If any
  of them fails, nothing was written and there is nothing to undo.
- **The order copies what it needs.** The order line stores the SKU, the product name and the price as they
  were at that moment. There is no foreign key from `orders` into `catalog`, and there cannot be one. An
  order must read the same next year, whatever happens to the product.
- **The event comes after the commit.** If it were published inside the transaction and the commit then
  failed, the world would have heard of an order that does not exist. Published after, the reverse can
  happen: the process dies between commit and publish. Closing that gap is the outbox pattern, on Day 7.

### What is still missing

Three services that call each other by `http://localhost:8082` are a beginning. Each gap below is a session:

| Today's shortcut | The problem | Solved in |
|---|---|---|
| A step fails after an earlier one wrote something in another service | No transaction spans services; somebody has to undo | Day 4, session 1: compensation |
| The request id stops at the first service | One request cannot be followed through three logs | Day 4, session 1: correlation ids |
| Addresses are fixed in configuration | A second instance, or a moved one, is invisible | Day 4, session 2: service discovery and load balancing |
| A timeout turns into an error at once | One slow service fails every order | Day 5, session 1: retries, circuit breakers |
| Three copies of similar configuration | A change is three edits and three restarts | Day 5, session 2: central configuration |
| Clients must know three ports | No single entry point, no place for cross-cutting rules | Day 6: the API gateway |

## 6 · Web services in the enterprise: SOAP and WSDL, REST and OpenAPI

This topic has no lab. It is here because "web service" means two different things in an enterprise, and
you will be asked to integrate with both.

### What a web service is

A web service is a piece of software that another program calls over a network, using web protocols, through
a **contract** that does not depend on the programming language of either side. The two families differ in
what the contract describes:

- **SOAP** services describe **operations**: "call `GetQuote` with this message, get that message back". It
  is a remote procedure call in XML.
- **REST** services describe **resources**: "there is a thing at this URI; here is what GET, POST, PUT and
  DELETE do to it, and what it looks like".

### SOAP and WSDL

SOAP is a W3C standard (version 1.1 from 2000, 1.2 from 2003). Every message is an XML **envelope** with an
optional header and a body, usually sent as an HTTP POST to one fixed URL:

```xml
POST /ws/pricing HTTP/1.1
Content-Type: text/xml; charset=utf-8
SOAPAction: "http://shopcentral.example/pricing/GetQuote"

<soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"
               xmlns:p="http://shopcentral.example/pricing">
  <soap:Header>
    <!-- security tokens, transaction context, addressing -->
  </soap:Header>
  <soap:Body>
    <p:GetQuoteRequest>
      <p:currencyCode>INR</p:currencyCode>
      <p:line><p:sku>KURTA-M</p:sku><p:quantity>3</p:quantity></p:line>
    </p:GetQuoteRequest>
  </soap:Body>
</soap:Envelope>
```

Things to notice: the HTTP method is always POST, the URL does not name what is asked for (the body does),
and an error is a `<soap:Fault>` element in the body, classically with HTTP status 500 whatever went wrong.
HTTP is used as a pipe, not as an application protocol.

The contract is a **WSDL** document (Web Services Description Language): XML that a machine reads.

| Part of a WSDL | Describes |
|---|---|
| `types` | The data, as XML Schema (XSD): every element, its type, whether it may repeat |
| `message` | The input, output and fault messages |
| `portType` (called `interface` in WSDL 2.0) | The operations: which message in, which out |
| `binding` | How it travels: SOAP 1.1 or 1.2, document/literal style, over HTTP or JMS |
| `service` and `port` | The address |

The usual workflow is **contract first**: the WSDL is agreed, and each side generates code from it (Java
classes with JAXB annotations, a client stub, a server skeleton). Around SOAP sits a family of
specifications, the **WS-\*** standards: WS-Security (signing and encrypting parts of a message, tokens in
the header), WS-Addressing, WS-ReliableMessaging, WS-AtomicTransaction. They are the reason SOAP survives
where those guarantees are contractual.

### REST and OpenAPI

REST is not a standard but an architectural style, described by Roy Fielding in 2000, that uses HTTP the way
it was designed:

| Constraint | In practice |
|---|---|
| Resources with identifiers | `/api/products/cotton-kurta`: a noun with a URI |
| A uniform interface | The HTTP methods mean the same for every resource; status codes carry the outcome |
| Representations | JSON (or XML, or anything) chosen by `Content-Type` and `Accept` |
| Statelessness | Every request carries what the server needs; no session on the server between requests |
| Cacheability | Responses say whether they may be cached; GETs can be |
| Hypermedia (often left out) | Responses contain links to what can be done next |

The same question as above, as a REST call:

```
POST /api/pricing/quotes HTTP/1.1
Content-Type: application/json
Accept: application/json

{"currencyCode": "INR", "lines": [{"sku": "KURTA-M", "quantity": 3}]}
```

REST has no built-in contract language. **OpenAPI** (formerly Swagger) fills the gap: a YAML or JSON document
that lists the paths, the methods, the parameters, the schemas of the bodies and the possible responses. It
plays the role of the WSDL: documentation, client generation, mock servers and contract tests are produced
from it. A team can work contract first (write the OpenAPI document, generate the controller interfaces) or
code first (generate the document from the controllers, in Spring with the springdoc library).

### Side by side

| | SOAP | REST |
|---|---|---|
| What it is | A protocol, standardised | A style; conventions on top of HTTP |
| Unit of design | Operation | Resource |
| Message format | XML only, in an envelope | Any; JSON in practice |
| Contract | WSDL and XSD, mandatory, machine-readable | OpenAPI, optional, machine-readable |
| Transport | HTTP, also JMS and others | HTTP |
| HTTP methods | POST | GET, POST, PUT, PATCH, DELETE with their meaning |
| Errors | `soap:Fault` in the body | Status codes, a body such as `ProblemDetail` |
| Caching | Not by HTTP means | By HTTP means |
| Security | WS-Security (message level), also TLS | TLS, OAuth 2.0, tokens in headers (transport level) |
| Typing and validation | Strict, by schema, before your code runs | As strict as you make it (Bean Validation, JSON Schema) |
| Tooling | Code generation from WSDL; SoapUI | Postman, `curl`, a browser |
| Weight | Verbose, slower to parse | Light |

### Where you meet each in an enterprise

- **SOAP**: core banking and payment systems, insurance, telecom provisioning, government and tax
  interfaces, older ERP and CRM integrations (SAP, Oracle E-Business Suite, older Salesforce APIs), and
  anything behind an enterprise service bus built between 2003 and 2015. New SOAP services are rare; existing
  ones are stable, contractual and not going away. If the other side hands you a WSDL, you are writing a SOAP
  client.
- **REST**: almost every API designed since about 2012: public APIs, mobile and browser back ends, and the
  calls between microservices.
- **Both at once**: very common. A new REST service in front of an old SOAP system, translating between the
  two, is one of the most frequent integration tasks there is, and one of the things Apache Camel is used
  for (Days 7 and 8).
- **Neither**: gRPC (binary, contract first with Protocol Buffers, popular between services where speed
  matters), GraphQL (one endpoint, the client chooses the fields), and messaging (queues and topics instead
  of request and response; Day 7).

In Spring, SOAP is not done with `RestClient`. Spring Web Services (`spring-boot-starter-webservices`) offers
`WebServiceTemplate` for clients and `@Endpoint` classes for servers, contract first; Apache CXF is the common
alternative and the one Camel integrates with. Both generate the Java classes from the XSD or WSDL at build
time.

How microservices relate to the service-oriented architecture that SOAP grew up in is the first topic of
tomorrow.

## Interview questions

1. **What does `@Transactional` actually do, and when does it do nothing?**
   Spring wraps the bean in a proxy. The proxy starts or joins a transaction before the method, and commits
   or rolls back after it. It does nothing when the call does not pass the proxy: a call from another method
   of the same class, a private or final method, an object made with `new`.

2. **A `@Transactional` method throws a checked exception. Is the transaction rolled back?**
   No. By default only `RuntimeException` and `Error` roll back; a checked exception commits. Use
   `rollbackFor` to change that for the method, or throw an unchecked exception.

3. **Explain `REQUIRED`, `REQUIRES_NEW` and `MANDATORY`.**
   `REQUIRED` joins the caller's transaction or starts one. `REQUIRES_NEW` suspends the caller's transaction
   and runs in a second one on a second connection, which commits independently. `MANDATORY` joins the
   caller's transaction and throws if there is none.

4. **Where would you use `REQUIRES_NEW`, and what does it cost?**
   For work that must stay even if the caller rolls back, such as an audit record. It needs a second
   connection while the first is held, so it can exhaust the pool under load.

5. **Why should a transaction not span a call to another service?**
   The transaction holds a database connection and locks for as long as the other service takes, which may be
   seconds or the full timeout. And it gives no atomicity across the two anyway: the other service has
   committed or not, regardless of your rollback.

6. **What is `UnexpectedRollbackException`?**
   An inner method that participated in the transaction failed and marked it rollback-only; an outer method
   caught the exception and tried to commit. The commit becomes a rollback and this exception reports it.

7. **What is a lost update, and how does `@Version` prevent it?**
   Two writers read the same row and both write; the second overwrites the first without noticing.
   With `@Version`, every update carries `where version = ?` with the version that was read and counts the
   affected rows; the second writer changes no row and gets an optimistic-locking exception.

8. **`@Version` is on the entity, yet two browser tabs can still overwrite each other. Why?**
   Because the server loads the row again for the second request and checks the row against itself. The
   version the client saw has to come back in the request (in the body or as `If-Match`) and be compared with
   the row.

9. **Optimistic or pessimistic locking?**
   Optimistic when conflicts are rare and there is think time between read and write; it works across
   requests and never blocks. Pessimistic (`SELECT … FOR UPDATE`) when conflicts are frequent and the
   critical section is short and inside one transaction.

10. **Which HTTP status for an optimistic-locking failure?**
    `409 Conflict`, or `412 Precondition Failed` when the version travels in `If-Match`. Not 500: nothing is
    broken on the server.

11. **`Content-Type` and `Accept`: what is the difference?**
    `Content-Type` describes the body of the message it is on. `Accept` is sent by the client and lists the
    formats it can read in the response. The server answers 415 to a body it cannot read and 406 when it
    cannot produce an acceptable format.

12. **`RestTemplate`, `RestClient`, `WebClient`: which and when?**
    `RestClient` for new blocking code in a Spring MVC application. `WebClient` in a reactive application.
    `RestTemplate` only in existing code: it is deprecated from Spring Framework 7.1. All three use the same
    message converters, and the first two the same request factories.

13. **With `RestTemplate`, how do you set a header on a GET?**
    Not with `getForObject`: it has no parameter for headers. Put the headers into an `HttpEntity` and call
    `exchange(url, HttpMethod.GET, entity, Type.class)`.

14. **What are the default timeouts of `RestClient`?**
    Those of the underlying HTTP library, and for the JDK's client that means none. Set a connect and a read
    timeout on the request factory, or with `spring.http.clients.*` in Spring Boot.

15. **Another service answers 400 to your request. What does your service answer to its own caller?**
    Not 400: your caller did nothing wrong, your service built a bad request. `502 Bad Gateway`, with a body
    that names the failing service. A 404 of the other service usually is your 404 as well.

16. **Why inject `RestClient.Builder` instead of calling `RestClient.builder()`?**
    Boot's builder carries the application's JSON mapper, metrics, tracing and customizers, and it is a
    prototype, so each client gets its own copy.

17. **What is an `@HttpExchange` interface, and who implements it?**
    An interface whose methods are annotated like controller methods. `HttpServiceProxyFactory` creates a
    dynamic proxy that turns each call into an HTTP request and sends it through an adapter, usually over a
    `RestClient`, which supplies base URL, timeouts and error handling.

18. **SOAP or REST: how do they differ, and when is SOAP still the answer?**
    SOAP is a protocol of XML envelopes and operations with a mandatory WSDL contract and the WS-\* standards
    for message-level security and reliability. REST is a style built on HTTP's own methods, status codes and
    media types, usually JSON, described with OpenAPI. SOAP is still the answer when the other party offers
    only that, or when a contract demands WS-Security or schema-validated messages.

19. **What do microservices share, and what must they not share?**
    They may share cross-cutting technical conventions: the error format, correlation ids, a few value types.
    They must not share a database, tables, or a domain model in a common library, because then they can no
    longer be changed and released independently.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

ShopCentral as three services that call each other, with orders that are stored properly.

- `order-service` keeps carts and orders in its own database, `orders`. Placing an order is **one
  transaction**: the cart is closed, the order number is taken and the order with its lines is written
  together, or nothing is.
- A business rule that rejects an order (too many orders in 24 hours) rolls all of that back, although it is
  a checked exception, and the attempt is still on record in an audit trail that commits on its own.
- A cart carries a version. A change based on a stale version is answered `409 Conflict` instead of
  overwriting somebody else's change.
- `order-service` asks `pricing-service` for the quote through a `RestClient` with content-type and accept
  headers, a connect and a read timeout, and an error mapping that turns "pricing is down" into a
  `503` problem document that names the service.
- It asks `catalog-service` for product names through an `@HttpExchange` interface, and for the store
  through one `RestTemplate`, kept deliberately so that you have read and repaired one.
- The three stand-in classes that let `order-service` start this morning without any client are deleted.

## Feature brief

**As** the team that runs ShopCentral, **we want** orders stored atomically in the order service's own
database and priced by the pricing service over HTTP, **so that** a rejected or failed order leaves nothing
half-written, two browser tabs cannot overwrite each other's cart, and a slow or stopped service produces a
clear error within seconds instead of a hanging checkout.

Acceptance criteria:

1. `./mvnw verify` is green with **13 tests in the starter module, 108 in catalog-service, 24 in
   pricing-service and 36 in order-service, none skipped**.
2. An order that is rejected by the daily limit leaves no order row, leaves its cart `OPEN` and gives the
   order number back; the rejected attempt is in `order_attempts`.
3. `OrderRepository.nextOrderNumber` cannot be called outside a transaction.
4. A cart change with a stale `version` is answered `409` with type `…/problems/concurrent-update`, and the
   earlier change is still there.
5. `POST /api/orders` for three kurtas and a speaker answers `201` with a total of `789412`: the discounts
   come from pricing-service.
6. With pricing-service stopped, the same request is answered `503` within about a second, as
   `application/problem+json` with `"service": "pricing-service"`, and no order is stored.
7. `OrderService` has no `@Transactional`: no database transaction is open while another service is asked.
8. No class named `StandIn…` is left, and `org.springframework.web.client` is imported only in
   `infrastructure` packages.

How you work: a copy of the starter (or a branch), a green build after every lab, a commit after every lab if
you use Git. `POST /api/orders` stays beside the cart checkout: both end in the same transaction.

## Before the session

Do this part in the break before the session; the first build takes a few minutes.

**You need** JDK 17 or newer, your IDE, and a running Docker engine with the `mysql:8.4` image, as installed
with the course's [set-up guide](../../SETUP.md).

**What changed since this morning.** This session does not start from the folder you finished the morning
in. Carts and orders belong in a database of their own, and one application with two databases would be
built today only to be taken apart tomorrow. So the split into services was done for you between the
sessions; it is plumbing, and Lab 5 reads through it. Nothing was added to the catalogue or to pricing that
you have not written yourself, with two exceptions marked in the table.

| This morning | Now |
|---|---|
| One application, `shopcentral-app`, on port 8080 | Three applications: `catalog-service` (8081), `pricing-service` (8082), `order-service` (8083). Nothing listens on 8080 |
| `com.shopcentral.catalog.*` in `shopcentral-app` | `catalog-service/`, the same packages and classes, database `catalog`. **New:** `VariantController`, `GET /api/variants/{sku}`, the question the order module used to ask by method call |
| `com.shopcentral.pricing.*`, prices from `seed/prices.json` | `pricing-service/`, database `pricing`. **New:** prices are a table (`V1__pricing_schema.sql`, `V2__pricing_seed.sql`, `PriceEntity`), built the way you built products yesterday |
| `com.shopcentral.order.*`, orders in a map | `order-service/`, database `orders`: today's work |
| `com.shopcentral.shared.api.ApiExceptionHandler` | `shopcentral-starter/`, same package; registered by the starter's auto-configuration instead of being scanned |
| `shared.domain`: `NotFoundException`, `ConflictException`, `InvalidRequestException`, `Money`, `PageResult` | `shopcentral-starter/`, same package, so no import changed. New beside them: `UpstreamException` |
| `ServiceDatabaseHealthIndicator` | `shopcentral-starter/`; switched on per service by `shopcentral.database.name` |
| `SeedFile`, `BeanInitializationLogger`, `ShopCentralConfiguration` | `SeedFile` is in pricing-service, the only one that still reads a seed file. The other two are gone; the `Clock` bean is in order-service |
| Test helpers in `src/test/java/com/shopcentral/testing` | `shopcentral-testing/` (`MySql`, `Http`, `ApiCollections`, WireMock), plus one annotation per service: `@CatalogServiceTest`, `@PricingServiceTest`, `@OrderServiceTest` |
| Tests in `com.shopcentral.jpa`, `.rest`, `.actuator` | `catalog-service/src/test/java/com/shopcentral/catalog/jpa`, `…/rest`, `…/actuator`. A `@SpringBootTest` looks for its application upwards from its own package, so tests live under their service's package |
| The Day 1 tests of the container (`ContainerTest`, `InjectionTest`, `BeanLifecycleTest`, `BootApplicationTest`, `AutoConfigurationTest`, `WebAndDataStarterTest`, `RequestIdTest`) | **Retired.** They tested the single application, which no longer exists. The Day 1 tests about pricing alone moved to pricing-service |
| `http/` in the project folder | One `http/` folder per service: `catalog-service/http/`, `pricing-service/http/`, `order-service/http/`. Each file names its own `@host` |
| Postman: one `baseUrl` | One folder per service, and the variables `catalogUrl`, `pricingUrl`, `orderUrl` |
| `java -jar shopcentral-app/target/shopcentral.jar` | Three JARs, `<service>/target/<service>.jar`, started by `run.sh` / `run.cmd` or by hand in three terminals |
| `SERVER_PORT` | `CATALOG_PORT`, `PRICING_PORT`, `ORDER_PORT` |

`docs/modules.md` in the starter says the same in more words, with the reasons.

**Stop this morning's application** if it is still running (Ctrl+C, or `./stop.sh` in the morning's folder).
Leave MySQL running.

**Open the starter.** Copy this session's `starter/` folder to a place of your own, inside your home
directory (Colima and Rancher Desktop share only that with containers), and open the copy in your IDE as a
Maven project. It has five modules.

**Start MySQL**, in the folder that holds `compose.yaml`:

```
docker compose up -d --wait
docker compose ps
```

```
NAME           IMAGE       …   STATUS                    PORTS
sbmc-mysql-1   mysql:8.4   …   Up 10 seconds (healthy)   127.0.0.1:3306->3306/tcp
```

If the container was already running from this morning, Compose may say `Recreated`. The data is kept: it is
in a volume. The `catalog` database you filled this morning is used as it is; `pricing` and `orders` have
existed, empty, since Day 1, and get their tables when their services start. If your morning ended with a
catalogue you do not trust, start clean: `docker compose down -v`, then the two commands above.

**The commands of the session.**

| | macOS, Linux | Windows (PowerShell) |
|---|---|---|
| Build and test everything | `./mvnw verify` | `.\mvnw.cmd verify` |
| Run one test class of order-service | `./mvnw test -pl order-service -am -Dtest=TransactionsTest -Dsurefire.failIfNoSpecifiedTests=false` | `.\mvnw.cmd test -pl order-service -am "-Dtest=TransactionsTest" "-Dsurefire.failIfNoSpecifiedTests=false"` |
| Start everything | `./run.sh` | `.\run.cmd` |
| Stop the services | `./stop.sh` | `.\stop.cmd` |
| Rebuild and start again | `./stop.sh`, then `./run.sh --build` | `.\stop.cmd`, then `.\run.cmd --build` |
| Look into a database | `docker compose exec mysql mysql -ushopcentral -pshopcentral orders -e "show tables"` | the same |

`-pl order-service -am` builds order-service **and the modules it needs**. `-pl order-service` alone fails:
the other modules are never installed into your local Maven repository, so Maven has to build them in the
same run. Running a test class from the IDE is equivalent and quicker. In PowerShell, put every `-D…`
argument that contains a dot in double quotes. The `mysql` command prints a warning about the password on the
command line before every answer; the guide leaves it out.

**Run the first build.** The tests start their own MySQL containers and their own stand-ins for other
services; they need Docker and nothing else running.

```
./mvnw verify                                   (Windows: .\mvnw.cmd verify)
```

Expected, after two to four minutes the first time and about a minute after that:

```
[INFO] Tests run: 13, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 108, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 0
[WARNING] Tests run: 36, Failures: 0, Errors: 0, Skipped: 36
[INFO] BUILD SUCCESS
```

The four lines are the starter module, catalog-service, pricing-service and order-service. The 36 skipped
tests are today's work: six test classes under `order-service/src/test/java/com/shopcentral/order/` carry
`@Disabled("enable in Lab N")`. The compiler also prints a handful of warnings that `RestTemplate` "has been
deprecated and marked for removal". They are expected, and Lab 3 is about them.

**Start the three services.** There are two ways; pick one and stay with it.

*With the scripts.* `run.sh` and `run.cmd` start MySQL, start the three JARs in the background and wait until
each answers its health endpoint. Logs are in `logs/`, one file per service.

```
./run.sh                                        (Windows: .\run.cmd)
```

```
Starting MySQL on port 3306 ...
Starting catalog-service on port 8081 ...
Starting pricing-service on port 8082 ...
Starting order-service on port 8083 ...
catalog-service is up: http://localhost:8081/actuator/health
pricing-service is up: http://localhost:8082/actuator/health
order-service is up: http://localhost:8083/actuator/health
```

After a change to the code: `./stop.sh`, then `./run.sh --build`. Always stop first. A JAR that is running
cannot be replaced on Windows, and on macOS and Linux the script would find the old process still running
and leave it alone.

*By hand, in three terminals.* This needs no script and shows each service's log in its own window. In the
project folder, build the JARs once, then start one service per terminal:

```
./mvnw -q package -DskipTests                               (Windows: .\mvnw.cmd -q package -DskipTests)

terminal 1:   java -jar catalog-service/target/catalog-service.jar
terminal 2:   java -jar pricing-service/target/pricing-service.jar
terminal 3:   java -jar order-service/target/order-service.jar
```

Only order-service changes today. After a change, stop it with Ctrl+C in terminal 3, rebuild it and the
modules it needs, and start it again; the other two keep running:

```
./mvnw -q package -DskipTests -pl order-service -am         (Windows: .\mvnw.cmd -q package -DskipTests -pl order-service -am)
java -jar order-service/target/order-service.jar
```

The services are started from JARs, not with `spring-boot:run`: in a build of several modules that goal also
runs in the parent and in the two library modules, which have no `main` class, and fails there.

**See where you start.** Look at the log of order-service (`logs/order-service.log`, or terminal 3):

```
WARN … c.s.o.c.i.StandInStoreLookup    : STAND-IN: stores are answered from fixed values, catalog-service is not asked (until Lab 3)
WARN … c.s.o.c.i.StandInProductLookup  : STAND-IN: four SKUs are answered from fixed values, catalog-service is not asked (until Lab 4)
WARN … c.s.o.p.infrastructure.StandInPricing : STAND-IN: quotes come from a fixed price list without discounts, pricing-service is not asked (until Lab 3)
```

`OrderService` needs three things from the other two services: the store, the products, the quote. The
clients that fetch them are Labs 3 and 4. Until then three classes named `StandIn…` answer from a few fixed
values, so that order-service can start and Labs 1 and 2 have something to store. Each is deleted by the lab
that writes the real client.

Place an order, with the first request of `order-service/http/orders.http`, with the Postman folder
*order-service / Orders*, or with `curl`:

```
POST http://localhost:8083/api/orders
Content-Type: application/json

{"storeKey": "in", "email": "asha@example.com",
 "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}
```

```
HTTP/1.1 201
Location: /api/orders/SC-1001

{"orderNumber":"SC-1001", … "subtotal":{"currencyCode":"INR","centAmount":949600},
 "discountTotal":{"currencyCode":"INR","centAmount":0},"total":{"currencyCode":"INR","centAmount":949600},"status":"PLACED", …}
```

Remember the total, `949600`, and the discount, `0`. This morning the same order cost `789412`, because
pricing applied three discount rules. The stand-in knows no rules; nobody asked pricing-service. And the
order is a row now:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral -e "select order_number, email, total from orders.orders"
```

```
order_number    email               total
SC-1001         asha@example.com    949600
```

**Ports.** Every port can be set from the environment, and the tests are not affected by any of it.

| Variable | Default | Read by |
|---|---|---|
| `MYSQL_PORT` | 3306 | `compose.yaml` (the port published on your machine) and all three services |
| `CATALOG_PORT` | 8081 | catalog-service, and order-service to find it |
| `PRICING_PORT` | 8082 | pricing-service, and order-service to find it |
| `ORDER_PORT` | 8083 | order-service |
| `SHOPCENTRAL_CLIENTS_CATALOG_BASEURL`, `SHOPCENTRAL_CLIENTS_PRICING_BASEURL` | `http://localhost:` and the port above | order-service, when another service is on another machine |
| `MYSQL_HOST`, `MYSQL_USER`, `MYSQL_PASSWORD` | `localhost`, `shopcentral`, `shopcentral` | the services; the last two also `compose.yaml` |

```
macOS, Linux:    MYSQL_PORT=13306 CATALOG_PORT=18081 PRICING_PORT=18082 ORDER_PORT=18083 ./run.sh

PowerShell:      $env:MYSQL_PORT=13306; $env:CATALOG_PORT=18081; $env:PRICING_PORT=18082; $env:ORDER_PORT=18083
                 .\run.cmd
```

By hand, set the same variables in **each** of the three terminals before `java -jar`, and in the terminal
that runs `docker compose`. With other ports, change the `@host` line at the top of the files in the `http/`
folders and the three `…Url` variables of the Postman environment.

**What is already there.** So that the labs stay on today's subject, the starter has:

- catalog-service and pricing-service, complete.
- In order-service: the `orders` schema (`V1__orders_schema.sql`), the entities and Spring Data repositories
  for carts and orders, `CartService`, `OrderService`, both controllers, and `OrderRecorder` with its code
  but without its transaction.
- The ports `StoreLookup`, `ProductLookup` and `Pricing` with their small records, the three stand-ins, and
  skeletons of the three real clients.
- `ClientProperties` (`shopcentral.clients.*`: base URLs and the two timeouts) and `UpstreamErrors` (the
  error-mapping table as code). You will call both; read them when Lab 3 gets there.
- In `shopcentral-starter`: `UpstreamException` and its handler, which answers 502, 503 or 504.
- In `order-service/src/main/resources/application-dev.yml`: logging of every SQL statement and of every
  transaction boundary for the `dev` profile.

**Finding your way.** The starter has `TODO(lab-x.y)` comments, x the lab and y the step. IntelliJ IDEA lists
them under *View → Tool Windows → TODO*; in VS Code search for `TODO(lab-`. Today's classes are all under
`order-service/src/main/java/com/shopcentral/order/`; the guide calls that folder `order/`, so
`order/cart/infrastructure/CartEntity.java` is a file below it. The tests are under
`order-service/src/test/java/com/shopcentral/order/`.

**For the trainer: the clock.** Lab minutes include the few minutes of teaching from the study notes that
open each lab.

| Time | Block |
|---|---|
| 11:40 | Opening: three services instead of one, the stand-ins, the feature brief (5) |
| 11:45 | Lab 1 (25) |
| 12:10 | Lab 2 (20) |
| 12:30 | Lab 3, first part: study notes §3 taught, nothing typed (10) |
| 12:40 | **Break.** Labs 1 and 2 are finished and the build is green |
| 12:55 | Lab 3, second part: the steps and Verify (15) |
| 13:10 | Lab 4 (15) |
| 13:25 | Lab 5 (10) |
| 13:35 | Ship it and wrap-up (10) |
| 13:45 | The day's checkpoint |

The break comes 60 minutes into the session, after the teaching part of Lab 3 and before its first step, so
nobody leaves with a half-edited class. If the room is behind at 12:30, finish Lab 2 before the break and
teach §3 after it; take the minutes from the web-services overview (§6), which is reading for the evening.

## Lab 1 · Carts and orders: `@Transactional`, rollback rules, propagation (25 min)

### Problem

Placing an order writes in four places: the cart is closed, the order number is taken from a counter, the
order and its lines are inserted, and the attempt goes into an audit trail. `OrderRecorder.record` does all
four, and then checks a business rule: no more than a number of orders per e-mail address in 24 hours. If the
rule says no, it throws `OrderRejectedException`.

As the code stands, each of the four writes commits on its own. A rejected order has already been inserted,
its cart is already closed and its number is used up when the exception is thrown. The shopper is told
"rejected" and the database says "placed".

### Concept

`@Transactional` works through a proxy that begins a transaction before the method and commits or rolls back
after it. Only unchecked exceptions roll back unless a rule says otherwise. Propagation decides what a
transactional method does when its caller already has a transaction: join it, demand it, or run beside it.
Recap in
[Study notes §1 · Transactions](#1--transactions-transactional-rollback-rules-and-propagation).

### Steps

Open `order/order/application/OrderService.java` and read `prepare` and `complete`. `prepare` asks the other
services and writes nothing. `complete` calls `recorder.record(…)` and publishes the event afterwards.
`OrderService` has no `@Transactional` and will not get one. Then open
`order/order/application/OrderRecorder.java`: this is the method that needs to be one transaction.

**First, see it fail.** In `transactions/TransactionsTest.java` (test folder), delete the line
`@Disabled("enable in Lab 1")` above the class. Run the test class, from the IDE or with:

```
./mvnw test -pl order-service -am -Dtest=TransactionsTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[ERROR] Failures:
[ERROR]   TransactionsTest.theOrderNumberCanOnlyBeTakenInsideATransaction:105
Expecting code to raise a throwable.
[ERROR]   TransactionsTest.whenTheOrderIsRejectedNothingOfItStaysNotEvenTheClosedCart:82
expected: 3
 but was: 4
[ERROR] Tests run: 8, Failures: 2, Errors: 0, Skipped: 0
```

The daily limit is 3 in tests. The fourth order was rejected with a 409, and there are four orders in the
table.

1. **`TODO(lab-1.1)` One transaction.** In `OrderRecorder.java`, replace the first of the two TODO comments
   above `record`:

   ```java
       @Transactional
       public Order record(OrderDraft draft, Cart cart) throws OrderRejectedException {
   ```

   The import, `org.springframework.transaction.annotation.Transactional`, is already there. Run the test
   again. **The same two tests fail, with the same numbers.** The method is transactional now, and the
   rejected order is still committed. Look at the declaration of `OrderRejectedException` in
   `order/order/domain/`: it extends `Exception`. It is checked, and a checked exception commits.

2. **`TODO(lab-1.2)` The rollback rule.** Replace the annotation and the second TODO comment:

   ```java
       @Transactional(rollbackFor = OrderRejectedException.class)
       public Order record(OrderDraft draft, Cart cart) throws OrderRejectedException {
   ```

   Run the test again:

   ```
   [ERROR] Failures:
   [ERROR]   TransactionsTest.theAttemptIsRecordedAlthoughTheOrderWasRolledBack:98
   Expecting actual:
     ["PLACED", "PLACED", "PLACED"]
   to contain exactly (and in same order):
     ["PLACED", "PLACED", "PLACED", "REJECTED"]
   [ERROR]   TransactionsTest.theOrderNumberCanOnlyBeTakenInsideATransaction:105
   Expecting code to raise a throwable.
   ```

   The rejected order is gone, as it should be. So is the record that somebody tried: `attempts.record(…)`
   joined the transaction (propagation `REQUIRED`, the default) and was rolled back with it. An audit trail
   that forgets exactly the attempts that failed is not one.

3. **`TODO(lab-1.3)` A transaction of its own.** In
   `order/order/infrastructure/JdbcOrderAttemptLog.java`, replace the TODO comment above `record`:

   ```java
       @Override
       @Transactional(propagation = Propagation.REQUIRES_NEW)
       public void record(String email, String outcome, String detail) {
   ```

   Run the test again. One failure is left, `theOrderNumberCanOnlyBeTakenInsideATransaction`.

4. **`TODO(lab-1.4)` A method that demands a transaction.** `nextOrderNumber` runs two statements that must
   share a connection, and the number must go back when the order is not stored. Both are only true inside
   the caller's transaction, so the method should refuse to run without one. In
   `order/order/infrastructure/JpaOrderRepository.java`, replace the TODO comment:

   ```java
       @Override
       @Transactional(propagation = Propagation.MANDATORY)
       public String nextOrderNumber() {
   ```

   The class has `@Transactional` on top, which gave this method `REQUIRED` until now: called without a
   transaction it started one for itself, took a number and committed. The annotation on the method replaces
   the one on the class for this method.

### Verify

Run `TransactionsTest` once more:

```
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.order.transactions.TransactionsTest
[INFO] BUILD SUCCESS
```

Four of the eight tests drive `OrderRecorder` through the API. The other four use a small class, `Probe`,
inside the test, behind a transaction proxy made by hand. Read `Probe` and the four tests below it: they are
the rules of study notes §1 as executable statements, including the one this lab did not need:
`aTransactionalMethodCalledFromItsOwnClassRunsWithoutATransaction`.

Then watch the transaction happen. Rebuild, and start order-service with the `dev` profile:

```
with the scripts:   ./stop.sh
                    RUN_ARGS=--spring.profiles.active=dev ./run.sh --build
                    (PowerShell: .\stop.cmd; $env:RUN_ARGS="--spring.profiles.active=dev"; .\run.cmd --build)

by hand:            Ctrl+C in terminal 3
                    ./mvnw -q package -DskipTests -pl order-service -am
                    java -jar order-service/target/order-service.jar --spring.profiles.active=dev
```

Place the order of [Before the session](#before-the-session) again and read the log of order-service. Among
the SQL statements are these lines of `JpaTransactionManager`, in this order:

```
Creating new transaction with name [com.shopcentral.order.order.application.OrderRecorder.record]: PROPAGATION_REQUIRED,ISOLATION_DEFAULT,-com.shopcentral.order.order.domain.OrderRejectedException
Participating in existing transaction
Participating in existing transaction
Participating in existing transaction
Participating in existing transaction
Suspending current transaction, creating new transaction with name [com.shopcentral.order.order.infrastructure.JdbcOrderAttemptLog.record]
Initiating transaction commit
Resuming suspended transaction after completion of inner transaction
Initiating transaction commit
```

Every annotation of this lab is in there. `-…OrderRejectedException` is the rollback rule (a minus means
"roll back for"). Each `Participating` line is a repository method that `record` calls, directly or through
another repository, joining the transaction instead of starting one: taking the number, saving, counting.
`Suspending … creating new` is `REQUIRES_NEW`; the first commit is the audit trail's, the second the order's.

If the room is short of time, the trainer shows the log on one screen and the room moves on.

### Watch out

- **The proxy.** `OrderService.complete` calls `recorder.record(…)` on another bean, so the call passes the
  proxy. Had `record` been a method of `OrderService`, called as `this.record(…)`, none of today's
  annotations would do anything, and no error would say so.
- **`jakarta.transaction.Transactional`** is offered by the IDE beside Spring's. It has no `propagation`
  attribute of this type and calls the rule `rollbackOn`. Use `org.springframework.transaction.annotation`.
- **`REQUIRES_NEW` takes a second connection** while the first is held. One request, two connections: with
  the pool's default of ten, ten concurrent orders can wait for each other. It is right for an audit trail
  and wrong as a default.
- **The order number is a row lock** on `order_numbers`, held until the transaction commits: orders are
  stored one after the other. That is the price of numbers without gaps after a rollback. A database
  sequence or `AUTO_INCREMENT` does not wait, and does not give numbers back.
- **`./stop.sh` first, then `--build`.** Otherwise the old order-service keeps running and you read the old
  behaviour.
- The count that enforces the daily limit runs **after** the insert, inside the same transaction. Two orders
  placed in the same instant each see their own row; the insert-then-count order makes the check stricter,
  not looser.

### Challenge

Prove self-invocation to yourself. In `OrderService`, add `@Transactional(rollbackFor =
OrderRejectedException.class)` to the private method `complete`, and remove the annotation from
`OrderRecorder.record`. Predict what the test says, then run it. Read the message of the exception in the
log: it comes from the annotation of step 4, which has just earned its place. Undo both changes.

### In the real world

The boundary you drew here, "remote calls first, then one short transaction, then the event", is the shape of
most write operations in a service. Reviewers look for three things: a `@Transactional` on a class that also
calls other systems; a checked business exception thrown inside a transaction without a rollback rule; and a
`@Transactional` method called from its own class. All three compile, pass a casual test and corrupt data
under conditions that are hard to reproduce. Many teams avoid the second by making every business exception
unchecked, which is a reasonable rule; you still need to recognise the other case in code you inherit.

## Lab 2 · Two tabs, one cart: optimistic locking with `@Version` (20 min)

### Problem

A shopper has the cart open in two browser tabs. In the first they set three kurtas; in the second, which
still shows the cart before that change, they set the same kurta line to one. The second change silently
overwrites the first, and the cart ends with one kurta. (With two different products nothing visible is lost,
because the server merges the lines; the damage shows when both tabs touch the same line.) Each tab sends its change with the `version` of the cart it
was looking at. Today the server accepts both and the `version` in every answer is `0`: nobody counts, and
nobody checks. A change made on the basis of an outdated view goes through as if it were current.

### Concept

Optimistic locking locks nothing. Hibernate adds `where version = ?` to every update of an entity with a
`@Version` field and counts the rows; no row means somebody else was faster. For a change that arrives in a
later request, the version the client saw must come back and be compared as well. The caller gets a 409 and
decides. Recap in [Study notes §2 · Optimistic locking](#2--optimistic-locking-with-version).

### Steps

**First, see it fail.** In `locking/OptimisticLockingTest.java`, delete the line
`@Disabled("enable in Lab 2")`, and run the class:

```
./mvnw test -pl order-service -am -Dtest=OptimisticLockingTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[ERROR] Failures:
[ERROR]   OptimisticLockingTest.everyChangeCountsTheVersionUp:59
expected: 1L
 but was: 0L
[ERROR]   OptimisticLockingTest.theSecondTabWithTheStaleVersionGets409AndTheFirstChangeStays:71
expected: 409
 but was: 200
[ERROR] Errors:
[ERROR]   OptimisticLockingTest.twoWritersInTheSameMomentOneCommitsAndOneFails:109 » Execution … DataIntegrityViolationException: … Duplicate entry '…-KURTA-M' for key 'cart_lines.PRIMARY' …
[ERROR] Tests run: 5, Failures: 2, Errors: 1, Skipped: 0
```

The third one is two threads writing the same cart at the same moment. Without a version they collide
wherever they happen to meet, here on the primary key of a line.

1. **`TODO(lab-2.1)` The version.** In `order/cart/infrastructure/CartEntity.java`, replace the TODO comment
   above the field:

   ```java
       @Version
       private long version;
   ```

   `jakarta.persistence.Version`; the import is there. The column has existed since the migration. Run the
   test again: **one** failure is left.

   ```
   [ERROR]   OptimisticLockingTest.theSecondTabWithTheStaleVersionGets409AndTheFirstChangeStays:71
   expected: 409
    but was: 200
   ```

   The version counts, and the two threads are caught: one commits, the other gets an
   `ObjectOptimisticLockingFailureException` from Hibernate's `where version = ?`. The two tabs are not
   caught. Their requests do not overlap; the server reloads the cart for the second one and compares the row
   with itself.

2. **`TODO(lab-2.2)` The version the caller saw.** `CartController.SetLineRequest` already carries a
   `version`, and `CartService.setLine` passes it on as `cart.asSeenAt(seenVersion)`. In
   `order/cart/infrastructure/JpaCartRepository.java`, in `save`, replace the TODO comment:

   ```java
           CartEntity entity = jpa.findById(cart.id()).orElseThrow();
           if (entity.getVersion() != cart.version()) {
               throw new ObjectOptimisticLockingFailureException(CartEntity.class, cart.id());
           }
   ```

   (The first line is there already.) Run the test again:

   ```
   expected: 409
    but was: 500
   ```

   The stale change is refused now, as a server error. The log of the test shows
   `ERROR … ApiExceptionHandler : Unexpected failure` with the exception you just threw. Nothing is broken on
   the server; the error contract does not know this exception yet.

3. **`TODO(lab-2.3)` A conflict, not a failure.** The error contract lives in the starter module, because
   every service with a database needs this answer. In
   `shopcentral-starter/src/main/java/com/shopcentral/shared/api/DataApiExceptionHandler.java`, replace the
   TODO comment:

   ```java
       @ExceptionHandler(OptimisticLockingFailureException.class)
       ResponseEntity<Object> staleVersion(OptimisticLockingFailureException exception, WebRequest request) {
           return problem(HttpStatus.CONFLICT, "concurrent-update",
                   "It was changed by someone else in the meantime. Read it again and repeat the change.",
                   exception, request);
       }
   ```

   The handler catches the Spring exception, the parent class, so it covers your own check and Hibernate's.

### Verify

Run `OptimisticLockingTest`:

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.order.locking.OptimisticLockingTest
[INFO] BUILD SUCCESS
```

Read `withoutAVersionCheckTheLastWriterSilentlyWins`: it is the lost update of the study notes in six lines
of SQL, and it passes because seven items went in and six are there.

Then be the two tabs yourself. Restart order-service with your change (`./stop.sh` and `./run.sh --build`, or
Ctrl+C, the `-pl order-service -am` build and `java -jar` in terminal 3) and send the requests of
`order-service/http/carts.http` from top to bottom, or the Postman folder *order-service / Carts*. After the
first request, copy the `id` of the answer into the `@cart` line of the file.

| Request | Answer |
|---|---|
| `POST /api/carts` with `{"storeKey": "in"}` | `201`, `"version":0`, no lines |
| `GET /api/carts/{id}` | `200`, the same cart |
| `PUT /api/carts/{id}/lines/KURTA-M` with `{"quantity": 3, "version": 0}` (tab one) | `200`, `"version":1` |
| `PUT /api/carts/{id}/lines/SPEAKER-BLK` with `{"quantity": 1, "version": 0}` (tab two, stale) | **`409`** |
| the same with `"version": 1` (tab two read again) | `200`, `"version":2`, both lines |
| `POST /api/carts/{id}/checkout` with `{"email": "asha@example.com"}` | `201`, `Location: /api/orders/SC-…` |
| the same again | `409`, `Cart '…' is already checked out` |

The 409 of tab two:

```json
{"detail":"It was changed by someone else in the meantime. Read it again and repeat the change.",
 "instance":"/api/carts/f935cab7-ae15-4021-b2e9-5d915b3a5220/lines/SPEAKER-BLK","status":409,"title":"Conflict",
 "type":"https://api.shopcentral.example/problems/concurrent-update","requestId":"3c7da47e-…"}
```

And the row:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral -e "select id, status, version from orders.carts"
```

```
id                                      status          version
f935cab7-ae15-4021-b2e9-5d915b3a5220    CHECKED_OUT     3
```

Version 3: two changes of lines and the checkout, which closed the cart inside the order's transaction from
Lab 1. If two checkouts of one cart race, the version decides which of them gets the order.

### Watch out

- **`@Version` on the entity is half of it.** Step 1 proved it: Hibernate's check catches overlapping
  transactions and misses the second tab. The version has to go to the client and come back.
- **Never set the version yourself.** `CartEntity` has no setter for it, on purpose. The check compares; the
  counting is Hibernate's.
- **The lines are in another table**, and changing them still counts as changing the cart: an element
  collection belongs to its owner. That is why setting a line moves the cart's version although no column of
  `carts` except `updated_at` changed.
- **`saveAndFlush`, not `save`,** in the repository: the update is sent at once, so a conflict surfaces in
  this method and not later at commit, somewhere up the stack.
- **A record method called `isOpen()` becomes a JSON property `"open"`.** Jackson reads `is…` and `get…`
  methods as properties, on records too. `Cart` calls its method `stillOpen()` for that reason.
- **A client that retries a 409 blindly** with the new version has turned the check into a ritual. Retrying
  is a decision: read, look, decide again.

### Challenge

`aCheckedOutCartCannotBeChangedAndCannotBeCheckedOutTwice` ends by sending a change with `"version": 2` and
expects a 409. Which versions did that cart go through, and would the test still prove its point if it sent
`"version": 0`? Change it, run it, and look at the `type` of the two 409 answers in a debugger or with a
print statement. Put the 2 back.

### In the real world

Every entity that people edit gets a version column; it costs eight bytes and one predicate per update, and
adding it later means deciding what to do with every client that does not send it. Public APIs more often
carry it as `ETag` and `If-Match` and answer `412`; internal ones often put it in the body as you did. Where
conflicts are frequent by nature, such as stock for the last item, teams switch to a different tool: a
pessimistic lock, or a single atomic statement (`update stock set quantity = quantity - 1 where sku = ? and
quantity >= 1`) that needs neither.

## Lab 3 · REST clients: `RestClient` with content-type and accept headers, timeouts and error mapping; `RestTemplate` for reading existing code (25 min)

### Problem

Every order since this morning was priced by `StandInPricing`: a fixed list, no discounts, no request to
anybody. pricing-service is running on port 8082 with the real prices and the discount rules, and nobody
calls it. Calling it means leaving the process: the answer can be slow, can be an error in another service's
words, or can fail to come at all, and none of that may reach the shopper as a hanging request or a `500`.

The store, likewise, comes from `StandInStoreLookup`. Its real client exists, written with `RestTemplate` the
way most existing code is, and it has a defect that a test will show.

### Concept

`RestClient` is Spring's current blocking HTTP client: a fluent chain that names the method, the URI, the
`Content-Type` of what is sent and the `Accept` of what can be read. It has no timeouts unless its request
factory is given some, and it throws its own exceptions for error statuses unless a status handler maps
them. `RestTemplate` is its predecessor, deprecated in the Spring version of this course; headers there need
`exchange` and an `HttpEntity`. Recap in
[Study notes §3 · REST clients](#3--rest-clients-restclient-resttemplate-headers-timeouts-and-error-mapping).

### Steps

The trainer teaches §3 before the break; the steps start after it. Read two pre-built classes first, in
`order/shared/infrastructure/`: `ClientProperties` (the base URLs, the two timeouts, and `requestFactory()`,
which builds a request factory with both) and `UpstreamErrors` (the mapping table of the study notes as two
static methods).

1. **`TODO(lab-3.1)` The stand-in goes, the client becomes the bean.** Delete the file
   `order/pricing/infrastructure/StandInPricing.java`. In `RestClientPricing.java` beside it, replace the
   TODO comment above the class:

   ```java
   @Component
   public class RestClientPricing implements Pricing {
   ```

   With both classes annotated the application would not start: two beans for one `Pricing`.

2. **`TODO(lab-3.2)` Build the client once.** In the constructor, replace the TODO comment and the line
   below it:

   ```java
           this.pricing = builder
                   .baseUrl(clients.pricing().baseUrl())
                   .requestFactory(clients.requestFactory())
                   .build();
   ```

   `builder` is Spring Boot's `RestClient.Builder`, injected. `requestFactory(…)` is where the timeouts come
   in; without that line this client would wait for pricing-service for ever.

3. **`TODO(lab-3.3)` The request.** In `quote`, replace the `TODO(lab-3.3)` comment and the `throw` line.
   Leave the `TODO(lab-3.4)` comment where it is.

   ```java
           return pricing.post()
                   .uri("/api/pricing/quotes")
                   .contentType(MediaType.APPLICATION_JSON)
                   .accept(MediaType.APPLICATION_JSON)
                   .body(new QuoteRequest(currencyCode, items))
                   .retrieve()
                   .body(PriceQuote.class);
   ```

   `MediaType` is `org.springframework.http.MediaType`. `QuoteRequest` is the record a few lines up: the body
   pricing-service expects. `PriceQuote` is order-service's own record for the answer.

   In `clients/RestClientPricingTest.java` (test folder), delete `@Disabled("enable in Lab 3")` and run the
   class. It needs no database and no Spring context, so it takes seconds:

   ```
   ./mvnw test -pl order-service -am -Dtest=RestClientPricingTest -Dsurefire.failIfNoSpecifiedTests=false
   ```

   ```
   [ERROR] Tests run: 6, Failures: 4, Errors: 0, Skipped: 0
   [ERROR]   RestClientPricingTest.a404OfTheOtherServiceIsOurNotFoundWithItsWords:97
   [ERROR]   RestClientPricingTest.aServiceThatAnswersTooSlowlyIsCutOffAtTheReadTimeout:122
   [ERROR]   RestClientPricingTest.aServiceThatIsNotThereIsUnavailable:135
   [ERROR]   RestClientPricingTest.anyOtherErrorStatusIsABadGatewayNotOurCallersFault:104
   ```

   Two pass: the request has both headers and the right body, and the answer is read into `PriceQuote`. Four
   fail, and each failure message shows what this client throws when left alone:

   ```
   Expecting actual throwable to be an instance of:
     com.shopcentral.shared.domain.NotFoundException
   but was:
     org.springframework.web.client.HttpClientErrorException$NotFound: 404 Not Found: "{… "detail": "Price in GBP for SKU 'NO-SUCH-SKU' was not found"}"

   Expecting actual throwable to be an instance of:
     com.shopcentral.shared.domain.UpstreamException
   but was:
     org.springframework.web.client.ResourceAccessException: I/O error on POST request for "http://localhost:…/api/pricing/quotes": Request cancelled
   ```

   The timeout already works (`Request cancelled` after 300 ms, not after the two seconds the stub takes).
   What is missing is the translation.

4. **`TODO(lab-3.4)` Map the errors.** Replace the `TODO(lab-3.4)` comment and the statement of step 3 with:

   ```java
           try {
               return pricing.post()
                       .uri("/api/pricing/quotes")
                       .contentType(MediaType.APPLICATION_JSON)
                       .accept(MediaType.APPLICATION_JSON)
                       .body(new QuoteRequest(currencyCode, items))
                       .retrieve()
                       .onStatus(HttpStatusCode::isError, (request, response) -> {
                           throw UpstreamErrors.ofResponse(SERVICE, response);
                       })
                       .body(PriceQuote.class);
           } catch (ResourceAccessException e) {
               throw UpstreamErrors.ofFailure(SERVICE, e);
           }
   ```

   Two additions: `onStatus` for an answer with an error status, and the `catch` for no answer at all. Run
   the test: 6 of 6.

5. **`TODO(lab-3.5)` The `RestTemplate`, switched on.** Delete
   `order/catalog/infrastructure/StandInStoreLookup.java`. In `RestTemplateStoreLookup.java` beside it,
   replace the TODO comment above the class:

   ```java
   @Component
   public class RestTemplateStoreLookup implements StoreLookup {
   ```

   Read the class, and `catalogRestTemplate` in `CatalogClientConfiguration.java`: a `RestTemplateBuilder`
   with a root URI, the same request factory and a `ResponseErrorHandler` that calls the same
   `UpstreamErrors`. This is what a well-kept `RestTemplate` looks like. Then delete
   `@Disabled("enable in Lab 3")` in `clients/RestTemplateStoreLookupTest.java` and run it:

   ```
   [ERROR]   RestTemplateStoreLookupTest.itAsksForTheStoreWithAnAcceptHeaderAndReadsOnlyWhatOrdersNeed:57 Request header [Accept] expected:<application/json> but was:<application/json, application/*+json>
   ```

   `getForObject` has no parameter for headers. The template filled in `Accept` from the list of everything
   its converters can read, which is more than this client wants to promise.

6. **`TODO(lab-3.6)` Say what you can read.** In `find`, replace the TODO comment and the `getForObject`
   line inside the `try`:

   ```java
               HttpHeaders headers = new HttpHeaders();
               headers.setAccept(List.of(MediaType.APPLICATION_JSON));
               ResponseEntity<StoreInfo> response = catalog.exchange("/api/stores/{key}", HttpMethod.GET,
                       new HttpEntity<>(headers), StoreInfo.class, storeKey);
               return response.getBody();
   ```

   Compare with step 3: the same decisions (method, URI, header, type of the answer), spread over an
   `HttpHeaders`, an `HttpEntity` and six arguments.

### Verify

Both client tests:

```
./mvnw test -pl order-service -am "-Dtest=RestClientPricingTest,RestTemplateStoreLookupTest" -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.order.clients.RestClientPricingTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.order.clients.RestTemplateStoreLookupTest
[INFO] BUILD SUCCESS
```

Open `RestClientPricingTest` and match its six tests to the table in study notes §3: both headers, our own
record, 404 kept as 404 with the other service's words, 400 and 500 turned into 502, a slow answer cut off
as 504, nobody listening as 503. The two test classes also show two ways of testing a client: a real HTTP
stub (WireMock) for the `RestClient`, and `MockRestServiceServer`, which replaces the connection inside the
template, for the `RestTemplate`.

The whole system, with the real clients, is Lab 5. If you are ahead, restart order-service now and place the
order of [Before the session](#before-the-session): the total is `789412`.

### Watch out

- **One `RestTemplate` is kept on purpose, and it is `RestTemplateStoreLookup`.** The compiler warns about it
  on every build: `RestTemplate … has been deprecated and marked for removal`. That warning is what you will
  see in existing systems after their next Spring upgrade, and reading and repairing such a client is today's
  lesson. Do not use it as a model for new code; `RestClientPricing` is the model.
- **A POST without its body.** The JDK's `HttpClient`, which sends our requests, asks a plain-HTTP server to
  upgrade to HTTP/2 with its first request. WireMock accepts the upgrade and loses the body of the POST; the
  client then fails with `I/O error on POST request …: EOF reached while reading`, while GETs work. That is
  why `ClientProperties.requestFactory()` sets `HttpClient.Version.HTTP_1_1`. Tomcat ignores the upgrade, so
  the real services work either way, which is what makes this one hard to find.
- **`onStatus` does not see a timeout.** There is no status when there is no response. Without the `catch`
  of step 4, a stopped pricing-service is a `500` for the shopper.
- **A 400 from pricing is a 502 from us.** If pricing-service rejects our request, order-service built it
  wrongly. Passing the 400 on would send the shopper looking for a mistake they did not make.
- **`RestClient.builder()` instead of the injected builder** compiles and works, without the application's
  JSON settings, metrics or customizers. And the other way round: if you ever declare a `RestClient.Builder`
  bean of your own, Spring Boot's steps back together with its customizers, unless your bean is made with
  `RestClientBuilderConfigurer.configure(RestClient.builder())`.
- **`MockRestServiceServer.bindTo(builder)` is undone by a later `.requestFactory(…)`** on the same builder,
  and our clients set one for the timeouts. That is the reason the `RestClient` tests use WireMock.
- **Imports.** `MediaType`, `HttpHeaders`, `HttpEntity`, `HttpMethod`, `HttpStatusCode` and `ResponseEntity`
  are all in `org.springframework.http`. `jakarta.ws.rs.core.MediaType` and `java.net.http.HttpHeaders` are
  the wrong ones.

### Challenge

Make order-service impatient. Start it with a read timeout that no service can meet, and place an order:

```
java -jar order-service/target/order-service.jar --shopcentral.clients.read-timeout=1ms
```

Which status do you get, which service does the answer name and why that one, and is there an order row
afterwards? Then decide what a sensible read timeout for a quote would be, and what you would want to know
about pricing-service before choosing it. Start order-service again without the argument.

### In the real world

Client code is where services meet, and most production incidents between services trace back to one of
three omissions practised here: no timeout, no error mapping, or a shared class instead of an own record. A
review of a client asks for all three and for a test against a stub that can be slow and can fail. Large
systems add what Day 5 adds: retries, circuit breakers and bulkheads around exactly this call. And a system
that still has two hundred `RestTemplate` call sites migrates them one at a time, starting with the ones
somebody has to change anyway.

## Lab 4 · Declarative clients with `@HttpExchange` (15 min)

### Problem

The product names on an order line still come from `StandInProductLookup`, which knows four SKUs by heart.
catalog-service answers the real question at `GET /api/variants/{sku}`. One more hand-written client would be
the third copy of the same chain of calls, for a request that is fully described by its path. The catalogue
has many more routes that order-service might use; written this way, the client grows by ten lines per
route.

### Concept

An `@HttpExchange` interface describes requests the way a controller describes handlers, and nobody
implements it. `HttpServiceProxyFactory` makes a proxy that turns each call into a request and sends it
through a `RestClient`, which keeps the base URL, the timeouts and the error mapping. Recap in
[Study notes §4 · Declarative clients](#4--declarative-clients-with-httpexchange).

### Steps

All four files are in `order/catalog/infrastructure/`.

1. **`TODO(lab-4.1)` The last stand-in goes.** Delete `StandInProductLookup.java`. In
   `HttpExchangeProductLookup.java`, replace the TODO comment above the class:

   ```java
   @Component
   public class HttpExchangeProductLookup implements ProductLookup {
   ```

2. **`TODO(lab-4.2)` The interface.** In `CatalogHttpApi.java`, replace both TODO comments and the method:

   ```java
   @HttpExchange(url = "/api", accept = "application/json")
   public interface CatalogHttpApi {

       @GetExchange("/variants/{sku}")
       SkuInfo variant(@PathVariable String sku);
   }
   ```

   Three annotations, all imported already: `HttpExchange` and `GetExchange` from
   `org.springframework.web.service.annotation`, and the same `@PathVariable` a controller uses. Compare with
   `VariantController` in catalog-service: `@RequestMapping("/api/variants")`, `@GetMapping("/{sku}")`,
   `@PathVariable String sku`. `accept` on the interface is the `Accept` header of every request.

3. **`TODO(lab-4.3)` The proxy, as a bean.** In `CatalogClientConfiguration.java`, replace the TODO comment
   and the whole method below it:

   ```java
       @Bean
       public CatalogHttpApi catalogHttpApi(RestClient.Builder builder, ClientProperties clients) {
           RestClient restClient = builder
                   .baseUrl(clients.catalog().baseUrl())
                   .requestFactory(clients.requestFactory())
                   .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
                       throw UpstreamErrors.ofResponse(SERVICE, response);
                   })
                   .build();
           return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
                   .createClient(CatalogHttpApi.class);
       }
   ```

   The first statement is Lab 3 again, with the status handler set once for the client
   (`defaultStatusHandler`) instead of per request. The second makes the implementation.

4. **`TODO(lab-4.4)` The port.** In `HttpExchangeProductLookup.java`, replace the TODO comment and the
   `throw` line in `bySku`:

   ```java
           try {
               return catalog.variant(sku);
           } catch (ResourceAccessException e) {
               throw UpstreamErrors.ofFailure(CatalogClientConfiguration.SERVICE, e);
           }
   ```

   The use case keeps depending on `ProductLookup`, an interface of its own domain. `CatalogHttpApi` mirrors
   another service's API and stays in `infrastructure`; this small class connects the two and catches the one
   thing a status handler cannot.

### Verify

In `clients/HttpExchangeCatalogTest.java`, delete `@Disabled("enable in Lab 4")` and run it:

```
./mvnw test -pl order-service -am -Dtest=HttpExchangeCatalogTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.order.clients.HttpExchangeCatalogTest
[INFO] BUILD SUCCESS
```

Read the first two tests. `nobodyWroteAClassForTheInterface` asserts that the object is a JDK proxy.
`aMethodCallIsAGetWithThePathOfTheAnnotationsAndTheArgumentInIt` calls `catalog.variant("KURTA-M")` and then
asks the stub what arrived: `GET /api/variants/KURTA-M` with `Accept: application/json`.

The route itself has been there since the session began. Ask catalog-service directly:

```
GET http://localhost:8081/api/variants/KURTA-M
```

```json
{"sku":"KURTA-M","name":"Size M","productKey":"cotton-kurta","productName":"Cotton Kurta","status":"PUBLISHED"}
```

`SkuInfo`, the record `variant` returns, has exactly these five components because order-service asked for
this route. Had it used `GET /api/products/{key}` instead, the record would name three of that answer's
fields and ignore the rest.

### Watch out

- **The interface shows the request and hides the behaviour.** Base URL, timeouts and error mapping are in
  the `@Bean` method. A reviewer who reads only `CatalogHttpApi` cannot tell whether this client has a
  timeout.
- **`@Bean` forgotten in step 3:** the application does not start, with
  `Parameter 0 of constructor in …HttpExchangeProductLookup required a bean of type '…CatalogHttpApi' that could not be found`.
- **A stand-in left behind:** `expected single matching bean but found 2`. The message names both.
- **Do not move `CatalogHttpApi` into a shared module** for catalog-service to implement. The two services
  could then not be released separately. The caller owns the interface, for the part of the API it uses.
- **`@HttpExchange` is not `@FeignClient`.** The idea is the same, the library is not; Feign arrives on
  Day 4 together with service discovery.
- **A `@Configuration` class nested in a test class is taken for the application under test.** If you write
  a `@SpringBootTest` of your own and nest a configuration class in it, Spring Boot stops looking for
  `OrderServiceApplication` and starts only your nested class. Say which application is meant,
  `@SpringBootTest(classes = OrderServiceApplication.class)`, or use `@TestConfiguration` and import it, as
  `@OrderServiceTest` does.

### Challenge

`RestTemplateStoreLookup` could retire. Add a second method to `CatalogHttpApi` for
`GET /api/stores/{key}` that returns a `StoreInfo`, and write a second small adapter class that implements
`StoreLookup` with it. What do you have to remove for the application to start, and which test would you
port? Keep your solution on a branch; the course keeps the `RestTemplate`.

### In the real world

Teams that call many endpoints of the same service converge on the declarative style, with Spring's HTTP
interfaces or with Feign, because the interface doubles as documentation of what this service uses of the
other. Where the other service publishes an OpenAPI document, the interface and its records are often
generated from it at build time. The discipline that matters stays the same as in Lab 3: one place that
decides timeouts and error mapping for that service, and a port in front so that the use case does not know
which style is behind it.

## Lab 5 · Three services, `pricing`, `catalog` and `order`, calling each other (10 min)

### Problem

Every piece has been tested on its own, with stubs in the place of the other services. Nobody has yet seen
one order travel through the three real ones, or seen what the shopper gets when one of them is not there.
And the split itself, which you were handed this morning, is worth ten minutes of reading now that you have
worked in it.

### Concept

Three Spring Boot applications, each with its own port, database and package root; a small starter with what
all of them must do the same way; and an order that takes four requests to two services before one short
transaction stores it. Recap in
[Study notes §5 · Microservices with Spring Boot](#5--microservices-with-spring-boot-three-services-calling-each-other).

### Steps

This lab writes no code. It runs what the starter brought and the labs filled in.

1. **Enable the last test.** In `ThreeServicesTest.java` (directly under
   `order-service/src/test/java/com/shopcentral/order/`), delete `@Disabled("enable in Lab 5")`. It runs
   order-service for real and lets WireMock play the other two. It is part of the build in
   [Ship it](#ship-it); read its test names now.

2. **Restart with today's code.** All three services, without the `dev` profile:

   ```
   with the scripts:   ./stop.sh
                       ./run.sh --build                 (Windows: .\stop.cmd, then .\run.cmd --build;
                                                         if RUN_ARGS is still set from Lab 1: $env:RUN_ARGS="")

   by hand:            Ctrl+C in terminal 3
                       ./mvnw -q package -DskipTests -pl order-service -am
                       java -jar order-service/target/order-service.jar
   ```

   The log of order-service has no `STAND-IN` line any more.

3. **One order, with a name.** Send the first request of `order-service/http/orders.http` with one more
   header, so that you can find it again:

   ```
   POST http://localhost:8083/api/orders
   Content-Type: application/json
   X-Request-Id: checkout-42

   {"storeKey": "in", "email": "asha@example.com",
    "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}
   ```

4. **Take one service away.** Stop pricing-service: with the scripts on macOS or Linux
   `kill $(cat .run/pricing-service.pid)`; on Windows close the minimised window `sbmc-pricing-service`; by
   hand Ctrl+C in terminal 2. Send the same request again. Then start pricing-service again (`./run.sh` or
   `.\run.cmd` starts whatever is not running; by hand, `java -jar` in terminal 2).

5. **Read where the shared code went.** Open `docs/modules.md` and read the two tables, "What happened to
   `shared`" and the list below it, "What is deliberately not shared". Then open
   `shopcentral-starter/src/main/java/com/shopcentral/starter/ShopCentralAutoConfiguration.java`: the starter
   you wrote on Day 1 for one filter now delivers the error contract to three services.

### Verify

The order of step 3:

```
HTTP/1.1 201
X-Request-Id: checkout-42
Location: /api/orders/SC-1003

{"orderNumber":"SC-1003", … "subtotal":{"currencyCode":"INR","centAmount":949600},
 "discountTotal":{"currencyCode":"INR","centAmount":160188},"total":{"currencyCode":"INR","centAmount":789412},"status":"PLACED", …}
```

Your order number depends on how many orders you placed today. The total does not: `789412`, with a discount
of `160188`. Before the session the same request answered `949600` and `0`. The difference is pricing-service.

The log of order-service (`logs/order-service.log`, or terminal 3) has the event, with your request id in
the third bracket:

```
… INFO … [order-service] [… -exec-2] [checkout-42] order-events : OrderPlaced orderNumber=SC-1003 store=in email=asha@example.com total=789412 INR
```

Now look for `checkout-42` in the logs of the other two services. It is not there. Four requests went to
them on behalf of this order, and nothing in their logs says so. That is the first lab of tomorrow.

The order of step 4, with pricing-service stopped:

```
HTTP/1.1 503
Content-Type: application/problem+json

{"detail":"pricing-service could not be reached","instance":"/api/orders","status":503,"title":"Service Unavailable",
 "type":"https://api.shopcentral.example/problems/upstream-failure","requestId":"…","service":"pricing-service"}
```

It came back at once, it says which service failed, and nothing was stored:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral -e "select count(*) from orders.orders; select last_number from orders.order_numbers"
```

The count and the last number are what they were after step 3. The failure happened in `prepare`, before any
transaction was opened; there was nothing to roll back.

Each service has its own tables and its own migration history:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral -e "show tables from orders; show tables from pricing"
```

```
Tables_in_orders
cart_lines
carts
flyway_schema_history
order_attempts
order_lines
order_numbers
orders
Tables_in_pricing
flyway_schema_history
prices
```

### Watch out

- **`RUN_ARGS` still set** from Lab 1 starts all three services with the `dev` profile: correct answers, very
  long logs.
- **The catalogue was asked three times** for one order: once for the store, once per SKU. An order of
  thirty lines is thirty-one requests before pricing is asked. It is correct and it is slow; a route that
  takes a list of SKUs, or a local copy of what orders need, is the usual answer.
- **The event is published after the commit, outside the transaction.** If order-service dies between the
  two, the order exists and nobody heard of it. Day 7 closes that gap.
- **The services find each other by `localhost` and a port from configuration.** Start a second
  catalog-service on another port and order-service will never use it. Day 4, session 2.
- **Product SKUs for your own experiments:** the unpublished product is `RAINCOAT-M` (and `RAINCOAT-L`); an
  order for it is a `400`, "'Rain Jacket, Size M' is not on sale".

### Challenge

Stop catalog-service instead of pricing-service and place the order. Before you send it: which status, and
which `service` in the body? Then start catalog-service again, stop MySQL (`docker compose stop`), and ask
`GET http://localhost:8083/actuator/health/readiness`. It takes about a minute to answer: two health checks
each wait 30 seconds for a database connection. Which component reports the problem, and what would a
load balancer do with that answer? Start MySQL again with `docker compose up -d --wait`.

### In the real world

What you ran is a small distributed system with its usual first properties: an operation that needs several
services to be up, errors that have to name their origin, and logs in three places. Teams reach this point
quickly and then spend their effort on what today left out: finding services without fixed addresses,
surviving slow ones, one entry point, configuration in one place, and tracing a request across all of them.
Those are the next three days. Whether a system should be split this way at all, and where the boundaries
belong, is tomorrow's first question.

## Ship it

1. **The whole build from scratch**, with nothing skipped:

   ```
   ./mvnw clean verify                              (Windows: .\mvnw.cmd clean verify)
   ```

   ```
   [INFO] Tests run: 13, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 108, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 36, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

   On Windows, stop the services first (`.\stop.cmd`, or Ctrl+C in the three terminals): `clean` cannot
   delete a JAR that is running. Start them again afterwards.

2. **No leftovers.** Search the project for `TODO(lab-`, for `@Disabled` and for `StandIn`: none should be
   found. (An unused `import org.junit.jupiter.api.Disabled;` in the six test classes may go too.)

3. **The boundaries.** Search `order-service/src/main/java` for `org.springframework.web.client`: every hit
   is in a folder called `infrastructure`. Open `OrderService`: no `@Transactional` annotation (its Javadoc
   says why), and no import from `org.springframework.web`. Search for `com.shopcentral.catalog` and `com.shopcentral.pricing`: no hit.
   order-service uses no class of the services it calls.

4. **The acceptance criteria.** Walk the eight of the [feature brief](#feature-brief) with your neighbour as
   reviewer. For criterion 4, be the two tabs in front of them; for criterion 6, stop pricing-service in
   front of them.

5. **Commit**, if you work in Git: one commit per lab is ideal.

## Wrap-up: what you can now do

- Say where `@Transactional` runs, and name three situations in which it silently does nothing.
- Predict whether a transaction commits or rolls back from the type of the exception, and change the rule
  with `rollbackFor`.
- Choose between `REQUIRED`, `REQUIRES_NEW` and `MANDATORY` for a method, and say what `REQUIRES_NEW` costs.
- Read a transaction in the log: created, joined, suspended, committed.
- Keep remote calls out of a database transaction, and explain why.
- Add optimistic locking to an entity, carry the version through an API, and answer a conflict with a 409.
- Call another service with `RestClient`: content-type and accept headers, a connect and a read timeout, and
  errors mapped to your own `ProblemDetail` contract as 404, 502, 503 or 504.
- Read a `RestTemplate` client, set a header on it with `exchange`, and say what its deprecation means for
  existing code.
- Write an `@HttpExchange` interface, build its proxy on a `RestClient`, and say where its timeouts live.
- Start three services, follow one order through them, and say what is shared between them and what is not.
- Tell a SOAP service from a REST service by its contract, and say where each is met.

Three questions to take home: Which `@Transactional` method in your own system calls another system while
its transaction is open? Which of your HTTP clients has no read timeout? And which entity that people edit
has no version?

Reading for this evening: [study notes §6](#6--web-services-in-the-enterprise-soap-and-wsdl-rest-and-openapi),
the overview of SOAP and REST. It has no lab, and tomorrow's first topic builds on it.

**The day's checkpoint, 13:45.** On every machine, before the questions:

| Check | Expected |
|---|---|
| `docker compose ps` | `sbmc-mysql-1 … (healthy)` |
| `./mvnw verify` (already run in Ship it) | four result lines, 13, 108, 24 and 36 tests, `Skipped: 0` in each, `BUILD SUCCESS` |
| `GET http://localhost:8082/actuator/health` | `"status":"UP"`: pricing-service is running on 8082 |
| `GET http://localhost:8081/api/variants/KURTA-M` | the kurta's variant, from catalog-service on 8081 |
| `POST http://localhost:8083/api/orders` with the order of Lab 5 and `X-Request-Id: checkpoint` | `201`, total `789412`, discount `160188` |
| The log of order-service | one line with `[checkpoint]` and `OrderPlaced … total=789412 INR` |
| `GET http://localhost:8083/api/order-attempts` | the newest entry is `PLACED` with that order number |

That is one order followed through three services: the store and two variants from the catalogue, the quote
from pricing, the rows and the event from orders. If a machine is not there, the fastest way to be ready for
tomorrow is tomorrow's starter, which is today, finished. Stop the services with `./stop.sh` (`.\stop.cmd`)
or Ctrl+C; leave MySQL running or stop it with `docker compose down` (without `-v`: the data stays).

## Next session

**D4-S1 · Microservices architecture, applied.** ShopCentral's boundaries are drawn, and a checkout crosses
four services. The session begins away from the keyboard: service-oriented architecture and microservices,
how the web-service concepts of tonight's reading reappear in them, and the decisions of topology,
granularity, database scope and deployment, drawn for ShopCentral. Then a fourth service joins,
`inventory-service` with a database of its own, and a checkout has to reserve stock in it. You will see what
happens when step three of four fails after step two has written something elsewhere, and undo it by hand: a
compensation. The last lab carries the request id you used today across every call and every log line. Its
starter is this session, finished.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `./mvnw … -pl order-service` fails with `Could not resolve dependencies for project com.shopcentral:order-service` | `-am` is missing. The modules are never installed; Maven must build order-service together with the modules it needs: `-pl order-service -am`. |
| `spring-boot:run` fails with `Unable to find a suitable main class` | The goal ran in the parent or in a library module. Start the services from their JARs, as in [Before the session](#before-the-session). |
| A service does not start: `Port 8081 was already in use` (or 8082, 8083) | An earlier run is still alive. `./stop.sh` (`.\stop.cmd`), or find the terminal it runs in. If something else on your machine owns the port, move the service: `CATALOG_PORT`, `PRICING_PORT`, `ORDER_PORT`. |
| `run.sh` says `… did not start` and prints the end of a log | Read the first `ERROR` or `APPLICATION FAILED TO START` in that log, not the last line. The three most likely causes are the next three rows. |
| `expected single matching bean but found 2: restClientPricing,standInPricing` (or the store or product pair) | A real client got its `@Component` and its stand-in was not deleted: Lab 3 steps 1 and 5, Lab 4 step 1. |
| `required a bean of type '…Pricing' that could not be found` (or `StoreLookup`, `ProductLookup`, `CatalogHttpApi`) | The stand-in was deleted and the real class has no `@Component`, or `catalogHttpApi` has no `@Bean` (Lab 4 step 3). |
| `Communications link failure` | MySQL is not running or not yet healthy, or the service looks at another port than Compose published. `docker compose ps`; check `MYSQL_PORT` in **this** terminal. |
| `Access denied for user 'shopcentral'@'%' to database 'orders'` | The databases were never created: the script in `docker/mysql/` runs only when the data volume is empty, and only if the Docker engine can see the project folder. With Colima or Rancher Desktop that means a folder inside your home directory. Move the project there, then `docker compose down -v` and `docker compose up -d --wait`. |
| catalog-service: `Migration checksum mismatch` or `Schema validation: missing column` | The `catalog` database is the one you worked in this morning, and it differs from the finished state. Reset: `docker compose down -v`, `docker compose up -d --wait`, start the services. It deletes every database of the course on your machine; today that costs nothing. |
| An order is answered `500` and the log says `UnsupportedOperationException: TODO(lab-x.y)` | A placeholder body is still there. The message is the step. |
| An order is answered `500` and the log says `No existing transaction found for transaction marked with propagation 'mandatory'` | `nextOrderNumber` was called without a transaction: `@Transactional` is missing on `OrderRecorder.record` (Lab 1 step 1), or `record` is called on `this`. |
| A stale cart change is answered `500` | The handler of Lab 2 step 3 is missing, or the starter module was not rebuilt: the build must include it (`-am`, or the whole project). |
| An order is answered `503` with `"service":"pricing-service"` although it is running | order-service looks for it on another port. Both read `PRICING_PORT`; it must have the same value in the terminals of both. The same for `CATALOG_PORT`. |
| An order is answered `504` | The other service took longer than `shopcentral.clients.read-timeout` (2 s). Its own log shows what it was doing; a breakpoint in the other service's debugger is the usual cause in a classroom. |
| The total is still `949600` after Lab 3 | The order-service that is running is the old one. `./stop.sh`, then `./run.sh --build`; by hand, Ctrl+C before the build. |
| Windows: the build fails with `Unable to delete` or `The process cannot access the file` on a JAR | A service started from that JAR is running. `.\stop.cmd`, or Ctrl+C in its terminal, then build. |
| Windows: `.\stop.cmd` leaves a service running | Close its window (`sbmc-<name>`), or stop the `java` process in Task Manager. |
| PowerShell: `run.cmd` "is not recognized" | PowerShell does not run programs from the current folder by name. Type `.\run.cmd`. |
| PowerShell: Maven reports an unknown lifecycle phase such as `.failIfNoSpecifiedTests=false` | The `-D` argument was split at the dot. Put it in double quotes. |
| PowerShell: `curl` prints an object, or fails on `-H` | `curl` is an alias there. Use `curl.exe`, the `http/` files or Postman. |
| Tests: `Could not find a valid Docker environment` | The Docker engine is not running, or Testcontainers cannot find it. **Colima:** from the terminal the build finds Colima by itself (a Maven profile in the parent `pom.xml` switches on when `~/.colima/default/docker.sock` exists). For tests run **from the IDE**, set two environment variables in the run configuration: `DOCKER_HOST=unix://<your home>/.colima/default/docker.sock` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`. |
| A client test fails with `EOF reached while reading` on a POST | `ClientProperties.requestFactory()` was changed and no longer forces HTTP/1.1; see Lab 3, Watch out. |
| The IDE shows errors that the terminal build does not | Reload the Maven project; the starter has five modules and the IDE may have imported it before the first build. The terminal build is the truth. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the session is in the `solution` folder on the `solution` branch, but parts of it only work once every lab is done. The next session starts from its own starter, so nothing is lost. |

<!-- /portal:hands-on-lab -->
