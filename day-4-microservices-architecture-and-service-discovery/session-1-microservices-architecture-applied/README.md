# D4-S1 · Microservices architecture, applied

**ShopCentral's boundaries are drawn, and a checkout crosses four services.** Day 4 · Session 1 · 120 minutes ·
about 95 minutes of labs · runs: catalog-service on port 8081, pricing-service on 8082, order-service on 8083
and, from Lab 2, inventory-service on 8084; MySQL 8.4 in a container on port 3306

<!-- portal:study-notes -->

## 1 · Architecture: SOA, microservices, and the system drawn

### What a service is

A **service** is a part of a system that runs as a process of its own, owns some data, and is used only
through a contract: a set of requests it answers and the messages it sends. Nothing else of it is visible. Its
classes, its tables and the framework it is written with are private, which is the whole point: what nobody
else can see can be changed without asking anybody.

A **module** has a contract too, a Java interface, but it shares a process, a release and usually a database
with every other module of the application. That one application is a **monolith**. The word is a description
and not an insult: a monolith with clean modules is easier to build, test, run and debug than any distributed
system, and it is the right start for most products.

| | A module in a monolith | A service |
|---|---|---|
| Its contract is | a Java interface | an API over the network: requests, responses, events |
| A call is | a method call: nanoseconds, cannot be lost | a network call: milliseconds, can fail or time out |
| Its data lives in | the application's database, beside everyone else's | a database only it reads and writes |
| It is released | with the whole application | on its own |
| A boundary is enforced by | discipline and code review | the network: there is no other way in |
| When it crashes | the application is down | the others keep running, if they were built to |

ShopCentral was a monolith for three days, with modules called catalog, pricing and order. Since yesterday
those three are services. Today a fourth joins, and the session asks the questions that should be asked before
a system is cut: which architecture is this, where are the cuts, who owns which data, and what did it cost.

### Service-Oriented Architecture, as it was built

**Service-Oriented Architecture (SOA)** is the idea that an enterprise's software should be a set of services
that are described by contracts, can be found, and are reused by many applications: one "customer service"
for the web shop, the call centre and the billing run. The idea is from the late 1990s and is sound. What
people usually mean by "SOA" is the way it was built in the 2000s:

- **Web services** in the narrow sense: SOAP messages (an XML envelope with a header and a body) described by
  **WSDL** (which operations, which messages) and **XSD** (the shape of every message), listed in a registry
  (**UDDI**), and extended by the **WS-\*** standards: WS-Security, WS-ReliableMessaging, WS-AtomicTransaction.
- An **enterprise service bus (ESB)** in the middle. Services do not call each other; they call the bus, and
  the bus routes, converts between formats and protocols, and often runs the business process itself
  (orchestration, commonly written in BPEL).
- A **canonical data model**: one agreed definition of "customer" or "order" for the whole enterprise.
- **Shared infrastructure**: several services deployed into one application server, frequently on one shared
  database, released together on a schedule, governed by a central team.

It delivered reuse and integration between systems that had never talked to each other. It also concentrated
change: a new field for one consumer meant a change to the canonical model, to the bus and to a release that
many teams shared. The bus, built to decouple the services, became the thing every one of them depended on.

### Microservices architecture

**Microservices architecture** builds *one application* as a set of small services, each of which:

- is organised around a **business capability** (catalogue, pricing, inventory, ordering), not around a
  technical layer ("the database service", "the validation service");
- **owns its data**: its own database, which no other service reads or writes;
- is **deployed independently**: its own build, its own release, its own process, its own number of instances;
- talks to the others over **simple, standard protocols**, with the logic in the services and none in the
  pipes between them ("smart endpoints, dumb pipes");
- is **owned by one team** from the code to production;
- is **built to expect failure**: the service it calls may be slow, down or an older version.

"Micro" is about the size of the *responsibility*, not about lines of code. A service that does one thing a
business person can name is a microservice at ten thousand lines; a three-hundred-line service that cannot do
anything without calling four others is a distributed function, and a problem.

The style is a child of SOA and keeps its core: services, contracts, loose coupling. What it changed is what
is shared (as little as possible) and where the intelligence sits (in the services).

### SOA and microservices compared

| | Classic SOA, as it was commonly built | Microservices | In ShopCentral |
|---|---|---|---|
| Scope | the enterprise: services reused across applications | one application, cut into services that are released separately | four services of one shop |
| Communication | an ESB routes, transforms and orchestrates | smart endpoints, dumb pipes: plain HTTP or a simple broker | order-service calls the other three directly; nothing sits between them |
| Contracts | WSDL and XSD, SOAP, the WS-\* standards | HTTP's own semantics, JSON, a problem document for errors; OpenAPI where a formal contract is wanted | resources and status codes, `application/problem+json`, request files that anyone can run |
| Data | often one shared database, or one canonical model | a database per service, a model per service | four databases; order-service has its own small record for "a SKU", not the catalogue's product class |
| Transactions | distributed: two-phase commit, WS-AtomicTransaction | local transactions and compensation | a checkout reserves stock in one database and stores an order in another, and undoes the first if the second fails |
| Governance | central: one team owns the bus and the canonical model | per service: a team owns one service end to end | one small shared library with the few rules all four follow |
| Deployment | several services in one application server, released together | one process per service, released alone | four executable JARs |
| Reuse | a goal: one service for many applications | not a goal: a copy is preferred to a shared dependency | no shared domain classes, no shared client library |

One honest reading of that table: order-service decides the order of the steps of a checkout and calls the
others, which is the job an ESB did. The orchestration did not disappear. The difference is where it lives and
who owns it: in a service, in Java, tested and released with that team's code, instead of in a shared product
configured by a different team.

### How microservices implement the web-service concepts

A "web service" is software that offers its functions to other software over web protocols. SOAP services and
REST services are both web services, and a microservice with an HTTP API is one too. Every concept of the
SOAP world still has to be answered in a microservices system; the heavy standards were replaced by simpler
means, and some of the work moved from the standard into your code.

| Concept | In the SOAP world | In a microservices system | In ShopCentral |
|---|---|---|---|
| Service description | WSDL | OpenAPI, or the code and runnable examples | controller mappings, `GET /actuator/mappings`, `.http` files and a Postman collection |
| Message format | XML validated against an XSD | JSON, read tolerantly: unknown fields are ignored | records that take only the fields the caller needs |
| Operation | an operation in a SOAP body, always sent with POST to one address | a resource and an HTTP method | `PUT /api/carts/{id}/lines/{sku}`, `DELETE /api/inventory/reservations/{id}` |
| Fault | a SOAP Fault inside a `200` or `500` | an HTTP status and a problem document (RFC 9457) | `409` with `application/problem+json` when stock is short |
| Discovery | UDDI | a service registry or the platform's DNS | fixed addresses today; a Eureka registry in the next session |
| Reliability | WS-ReliableMessaging | timeouts, retries and idempotent operations in the caller; a broker for what must not be lost | reserving and releasing are safe to repeat; timeouts on every client |
| Transactions | WS-AtomicTransaction, two-phase commit | a saga: local transactions and compensations | the checkout releases its reservation when a later step fails |
| Security | WS-Security: signed and encrypted messages | TLS on the wire; OAuth 2.0 and JWT for who is calling | not built in this course |
| Routing and mediation | the ESB | an API gateway that only routes; integration code inside a service | a gateway on Day 6, Apache Camel inside services on Days 7 and 8 |
| Correlation | WS-Addressing's `MessageID` and `RelatesTo` | a correlation id header, or W3C Trace Context | `X-Request-Id`, on every call and every log line |

The pattern in the right-hand columns: where SOAP had a standard, microservices have a convention plus a
little code. That is cheaper to start with and it means the team, and not the middleware, is responsible for
reliability, transactions and tracing. Three of today's four labs are exactly that code.

### Protocols and standards

What services use to talk, and what each is for:

| Protocol or standard | What it is | Use it for |
|---|---|---|
| **HTTP with REST** | resources addressed by URI, a small fixed set of methods, status codes, headers; stateless | the default for a request that needs an answer now |
| **JSON** | the message format; no schema is required | request and response bodies, event payloads |
| **Problem Details**, RFC 9457 | one JSON shape for every error: `type`, `title`, `status`, `detail`, `instance` | errors, so that every caller has one way to read a failure |
| **OpenAPI** | a machine-readable description of an HTTP API: paths, parameters, schemas, responses | a contract to review before the code exists; generated clients, documentation and contract tests |
| **Messaging**: AMQP, the Kafka protocol; JMS as the Java API | a broker stores a message until a consumer has taken it; the sender does not wait and need not know the receivers | events ("an order was placed") and work that may be done later |
| **gRPC** | remote procedure calls over HTTP/2 with Protocol Buffers | see below |
| **OAuth 2.0** and **OpenID Connect** | how a caller obtains a token without handing its password to every service | authorisation between a client, an authorisation server and the services |
| **JWT** | a signed token that carries claims (who, which scopes, until when); a service can verify it without a call | the access token a service receives in the `Authorization: Bearer …` header |
| **W3C Trace Context** | the `traceparent` header: a standard for carrying a trace id across services | distributed tracing; the standard form of today's correlation id |

**Synchronous or asynchronous** is the first choice, before any product name. A synchronous call (HTTP, gRPC)
couples the two services in time: the caller waits, and fails if the other is down. A message through a broker
does not: the receiver may be down for an hour and nothing is lost, but the sender gets no answer and the
result arrives later. A system needs both. The rule of thumb: ask synchronously when the user is waiting for
the answer; announce asynchronously what others may want to know.

**gRPC in one paragraph.** A service is described in a `.proto` file (messages and methods), and a compiler
generates the client and the server code in many languages. Messages are binary (Protocol Buffers) and travel
over HTTP/2, so calls are compact and fast, the contract is strict and typed, and streaming in both directions
is built in. The price: a request cannot be read or sent with a browser, `curl` or a `.http` file without
extra tools, and every consumer needs generated code. It is a common choice for calls *between* services
inside a system where throughput matters, with REST and JSON kept at the edge for browsers and partners.

**OpenAPI, concretely.** A fragment that describes one route of an inventory API:

```yaml
paths:
  /api/inventory/stock/{sku}:
    get:
      summary: The stock of one SKU
      parameters:
        - name: sku
          in: path
          required: true
          schema: { type: string }
      responses:
        "200":
          description: On hand, reserved and what is left to promise
          content:
            application/json:
              schema: { $ref: "#/components/schemas/StockLevel" }
        "404":
          description: No stock is kept for this SKU
          content:
            application/problem+json:
              schema: { $ref: "#/components/schemas/Problem" }
```

It can be written first and the code checked against it ("contract first"), or generated from the controllers
by a library such as springdoc ("code first"). ShopCentral does neither: its working contract is the set of
request files and tests. That is enough while one team owns both sides of every call, and it stops being
enough the day another team or company calls the API.

### Topology: who calls whom

The **topology** of a system is its services and the calls between them. Draw it before discussing it:

```mermaid
flowchart TD
    shopper(["shopper, Postman, the .http files"])
    order["order-service · 8083<br/>carts, checkout, orders"]
    catalog["catalog-service · 8081<br/>stores, categories, products, variants"]
    inventory["inventory-service · 8084<br/>stock, reservations"]
    pricing["pricing-service · 8082<br/>prices, discount rules, quotes"]

    shopper -->|"HTTP and JSON"| order
    order -->|"1 · GET /api/stores/{key}<br/>GET /api/variants/{sku}"| catalog
    order -->|"2 · POST /api/inventory/reservations<br/>DELETE /api/inventory/reservations/{id}"| inventory
    order -->|"3 · POST /api/pricing/quotes"| pricing

    subgraph mysql["MySQL 8.4: one server, one database per service"]
        catalogdb[("catalog")]
        inventorydb[("inventory")]
        pricingdb[("pricing")]
        ordersdb[("orders")]
    end

    catalog --> catalogdb
    inventory --> inventorydb
    pricing --> pricingdb
    order -->|"4 · one local transaction"| ordersdb
```

| Service | Owns (and nobody else reads or writes it) | Asks | Is asked by |
|---|---|---|---|
| catalog-service | stores, categories, products, variants; the supplier feed | nobody | order-service |
| pricing-service | a price per SKU and currency; the discount rules; quotes | nobody | order-service |
| inventory-service | stock per SKU; reservations | nobody | order-service |
| order-service | carts, orders, the order number, the audit trail of attempts | catalog, inventory, pricing | the shopper |

This shape is a **hub**: three services are leaves that answer and call nobody, and one service orchestrates.
The graph has no cycle and its depth is one. Things to read off a topology:

- **Availability multiplies along a synchronous chain.** Reading the catalogue needs one service. A checkout
  needs four. If each is up 99.5% of the time, a checkout can work 0.995 × 0.995 × 0.995 × 0.995 ≈ 98.0% of
  the time: about seven days a year of failed checkouts from four services that are each down less than two.
- **Latency adds up.** The time of a checkout is the sum of its calls, one after the other.
- **Depth is risk.** A calls B calls C calls D is a chain in which every link adds latency and a way to fail,
  and nobody can say what a request costs. Depth one, as here, is the easy case; keep it as long as you can.
- **Cycles are a design error.** If A needs B and B needs A, neither can be released, started or understood
  alone. They are one service that was cut in the wrong place.
- **Where the process lives.** With **orchestration** one service knows the steps and calls the others; the
  process is readable in one class, and that service changes whenever the process does. With **choreography**
  each service reacts to events of the others and no one holds the whole picture; nothing is coupled to a
  coordinator, and the process can only be seen by following events through several code bases.

Other shapes you will meet: an **API gateway** in front (one entry point that routes to the services; Day 6),
a **backend for frontend** (a gateway per kind of client), and **event-driven** systems in which most
communication goes through a broker (Day 7 adds the first events here).

### Service granularity: where to cut

How big should a service be? There is no number. There are forces, and they pull in opposite directions:

| Split when … | Keep together when … |
|---|---|
| the parts change for different reasons and at a different pace | they always change together |
| the parts have different load: one is read a thousand times for each write to the other | they must be consistent at every moment: one transaction |
| different teams should own them | one team owns both anyway |
| one part has a different need: another database, stricter security, more instances | every use of one needs a call to the other: they would only chat |
| a failure in one must not stop the other | neither means anything without the other |

Applied to ShopCentral:

| Service | Changes when … | Load | Its data must be consistent … |
|---|---|---|---|
| catalog | merchandising adds or describes products; a supplier sends a feed | read heavy | inside one product with its variants |
| pricing | commercial rules change: prices, promotions, discount rules | read heavy | inside one quote |
| inventory | stock moves: a reservation, a release, a delivery | write heavy, contended | inside one reservation with all its lines |
| order | the checkout process changes; an order is placed | write heavy | inside one order with its lines and its cart |

Two tests for a proposed cut:

- **Too coarse?** Catalog and pricing in one service would put a price beside its product, which is
  convenient, and would make every change to a discount rule a release of the product catalogue.
- **Too fine?** A service for variants, separate from products, would split things that are always read
  together and must be consistent together. The sign of a cut that is too fine is **a transaction that wants
  to cross it**, or two services that cannot answer anything without calling each other.

The cut that hurts is the one a *business* transaction has to cross: a checkout needs stock and an order, and
they are in different services for good reasons. That case has a pattern of its own, in §3.

The practical advice is to begin coarser than you think: merging two services is much harder than splitting
one, and a boundary is cheap to draw inside a monolith first. ShopCentral's modules of Day 1 were cut where
its services are now, which is why the split moved folders instead of untangling code.

### Service deployment

A microservice is deployed as **one unit that contains everything it needs to run**, and each service is
deployed on its own schedule.

| Question | The usual answer | In this course |
|---|---|---|
| What is the unit? | an executable JAR with an embedded server, usually inside a container image | an executable JAR with Tomcat inside; no application server to install |
| How many are running? | several instances of each service, behind a load balancer | one process per service on a laptop |
| How does one find another? | a registry, or the platform's DNS | a fixed address per service in configuration; the next session replaces it |
| Where does configuration come from? | outside the unit: environment variables, a config server, the platform's secrets | environment variables with defaults; a config server on Day 5 |
| How does the platform know it is alive? | health endpoints for liveness and readiness | `/actuator/health`, with `liveness` and `readiness` groups |
| Who releases it? | its own pipeline: build, test, deploy this service only | one command that builds four JARs |

Three rules follow from "deployed independently", and each one is a habit to learn:

1. **A service must start, and stay up, when another is down.** No call to another service at start-up; a
   failed call at run time is an error to handle, not a crash.
2. **A service must work with the version of the others that is running now**, not with the one in the same
   commit. A change to an API is therefore made in two releases: first add the new (a field, a route) and
   keep the old; remove the old only when no caller uses it. Read JSON tolerantly, so that a new field on the
   other side is not your outage.
3. **Nothing local is durable.** An instance can be replaced at any moment: no state in memory that must
   survive, no files on its disk that matter. State belongs in the database or the broker.

## 2 · Database scope: a database per service

### The rule, and what it protects

**Each service owns its data, and no other service reads or writes it.** Whoever needs that data asks the
service's API.

The reason is the same as for a private field in a class. If order-service reads the stock table directly,
that table is now part of inventory's contract with the world: no column can be renamed, no table split, no
index dropped without finding every reader first. Two services that share a table are released together and
break together, whatever the diagram says. That shared database is the most common way a "microservices"
system turns out to be one application in several processes, known as a distributed monolith: all the cost of
distribution and none of the independence.

"Database scope" has several levels, from weakest to strongest:

| Level | What separates the services | What it costs |
|---|---|---|
| Shared tables | nothing | nothing now, everything later |
| A set of tables per service, in one schema | a naming convention | nothing; nothing stops a join |
| **A schema (in MySQL: a database) per service, on one server** | names, and optionally a database user per service with rights on its own schema only | very little: one server to run |
| A database server per service | the network, and separate resources | a server to run, patch and back up for each service |

ShopCentral is at the third level: one MySQL server with the databases `catalog`, `pricing`, `orders` and
`inventory`. The boundary is **logical**. One slow query in one database can still slow the server for
everyone, and that is accepted, because the fourth level can be reached later, service by service, without
changing any code: a service only ever knew its own JDBC URL.

A database per service also allows a different *kind* of database per service, a search index for the
catalogue or a document store for customer profiles, called polyglot persistence. It is an option the rule
gives you, not a reason for the rule.

### What may be shared: an identifier, and nothing else

Services still have to talk about the same things. They do it with **identifiers that mean the same
everywhere**: a SKU, an order number, a store key.

```
catalog.variants.sku       'KURTA-M'   the catalogue defines it
pricing.prices.sku         'KURTA-M'   pricing has a price for it
inventory.stock.sku        'KURTA-M'   inventory counts it
orders.order_lines.sku     'KURTA-M'   an order line names it
```

The same text in four databases, and nothing in MySQL connects the four. It is a *business* key: stable,
meaningful and already part of the API. A generated row id must never leave its database; a number like
`variants.id = 17` means something only in the place that generated it.

What is not shared is the **model**. Each service keeps only what it needs to know about a thing, under its
own name: to the catalogue a SKU is a variant of a product with a name and a status; to inventory it is a key
with two counters; to an order line it is a key, a name and a price at one moment. One class called `Product`
used by four services would be the canonical data model of SOA again, with the same result: a change for one
is a release for all.

### What replaces a join

In one database, "the orders with their product names" is a `JOIN`. Across services there are three
replacements, and a system uses all three for different questions:

| Technique | How | Good for | The price |
|---|---|---|---|
| **API composition** | the caller asks one service, then the other, and combines the answers in memory | a few items: one cart, one order | a call per item unless the API offers a batch route; needs both services up |
| **A copy taken at the right moment** | the service stores the fields it needs when the business event happens | data that *should* stay as it was: the name and price on an order line | it is deliberately not updated |
| **A read model fed by events** | a service subscribes to the other's events and keeps its own, query-shaped copy | lists, search and reports across many items | eventual consistency, and a broker to run |

The second row is not a workaround. An order line that stores the product's name as it was when the order was
placed must read the same after the product is renamed; a join would give the wrong answer there.

API composition in code is nothing more than two calls and a loop; what matters is that it lives in the
service that needs the combined view:

```java
// "My wish list, with what is in stock": two services asked, combined by the one that needs the view.
List<WishListEntry> entries = new ArrayList<>();
for (String sku : wishList.skus()) {
    VariantView variant = catalogue.variant(sku);          // GET /api/variants/{sku}
    StockView stock = warehouse.stock(sku);                // GET /api/inventory/stock/{sku}
    entries.add(new WishListEntry(sku, variant.name(), stock.available() > 0));
}
```

For a reporting question over everything ("revenue by category last quarter") none of the three is the
answer: export each service's data to a warehouse built for analysis, and join there.

### What replaces a foreign key

A foreign key gave three things: the referenced row exists, it cannot be deleted while referenced, and the
database enforces both. Across services none of that is available, and the replacements are weaker by nature:

- **Check when it matters, through the API.** The checkout asks the catalogue whether each SKU is known and
  on sale before it reserves anything. Inventory itself does not ask: it can hold stock for a SKU the
  catalogue has never heard of, and that is correct, because goods can arrive before their description.
- **Never delete what others refer to.** A product is withdrawn by a status, not removed by a `DELETE`; an
  order that names a withdrawn SKU stays readable.
- **Expect the dangling reference.** A service that receives a SKU it cannot resolve answers with a clear
  error, and does not assume it cannot happen.

Inside a service, foreign keys stay exactly as useful as they were: an order line still references its order.
The rule is only that **no foreign key leaves the database**.

### How strictly the boundary is enforced

Nothing in MySQL prevents `SELECT … FROM orders.order_lines l JOIN inventory.stock s ON s.sku = l.sku` if the
connected user may read both databases, and MySQL even accepts a foreign key that references a table in
another database on the same server. On a developer's laptop one user for everything is convenient, and it
means the boundary is held by convention only. The usual ladder:

1. **Convention**, checked by a test in the build: no migration of a service names another service's database.
2. **A database user per service** that has rights on its own database and no other. The forbidden query now
   fails with `SELECT command denied`. This is cheap and is the first thing to do in a real system.
3. **A server per service**, when one service's load or data needs it.

Each service also has **its own schema migrations** and its own migration history. A migration belongs to
the service's code, is released with it, and runs when that service starts. There is no shared migration
project: that would be the shared database again, one step removed.

### What is lost and what is gained

| Lost | Gained |
|---|---|
| The join across the boundary | A schema one team can change without asking anyone |
| The foreign key across the boundary | A slow query, a lock or a failed migration is one team's problem |
| The transaction across the boundary (§3) | Each service can choose and tune its own storage |
| One place to look at all the data | A boundary that code cannot quietly cross |

## 3 · A business transaction across services

### Why there is no transaction over two databases

A database transaction is **atomic**: every statement in it takes effect, or none does. That guarantee comes
from one database and one connection. A checkout that reserves stock in `inventory` and stores an order in
`orders` writes through two services, two connections and two databases; no `@Transactional` reaches from one
process into another.

There is a protocol that does: **two-phase commit (2PC)**, in Java through XA and JTA. A coordinator asks
every participant to *prepare* (do the work, keep the locks, promise to be able to commit), and when all have
agreed tells them to *commit*. Microservices avoid it for practical reasons:

- All participants hold their locks until the coordinator has spoken; one slow service holds rows in every
  other. Availability multiplies again, this time with locks held.
- If the coordinator fails between the phases, the participants are stuck "in doubt" and must wait.
- Every participant must support it. HTTP APIs do not, and neither do most brokers and many databases.
- It couples the services in exactly the way the architecture set out to remove.

So the guarantee changes. Across services a business transaction is **eventually consistent**: every step is
a local transaction that commits at once, and for a moment the system is in a state that is not final: stock
is held for an order that does not exist yet. The design has to make sure that moment ends, either with all
the steps done or with the completed ones undone.

### The saga: steps and compensations

A **saga** is a business transaction built from local transactions. Every step that changes something has a
**compensation**: another local transaction that undoes its effect *in business terms*. When step *n* fails,
the compensations of the steps before it are run, newest first.

A compensation is not a rollback. A rollback makes it as if nothing had happened; a compensation is a second
thing that happens. A payment is not un-captured, it is refunded, and both appear on the statement. In
between, other requests can see the intermediate state.

| Kind of step | Example in a shop | Its compensation |
|---|---|---|
| Reads only | check that the products exist and are on sale | nothing to undo |
| Changes something, can be undone | reserve stock; capture a payment | release the reservation; refund the payment |
| The **pivot**: after it, the saga will complete | store the order | none: from here on there are only steps that must succeed |
| Must succeed, so it is retried until it does | send the confirmation; tell the warehouse | none |

A saga is coordinated in one of the two ways of §1. **Orchestrated:** one class holds the steps and calls each
service; the logic is in one place and so is the dependency. **Choreographed:** each service reacts to the
previous one's event and emits its own; nothing is central, and the flow has to be reconstructed from events.
An orchestrated saga in plain Java is a method with a `try`:

```java
// Booking a delivery slot for an order that pays on delivery. Two steps change something elsewhere.
Slot slot = calendar.hold(orderNumber, wantedDay);            // step 1, compensation: calendar.free(slot)
try {
    Courier courier = couriers.assign(orderNumber, slot);     // step 2, compensation: couriers.unassign(...)
    try {
        deliveries.store(orderNumber, slot, courier);         // the pivot: our own local transaction
    } catch (RuntimeException failure) {
        couriers.unassign(courier.id());                      // newest first
        throw failure;
    }
} catch (RuntimeException failure) {
    calendar.free(slot.id());
    throw failure;
}
```

With more than two or three compensations that nesting becomes unreadable, and a saga library, a workflow
engine or a routing slip (Day 8, in Camel) keeps the list of what was done and walks it backwards.

### Choosing the order of the steps

The order of a saga's steps is a design decision, and three rules decide most of it:

1. **Reads that can refuse come first.** A checkout that fails because a product is not on sale should fail
   before anything was changed anywhere: nothing to compensate, nothing to explain.
2. **A step with an effect elsewhere comes as late as it can, and before the pivot.** The reservation must
   exist before the order is stored, because an order for stock that could not be held is worse than a failed
   checkout. But every step after it is a step whose failure needs a compensation.
3. **What cannot be undone goes last**, after the pivot: an e-mail that was sent cannot be unsent.

Applied to a checkout in ShopCentral:

| Step | Service | Effect | If it fails | To undo it |
|---|---|---|---|---|
| 1 | catalog | none: reads | stop; nothing has happened | nothing |
| 2 | inventory | stock is reserved, in inventory's own local transaction | stop; inventory rolled itself back | release the reservation |
| 3 | pricing | none: computes a quote | **compensate step 2**, then fail | nothing |
| 4 | order | order and closed cart stored, in one local transaction | the database rolls back; **compensate step 2** | (the pivot) |

Step 3 only computes, so why is it not before the reservation? It could be, and then no failure would ever
need a compensation, until the day a fifth step is added. The order above is the general case made visible:
something was written in another service, a later step failed, and the first write has to be taken back.

### When the compensation fails, and why repeating must be safe

A compensation is a remote call, and remote calls fail. Three things keep a saga honest:

- **A failed compensation must not be silent.** The reservation that could not be released is stock that
  nobody can sell. Record it where a person or a job will find it (an error in the log, a row in an audit
  table, an alert), with the identifier needed to finish the job by hand.
- **Operations must be idempotent**, which means that doing them twice has the same effect as doing them
  once. If the answer to "reserve" is lost on the way back, the caller does not know whether stock is held.
  It can only ask again, and asking again must not reserve twice. The usual means is a **reference chosen by
  the caller**: the service remembers which references it has seen and answers the earlier result. Releasing
  must be repeatable for the same reason.
- **A sweep finds what everything else missed.** If the orchestrating service dies between two steps, nobody
  is left to compensate. A scheduled job that looks for reservations older than a few minutes that belong to
  no order is the classic repair.

The saga also only compensates what it *knows* it did. A request that timed out is in neither list; timeouts,
retries and idempotency keys are tomorrow's subject.

### Injecting a failure

A compensation that has never run does not work. The failing path of a saga has to be exercised on purpose,
because in normal operation it runs perhaps once a month, at the worst moment. The means, from cheap to real:

- a **switch in the code** that makes a named step fail for one request (a header honoured only while a
  configuration property allows it): one request shows the whole path, with no restart;
- a **stub** in a test that answers a `500` or drops the connection for one of the services;
- **stopping a real service**, or a tool that injects latency and errors into the network between them.

A switch of the first kind is a teaching and testing aid. It is off by default and must stay off in
production: a header that makes a checkout fail is a present for anyone who finds it.

## 4 · Correlation ids across calls and logs

### One request, four log files

In a monolith, one request is handled by one thread in one process, and the thread name is enough to find its
lines in the one log. After the split, a checkout writes lines in four files, in four processes, each of
which handles many requests at the same moment. Without something that ties the lines together, "why did the
checkout of 10:14 fail?" has no answer but timestamps and guessing.

A **correlation id** is one identifier for a request *and everything it causes*. It has three jobs, and all
three are needed:

| Job | Where | What happens |
|---|---|---|
| **Accept or create** | at the edge of every service, in a filter | take the id from the incoming header if there is a usable one; otherwise generate one; answer with it |
| **Log** | in the logging configuration | every line written while the request is handled carries the id |
| **Pass on** | in every outgoing HTTP call and message | the id is set as a header, so the next service's filter finds it |

A service that does the first two but not the third has a *request* id: good inside that service, and a
different one in every service the request passes through. The third job makes it a correlation id.

The header has no single standard name: `X-Request-Id` and `X-Correlation-Id` are both common conventions.
Choose one for the whole system. Never trust the incoming value blindly: accept a limited length and
character set, since it is written to logs and sent on to other services.

### The logging context: MDC

Loggers are called from everywhere, and passing an id through every method signature is not an option. SLF4J
offers the **Mapped Diagnostic Context (MDC)**: a small map of text values that belongs to the current
thread. A filter puts the id in at the start of a request and removes it at the end; the log pattern prints
it; code in between knows nothing about it.

```java
MDC.put("requestId", id);                 // a servlet filter, before the request is handled
try {
    chain.doFilter(request, response);
} finally {
    MDC.remove("requestId");              // threads are pooled: what is not removed leaks into the next request
}
```

```yaml
logging:
  pattern:
    correlation: "[%X{requestId:-}] "     # %X{key} prints an MDC value; ":-" means empty when absent
```

**The MDC belongs to a thread, and that is its limit.** A servlet request is handled on one thread from
filter to response, so everything called directly sees the id. Work handed to another thread does not: an
`@Async` method, a `CompletableFuture.supplyAsync`, a scheduled job, a message listener. There the id has to
be carried over deliberately:

```java
Map<String, String> context = MDC.getCopyOfContextMap();          // on the request's thread
executor.submit(() -> {
    if (context != null) {
        MDC.setContextMap(context);                               // on the worker's thread
    }
    try {
        sendTheReminder();
    } finally {
        MDC.clear();
    }
});
```

Spring's `TaskDecorator` does this once for a whole executor. For messages the id travels as a message
header, and the listener puts it into the MDC as a filter would.

### Passing the id on, in one place

The fragile way to pass the id on is to add a header in every client method. The first client somebody
forgets is the hole in every trace. The robust way is to put it where every outgoing call passes through:

- An HTTP client has **interceptors**: code that sees each request before it is sent and may add a header.
- Spring Boot applies **customizers** to the client builders it hands out. A customizer that adds the
  interceptor reaches every client built from those builders, whichever style the client is written in.
- Packaged as auto-configuration in a shared library, every service gets it by having the library on its
  class path, and a new service cannot forget it.

The limit is worth knowing: only clients built from the builders the framework provides are reached. A
client created by hand with a static factory method gets nothing.

Put together, a request that crosses services reads like this in the logs, one id on every line:

```
order-service      [trace-7f3a] checkout … step 1/4 catalog: …
catalog-service    [trace-7f3a] GET /api/variants/KURTA-M -> 200 (12 ms)
inventory-service  [trace-7f3a] Reserved 52e8… for 9f97…
order-service      [trace-7f3a] POST /api/orders -> 201 (184 ms)
```

A good id travels in the error answer too: a problem document that carries the request id lets a caller
quote one value in a support ticket, and that value finds every line in every service.

### From a correlation id to distributed tracing

A correlation id answers "which lines belong together". It does not say how long each hop took or which call
caused which. **Distributed tracing** adds that: every request gets a **trace id**, every unit of work in it
a **span** with a start, a duration and a parent span, and the spans are sent to a collector that draws the
request as a timeline. The header is standardised as W3C Trace Context:

```
traceparent: 00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01
             version - trace id (32 hex digits) - parent span id (16) - flags
```

OpenTelemetry is the common instrumentation, and in Spring Boot it arrives through Micrometer Tracing, which
also puts `traceId` and `spanId` into the MDC. The mechanism is the same three jobs: accept or create, log,
pass on. A correlation id built by hand is the minimum every system should have; tracing is what to move to
when "where did the time go?" becomes a daily question.

## Advantages, disadvantages and primary benefits of microservices

### The primary benefits

The primary benefit is **independent change**, in three forms:

1. **Independent deployment.** A change to pricing is built, tested and released as pricing. The others are
   not rebuilt, retested or restarted. This is the benefit the others depend on, and the one to measure: if
   your services are always released together, you do not have it.
2. **Independent scaling.** The catalogue is read a thousand times for every order; it can run ten instances
   while inventory runs two. Each service is sized, and paid for, according to its own load.
3. **Fault isolation.** A memory leak in pricing takes pricing down. The catalogue is still browsable, and a
   well-built checkout says "try again in a moment" instead of the whole shop showing an error page.

From these follow the organisational ones: small teams that own a service end to end and decide for
themselves, a code base one person can hold in their head, and the freedom to choose a different database or
language where a service needs it.

### Advantages and disadvantages side by side

| Advantages | Disadvantages |
|---|---|
| Each service is released, scaled and restarted alone | Many processes to build, deploy, configure, monitor and secure |
| A failure can be contained in one service | A request now fails if *any* service on its path fails; partial failure is the normal case |
| A boundary the compiler could not enforce is enforced by the network | A method call became a network call: slower, can time out, may arrive twice |
| A schema belongs to one team | No join, no foreign key and no transaction across services; eventual consistency |
| Small code bases; a new colleague is productive in one service quickly | Understanding the *system* is harder: no single place shows the flow |
| Teams work and decide in parallel | Shared rules need a shared library and discipline about what goes into it |
| A service can use the technology that fits it | Every extra technology is one more thing to operate and to hire for |
| Easier to replace: a service can be rewritten in weeks | Testing end to end needs several services running, or good stand-ins and contract tests |
| | Debugging needs correlation ids, central logs and tracing before the first incident |
| | Versioning: every API change must work with old callers for a while |

Compared with the single application ShopCentral was on Day 3, in this system's own terms:

| Gained | Paid |
|---|---|
| Each part can be released, scaled and restarted alone | Four processes, four logs, four health checks to run and watch |
| A fault in pricing no longer takes the catalogue down | A checkout fails if any of four is down, and can fail half way |
| A schema belongs to one service | No join, no foreign key, no transaction across services |
| The module boundaries are now enforced by the network | A method call became an HTTP call: slower, and it can time out |

### When not to, and how to begin

Microservices are a way to let *many teams* change *one system* without waiting for each other. They are paid
for in operations. They are the wrong choice when:

- one team builds the system: the coordination problem they solve does not exist yet;
- the domain is not understood: boundaries drawn too early are wrong, and a wrong boundary between services
  is far more expensive to move than one between modules;
- there is no automation for build, deployment and monitoring: ten services deployed by hand are worse than
  one;
- the parts must be strongly consistent with each other at all times.

The path that works is the one this course took: a monolith with real module boundaries first (a *modular
monolith*), and a service split off when there is a reason that can be named: a different release pace, a
different load, a different team. The order of work, **boundaries first, processes later**, is the lesson
that transfers to any system.

## Interview questions

1. **What is the difference between SOA and microservices?**
   Both cut a system into services with contracts. Classic SOA aimed at reuse across an enterprise, with an
   ESB that routed, transformed and orchestrated, SOAP and WS-\* contracts, and often a shared database or
   canonical model. Microservices cut one application into independently deployable services that own their
   data and talk over plain protocols, with the logic in the services and not in the pipes.

2. **What does "smart endpoints, dumb pipes" mean?**
   The network between services only carries messages. Routing decisions, transformation and business
   process live in the services. It is the opposite of an ESB that holds the process.

3. **What makes a service a microservice, if not its size?**
   One business capability, its own data, independent deployment, one owning team. Lines of code are
   irrelevant.

4. **Why a database per service?**
   A shared table is a hidden contract: nobody can change it without coordinating every reader, so the
   services are released together and are a distributed monolith. With its own database a service can change
   its schema freely, and others depend only on its API.

5. **Two services need the same data. How do they get it without a join?**
   API composition for a few items; a copy stored at the moment of the business event when the data should
   stay as it was (name and price on an order line); a read model fed by events for lists and search. A
   warehouse for reports.

6. **What may services share?**
   Business identifiers (a SKU, an order number) and the wire format. Not tables, not a domain model, not
   generated ids.

7. **Why not use a distributed transaction (2PC) across services?**
   Locks are held in every participant until the slowest has answered, a failed coordinator leaves
   participants in doubt, HTTP APIs and many stores do not support it, and it couples the services at run
   time.

8. **What is a saga? What is a compensation?**
   A business transaction as a sequence of local transactions. Each changing step has a compensation, a
   further local transaction that undoes it in business terms, run when a later step fails. A compensation
   is not a rollback: both the step and its undo happened and were visible.

9. **Orchestration or choreography?**
   Orchestration: one service knows the steps and calls the others; easy to read and test, and that service
   depends on all of them. Choreography: services react to each other's events; no central dependency, and
   the flow is visible only across several code bases. Small, critical flows are usually orchestrated.

10. **What does idempotent mean, and why does a distributed system need it?**
    Repeating the operation has the same effect as doing it once. A caller whose request timed out cannot
    know whether it was executed and can only retry; the retry must not reserve, charge or send twice.

11. **How do you choose the order of the steps in a saga?**
    Reads that can refuse first; steps with effects elsewhere as late as possible but before the pivot; the
    local write as the pivot; what cannot be undone last.

12. **What is a correlation id, and how does it get from one service to the next?**
    One identifier for a request and everything it causes. A filter accepts or generates it and puts it into
    the logging context (MDC), the log pattern prints it, and an interceptor on the HTTP client sets it as a
    header on every outgoing call.

13. **Why can the id disappear from the log lines of an `@Async` method?**
    The MDC is per thread. Work that runs on another thread starts with an empty context unless the context
    is copied over, for example with a `TaskDecorator`.

14. **How does availability behave along a chain of synchronous calls?**
    It multiplies: four services at 99.5% give about 98%. That is why timeouts, retries, circuit breakers
    and asynchronous messaging exist.

15. **REST or gRPC or messaging between services?**
    REST with JSON as the default for request and response, especially at the edge. gRPC between services
    when throughput and a strict typed contract matter. Messaging for events and for work that need not be
    done while the caller waits.

16. **Name the primary benefits of microservices, and their main cost.**
    Independent deployment, independent scaling and fault isolation. The cost is operational and conceptual:
    a distributed system with partial failure, eventual consistency and many more moving parts.

17. **When would you advise against microservices?**
    One team, an unclear domain, no deployment automation, or a need for strong consistency across the
    parts. Start with a modular monolith and split off a service when there is a reason that can be named.

18. **What is a distributed monolith?**
    Services that cannot be released independently: they share a database, a domain library or a release
    train. It has the costs of both styles.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

ShopCentral as four services, with its architecture written down and a checkout that crosses all four.

- `docs/architecture.md`: the service map, the topology, the granularity, the database scope, the checkout as
  a business transaction, the deployment view, and SOA compared with microservices, each applied to this
  system and each backed by a file you can point at.
- `inventory-service` on port 8084 with its own database, `inventory`: stock per SKU, and reservations that
  hold stock and give it back. Its tables are created by its own migrations, and no foreign key leaves its
  database.
- A checkout in four steps, catalog, inventory, pricing, order. When step three or four fails, the
  reservation of step two is released by a compensation, and the audit trail says so.
- One request id on every outgoing call and every log line: one `grep` finds a checkout in four log files.

Not today: timeouts and retries around these calls (Day 5), a registry instead of fixed addresses (the next
session), a gateway in front (Day 6), events instead of some of the calls (Day 7).

## Feature brief

**As** the team that runs ShopCentral, **we want** stock to be reserved when an order is placed, by a service
that owns stock and nothing else, **so that** we stop selling what we do not have, a failed checkout leaves
no stock held, and one identifier leads us through the logs of every service a checkout touched.

Acceptance criteria:

1. `./mvnw verify` is green with **17 tests in the starter module, 108 in catalog-service, 24 in
   pricing-service, 12 in inventory-service and 49 in order-service, none skipped**.
2. `docs/architecture.md` has no `?` left, and for every table a colleague can name the file that proves a
   row of their choice.
3. The `inventory` database holds `stock`, `reservations`, `reservation_lines` and Flyway's history table,
   and nothing else. No foreign key in any of the four databases points into another database.
4. A reservation holds all of its lines or none; reserving twice under one reference reserves once; releasing
   twice releases once.
5. A checkout that succeeds logs four steps in the order catalog, inventory, pricing, order, and the order
   remembers the id of its reservation.
6. `POST /api/orders` with the header `X-Fail-At-Step: 3` answers `502`, stores no order, leaves the
   `reserved` count of every SKU where it was, and adds a `COMPENSATED` entry to the audit trail.
7. A checkout sent with `X-Request-Id: checkout-42` leaves lines with `[checkout-42]` in the logs of all
   four services, and no client class in any service names the header.

How you work: a copy of the starter (or a branch), Lab 1 in pairs, a green build after every lab, a commit
after every lab if you use Git.

## Before the session

**Stop the previous session's system first.** Run `./stop.sh` (Windows: `.\stop.cmd`) in the folder of the
session you worked in last. Its processes keep their ports otherwise, and the run script would report today's
services as up because the old ones answer its health check, while today's have failed with `Port … was
already in use`.

Do this part before 09:00; the first build takes a few minutes.

**You need** JDK 17 or newer, your IDE, and a running Docker engine with the `mysql:8.4` image, as installed
with the course's [set-up guide](../../SETUP.md).

**Stop yesterday's services** if they are still running: `./stop.sh` (Windows: `.\stop.cmd`) in yesterday's
folder, or Ctrl+C in each of its terminals. Leave MySQL running.

**Open the starter.** Copy this session's `starter/` folder to a place of your own, inside your home
directory (Colima and Rancher Desktop share only that with containers), and open the copy in your IDE as a
Maven project. It has six modules: yesterday's five and `inventory-service`. The starter is yesterday,
finished, plus some code that is not today's lesson.

**Start MySQL**, in the folder that holds `compose.yaml`:

```
docker compose up -d --wait
docker compose ps
```

```
NAME           IMAGE       …   STATUS                    PORTS
sbmc-mysql-1   mysql:8.4   …   Up 10 seconds (healthy)   127.0.0.1:3306->3306/tcp
```

The data of the earlier days is kept in a volume and is used as it is. The `inventory` database has existed,
empty, since Day 1; it gets its tables in Lab 2.

**The commands of the session.**

| | macOS, Linux | Windows (PowerShell) |
|---|---|---|
| Build and test everything | `./mvnw verify` | `.\mvnw.cmd verify` |
| Build and test one service and what it needs | `./mvnw verify -pl inventory-service -am` | `.\mvnw.cmd verify -pl inventory-service -am` |
| Start everything | `./run.sh` | `.\run.cmd` |
| Stop the services | `./stop.sh` | `.\stop.cmd` |
| Rebuild and start again | `./stop.sh`, then `./run.sh --build` | `.\stop.cmd`, then `.\run.cmd --build` |
| Find a text in all logs | `grep checkout-42 logs/*.log` | `findstr checkout-42 logs\*.log` |
| Look into a database | `docker compose exec mysql mysql -ushopcentral -pshopcentral -e "show tables in inventory"` | the same |

`-pl inventory-service -am` builds that service **and the modules it needs**; `-pl` alone fails, because the
other modules are never installed into your local Maven repository. Running a test class from the IDE is
equivalent and quicker. The `mysql` command prints a warning about the password on the command line before
every answer; the guide leaves it out.

**Run the first build.** The tests start their own MySQL containers and their own stand-ins for other
services; they need Docker and nothing else running.

```
./mvnw verify                                   (Windows: .\mvnw.cmd verify)
```

Expected, after two to four minutes the first time and about a minute and a half after that:

```
[INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 4
[INFO] Tests run: 108, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 12
[INFO] Tests run: 49, Failures: 0, Errors: 0, Skipped: 13
[INFO] BUILD SUCCESS
```

The five lines are the starter module, catalog-service, pricing-service, inventory-service and order-service.
The 29 skipped tests are today's work: five test classes carry `@Disabled("enable in Lab N")`. The log of
catalog-service's tests contains one `ERROR … Unexpected failure` with a stack trace; a test provokes it on
purpose.

**Start the services.** There are two ways, as yesterday; pick one and stay with it.

*With the scripts.* `run.sh` and `run.cmd` start MySQL, start the JARs in the background and wait until each
answers its health endpoint. Logs are in `logs/`, one file per service.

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

Three services: the script does not know inventory-service yet. Adding it is a step of Lab 2. After a change
to the code: stop first, then `--build`. A JAR that is running cannot be replaced on Windows.

*By hand, one terminal per service.* Build the JARs once, then start one service per terminal. The extra
argument writes the log to a file as well as to the window, so that the `grep` of Lab 4 has files to search:

```
./mvnw -q package -DskipTests                               (Windows: .\mvnw.cmd -q package -DskipTests)

terminal 1:   java -jar catalog-service/target/catalog-service.jar --logging.file.name=logs/catalog-service.log
terminal 2:   java -jar pricing-service/target/pricing-service.jar --logging.file.name=logs/pricing-service.log
terminal 3:   java -jar order-service/target/order-service.jar --logging.file.name=logs/order-service.log
terminal 4:   kept free for inventory-service, from Lab 2
```

By hand, "stop" in this guide means Ctrl+C in the terminals of the services that changed, and "rebuild" is
the `./mvnw -q package -DskipTests` line again.

**See where you start.** Place an order with a request id of your own, with `curl`, with Postman (folder
*order-service*, add the header) or by adding the header line to the first request of
`order-service/http/orders.http`:

```
POST http://localhost:8083/api/orders
Content-Type: application/json
X-Request-Id: before-1

{"storeKey": "in", "email": "asha@example.com",
 "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}
```

```
HTTP/1.1 201
X-Request-Id: before-1
Location: /api/orders/SC-1001

{"orderNumber":"SC-1001", … "total":{"currencyCode":"INR","centAmount":789412},"status":"PLACED", … ,"reservationId":null}
```

Your order number is higher if the `orders` database has orders from yesterday. Now find the request in the
logs:

```
grep before-1 logs/*.log                        (Windows: findstr before-1 logs\*.log)
```

```
logs/order-service.log:… [order-service] [io-8083-exec-2] [before-1] c.s.o.checkout.application.CheckoutFlow  : checkout f419ce70-… step 1/4 catalog: store in and 2 SKU(s) are known and on sale
logs/order-service.log:… [order-service] [io-8083-exec-2] [before-1] c.s.o.checkout.application.CheckoutFlow  : checkout f419ce70-… step 3/4 pricing: 789412 INR to pay
logs/order-service.log:… [order-service] [io-8083-exec-2] [before-1] c.s.o.checkout.application.CheckoutFlow  : checkout f419ce70-… step 4/4 order: SC-1001 is stored
logs/order-service.log:… [order-service] [io-8083-exec-2] [before-1] order-events                             : OrderPlaced orderNumber=SC-1001 store=in email=asha@example.com total=789412 INR
logs/order-service.log:… [order-service] [io-8083-exec-2] [before-1] http.requests                            : POST /api/orders -> 201 (1079 ms)
```

Two things are missing, and they are today's code. There is no step 2: the order was stored and nobody asked
whether three kurtas exist (`"reservationId":null`). And the id is in one file only: catalog-service and
pricing-service answered four requests for this order and logged each under an id of their own. Look at the
last lines of `logs/catalog-service.log`:

```
… [catalog-service] [io-8081-exec-2] [31bea29c-f07e-4d33-a48c-ae534a61f42c] http.requests : GET /api/stores/in -> 200 (111 ms)
… [catalog-service] [io-8081-exec-3] [e5ffa20d-9346-4de8-b964-102dd6331099] http.requests : GET /api/variants/KURTA-M -> 200 (55 ms)
… [catalog-service] [io-8081-exec-4] [1e0ac24f-4647-4b58-ae70-ae5d6575ac5c] http.requests : GET /api/variants/SPEAKER-BLK -> 200 (21 ms)
```

Leave the services running for Lab 1.

**Ports.** Every port can be set from the environment, and the tests are not affected by any of it.

| Variable | Default | Read by |
|---|---|---|
| `MYSQL_PORT` | 3306 | `compose.yaml` (the port published on your machine) and all four services |
| `CATALOG_PORT` | 8081 | catalog-service, and order-service to find it |
| `PRICING_PORT` | 8082 | pricing-service, and order-service to find it |
| `ORDER_PORT` | 8083 | order-service |
| `INVENTORY_PORT` | 8084 | inventory-service, and order-service to find it |
| `SHOPCENTRAL_CLIENTS_CATALOG_BASEURL`, `…_PRICING_BASEURL`, `…_INVENTORY_BASEURL` | `http://localhost:` and the port above | order-service, when another service is on another machine |
| `MYSQL_HOST`, `MYSQL_USER`, `MYSQL_PASSWORD` | `localhost`, `shopcentral`, `shopcentral` | the services; the last two also `compose.yaml` |

```
macOS, Linux:    MYSQL_PORT=13306 CATALOG_PORT=18081 PRICING_PORT=18082 ORDER_PORT=18083 INVENTORY_PORT=18084 ./run.sh

PowerShell:      $env:MYSQL_PORT=13306; $env:CATALOG_PORT=18081; $env:PRICING_PORT=18082
                 $env:ORDER_PORT=18083; $env:INVENTORY_PORT=18084
                 .\run.cmd
```

By hand, set the same variables in **each** terminal before `java -jar`, and in the terminal that runs
`docker compose`. With other ports, change the `@host` and `@inventory` lines at the top of the files in the
`http/` folders and the four `…Url` variables of the Postman environment.

**What is already there.** So that the labs stay on today's subject, the starter has:

- `docs/architecture.md` as a template with the first rows filled in.
- `inventory-service` as a module: its POM, `application.yml`, the whole `stock` feature (domain, repository,
  controller), the reservation's domain types, entities, repository and controller, the seed migration, and
  the first two tables of the schema migration. Its request file and its Postman folder are there too.
- In order-service: the port `Inventory` with its record `StockReservation`, the declarative client
  `InventoryHttpApi` and its adapter `HttpExchangeInventory` (a third client of the kind you wrote yesterday),
  `shopcentral.clients.inventory` in the configuration, the `reservationId` of an order through the record,
  the entity and a `V2` migration, and `CheckoutFlow` with three of its four steps: yesterday's
  `OrderService.prepare` and `complete`, moved into a class of their own. The failure switch
  (`CheckoutFaults`, `HeaderCheckoutFaults`) is complete.
- In `shopcentral-starter`: the request filter writes one `http.requests` line per answered request; that is
  where the lines of catalog-service above come from.

**Finding your way.** The starter has `TODO(lab-x.y)` comments, x the lab and y the step. IntelliJ IDEA lists
them under *View → Tool Windows → TODO*; in VS Code search for `TODO(lab-`. A step without a TODO has no
marker: steps are numbered as in this guide, so a lab's markers can skip a number.

**For the trainer: the clock.** Lab minutes include the few minutes of teaching from the study notes that
open each lab.

| Time | Block |
|---|---|
| 09:10 | Opening: three services on one laptop, the two things missing from the log, the feature brief (5) |
| 09:15 | Lab 1 (25): §1 taught from the diagram and the two comparison tables (8), the template in pairs (12), the group discussion (5) |
| 09:40 | Lab 2 (20) |
| 10:00 | Lab 3, first part: study notes §3 taught, `CheckoutFlow` read together, nothing typed (10) |
| 10:10 | **Break.** Labs 1 and 2 are finished, the build is green, four services are running |
| 10:25 | Lab 3, second part: the steps and Verify (20) |
| 10:45 | Lab 4 (20) |
| 11:05 | The topic without a lab: advantages, disadvantages and primary benefits; section 8 of `docs/architecture.md` (5) |
| 11:10 | Ship it and wrap-up (15) |
| 11:25 | Break |

The break comes 60 minutes into the session, after the teaching part of Lab 3 and before its first step, so
nobody leaves with a half-edited class. Study notes §1 is longer than eight minutes of teaching: teach the
diagram, the SOA comparison and the web-service concepts table, and leave protocols, granularity and
deployment as reading, since the template makes the pairs apply them. If the room is behind at 10:00, finish
Lab 2 before the break and teach §3 after it; the minutes come from the wrap-up.

## Lab 1 · Architecture, not code: SOA and microservices, how microservices implement web-service concepts, protocols and standards, topology, granularity, database scope and deployment, drawn for ShopCentral (25 min)

### Problem

Yesterday one application became three services, in one afternoon, by moving folders. Nobody in the room has
yet said *why* the cuts are where they are, who owns which table, what happens to a checkout when one of the
services is down, or whether this is "SOA" or "microservices" and what the difference would be. A fourth
service arrives today. Before any of its code is written, the system gets what every system should have and
few do: two pages that say what it is, drawn from the code and checkable against it.

### Concept

A service is a process that owns data and is used only through a contract. Microservices are SOA with less
shared: no bus, no canonical model, no shared database, one deployable unit per service. Topology,
granularity, database scope and deployment are four questions to ask of any such system. Recap in
[Study notes §1 · Architecture: SOA, microservices, and the system drawn](#1--architecture-soa-microservices-and-the-system-drawn).

### Steps

Work in pairs: one reads the code, one writes. Twelve minutes for steps 1 to 5, five for step 6. Every `?`
in the template is a cell to fill; one line per cell is enough, and "I do not know" with the name of the
file you would look in is a good answer.

1. **Open `docs/architecture.md`.** Read the first paragraph and the list of places to look. Sections 5 and 8
   are for later today; leave them.

2. **Section 1, the service map.** Fill the three rows of the table. The ports are in each service's
   `src/main/resources/application.yml`; "asks" is answered by the packages of order-service that end in
   `infrastructure` and hold a client (`order/catalog/infrastructure`, `order/pricing/infrastructure`,
   `order/inventory/infrastructure`), and by the absence of such packages in the other three. Then complete
   the drawing, on paper or in the Mermaid block: an arrow for each kind of call with its method and path,
   and each service joined to its database.

3. **Section 2, topology.** Four one-line answers. For the third, multiply.

4. **Sections 3 and 4, granularity and database scope.** For the granularity table, ask of each service
   "who would ask for a change here, and how often?". For the database table, open the `db/migration` folder
   of each service and `docker/mysql/01-databases.sql`, and look at what an order line stores about a product
   (`order-service/src/main/resources/db/migration/V1__orders_schema.sql`).

5. **Sections 6 and 7, deployment and the comparison.** The left columns are given. For "in the course" look
   at `run.sh` or `run.cmd` and at `shopcentral.clients` in order-service's `application.yml`; for "in
   production" say what would have to be different. In section 7 the column "Here" wants what ShopCentral
   does and where you saw it.

6. **The group discussion, five minutes.** The trainer asks three pairs to defend one answer each:
   - *The cut.* Catalog and pricing are separate services, though a price belongs to a SKU. What would make
     you merge them? What would make you split inventory further?
   - *The data.* An order line stores the product's name. Is that duplication to clean up?
   - *The label.* order-service orchestrates the checkout. Is ShopCentral a small SOA with order-service as
     its bus?

   There is no single right wording. The reference answer is in [Ship it](#ship-it); compare after the
   discussion, not before.

### Verify

An architecture document is verified by checking its claims against the system. Three of yours, checked
against what is running:

1. **"Each service has its own database."** One server, and a database per service:

   ```
   docker compose exec mysql mysql -ushopcentral -pshopcentral -e "show databases"
   ```

   ```
   Database
   catalog
   information_schema
   inventory
   notification
   orders
   performance_schema
   pricing
   ```

   and each service says which one it is connected to:

   ```
   GET http://localhost:8083/actuator/health/serviceDatabase
   ```

   ```
   {"details":{"product":"MySQL","version":"8.4.13","database":"orders","expectedDatabase":"orders","schemaVersion":"2","visibleDatabases":["catalog","inventory","notification","orders","pricing"]},"status":"UP"}
   ```

   Read `visibleDatabases` again: order-service *could* read all five. That is your answer to the third
   question of section 4.

2. **"Only order-service calls other services, at fixed addresses."**

   ```
   grep -n "base-url" order-service/src/main/resources/application.yml
   ```

   ```
   59:      base-url: http://localhost:${CATALOG_PORT:8081}
   61:      base-url: http://localhost:${PRICING_PORT:8082}
   63:      base-url: http://localhost:${INVENTORY_PORT:8084}
   ```

   On Windows: `findstr /n "base-url" order-service\src\main\resources\application.yml`. The same search in
   the other three services finds nothing.

3. **"The catalogue answers without the others."** Stop order-service and pricing-service (close their
   windows or terminals; with the scripts on macOS or Linux, `kill $(cat .run/order-service.pid)
   $(cat .run/pricing-service.pid)`), then:

   ```
   GET http://localhost:8081/api/products/cotton-kurta
   ```

   `200`, with the kurta. The leaf of a hub does not notice that the hub is gone. Start the two again
   (`./run.sh`, `.\run.cmd`; the script leaves alone what is still running).

Then exchange documents with the pair next to you and ask for the proof of one row.

### Watch out

- **Drawing the system you wish you had.** The document describes what is in the repository today. The
  gateway, the registry and the broker are not there; a sentence "to come" is enough.
- **A box per class.** `CheckoutFlow` is not a service and neither is a repository. One box per process.
- **"Microservices" as a compliment.** The label is earned by independent deployment and private data. Four
  JARs built by one command from one repository and released together are, strictly, not there yet; say so
  in section 6.
- **Arrows without labels.** "order calls catalog" hides the two things a reader needs: which requests, and
  whether the caller waits.
- A drawing in Mermaid renders on GitHub and in most IDE previews. If yours shows the source instead, the
  drawing on paper is the deliverable; photograph it.

### Challenge

Add a fifth row to the service map for a service that does not exist yet: `notification-service`, which
sends the order confirmation. Decide what it owns, who asks it, and above all *how*: does order-service call
it and wait, or announce that an order was placed and let it listen? Write the consequence of each choice
for a checkout when the mail provider is down for ten minutes.

### In the real world

- This kind of document is often kept as "architecture decision records": one short file per decision
  (context, decision, consequences), in the repository beside the code, reviewed in a pull request.
- The C4 model names the drawing you made: a *container diagram*, one box per deployable unit. One level up
  is the system among its users and neighbours; one level down, the components inside one service.
- Teams that skip this step find their boundaries in production: the first incident shows who calls whom.
- A diagram that is generated from the running system (from the registry, from traces) cannot go stale. The
  hand-drawn one is still worth making once, because drawing it is how the questions get asked.

## Lab 2 · A database per service: the inventory service joins, and no table is shared (20 min)

### Problem

ShopCentral stores orders for goods it never counted. Stock has to live somewhere, and the tempting place is
a `stock` table next to `variants` in the `catalog` database, with a foreign key to the SKU: one join away
from everything. That would give the catalogue, which is read all day and changes when merchandising says
so, the busiest rows in the system, written at every checkout. Stock gets a service of its own, and the lab
is about what its database contains and what it deliberately does not.

### Concept

A service owns its data: its own database, its own migrations, no table shared and no foreign key that
leaves the database. The only thing shared with the other services is an identifier, here the SKU, stored as
plain text. Inside the service a transaction is as strong as ever: a reservation holds all of its lines or
none. Recap in [Study notes §2 · Database scope: a database per service](#2--database-scope-a-database-per-service).

### Steps

First read what is there, for two minutes. In `inventory-service/src/main/resources/application.yml` the
datasource URL ends in `/inventory`: this service cannot be pointed at two databases. In
`inventory-service/src/main/java/com/shopcentral/inventory/` there are two features, `stock` and
`reservation`, and no package with a client: inventory asks nobody. Open
`stock/domain/StockLevel.java`: on hand, reserved, and `available()` as the difference.

1. **`TODO(lab-2.1)` The third table.** Open
   `inventory-service/src/main/resources/db/migration/V1__inventory_schema.sql`. `stock` and `reservations`
   are there. Replace the TODO comment with the lines of a reservation:

   ```sql
   CREATE TABLE reservation_lines (
       reservation_id VARCHAR(36) NOT NULL,
       sku            VARCHAR(64) NOT NULL,
       quantity       INT         NOT NULL,
       PRIMARY KEY (reservation_id, sku),
       CONSTRAINT fk_reservation_lines_reservation FOREIGN KEY (reservation_id) REFERENCES reservations (id)
   );
   ```

   One foreign key, to a table of this service. Now look at what you did not write: `sku` appears in `stock`
   and in `reservation_lines`, and neither has a foreign key to `catalog.variants`. To this database a SKU
   is text. Read the `CHECK` constraint on `stock` as well: the database itself refuses to oversell, whoever
   asks.

2. **`TODO(lab-2.2)` Reserve: all lines or none.** Open
   `inventory-service/src/main/java/com/shopcentral/inventory/reservation/application/ReservationService.java`.
   The class is `@Transactional`: every public method is one local transaction. In `reserve`, replace the
   TODO comment and the `throw` below it with:

   ```java
           Optional<Reservation> existing = reservations.findByReference(reference);
           if (existing.isPresent()) {
               return new Outcome(existing.get(), false);
           }
           for (Reservation.Line line : lines) {
               StockLevel level = stock.find(line.sku())
                       .orElseThrow(() -> new NotFoundException("Stock for SKU", line.sku()));
               if (level.available() < line.quantity()) {
                   // Thrown inside the transaction: the lines held so far in this loop are rolled back.
                   throw new ConflictException("Only " + level.available() + " of " + line.sku()
                           + " available, " + line.quantity() + " wanted");
               }
               stock.reserve(line.sku(), line.quantity());
           }
           Reservation reservation = new Reservation(UUID.randomUUID().toString(), reference,
                   ReservationStatus.HELD, lines);
           reservations.save(reservation);
           log.info("Reserved {} for {}: {}", reservation.id(), reference, lines);
           return new Outcome(reservation, true);
   ```

   Two decisions are in these lines. The first three make the request safe to repeat: the caller chooses the
   reference, and the same reference gets the same reservation. The exception in the loop is thrown *after*
   earlier lines were already held, and nothing in the code takes them back: the transaction does.

3. **`TODO(lab-2.3)` Release, and release again.** In the same class, in `release`, replace the TODO comment
   and the `throw` with:

   ```java
           Reservation reservation = get(id);
           if (reservation.status() == ReservationStatus.RELEASED) {
               return;
           }
           for (Reservation.Line line : reservation.lines()) {
               stock.reserve(line.sku(), -line.quantity());
           }
           reservations.save(reservation.released());
           log.info("Released {} of {}", id, reservation.reference());
   ```

4. **Enable the tests.** Delete `@Disabled("enable in Lab 2")` above the classes `DatabasePerServiceTest` and
   `InventoryApiTest` in `inventory-service/src/test/java/com/shopcentral/inventory/`, and the import of
   `Disabled` in both. Read `DatabasePerServiceTest` before you run it: five tests, and each is one sentence
   of the rule. Run them (the first command of Verify) before you go on.

5. **`TODO(lab-2.5)` A fourth process.** A service that nobody starts is not deployed. If you start the
   services by hand, there is nothing to edit: terminal 4 is waiting. If you use the scripts, add the
   service to yours.

   macOS and Linux, in `run.sh`: replace the TODO comment and the `SERVICES=` line below it with

   ```sh
   SERVICES="catalog-service:${CATALOG_PORT} pricing-service:${PRICING_PORT} inventory-service:${INVENTORY_PORT} order-service:${ORDER_PORT}"
   ```

   Windows, in `run.cmd`: replace the first TODO line with

   ```bat
   call :start inventory-service %INVENTORY_PORT%
   ```

   and the second with

   ```bat
   call :wait inventory-service %INVENTORY_PORT%
   if errorlevel 1 exit /b 1
   ```

   and in `stop.cmd` replace the TODO line with

   ```bat
   call :stop inventory-service
   ```

   (`stop.sh` stops whatever `run.sh` started and needs no change.) inventory-service starts before
   order-service only for tidiness: no service here needs another to be up when it starts.

6. **Stop, rebuild, start.**

   ```
   ./stop.sh                                       (Windows: .\stop.cmd)
   ./run.sh --build                                (Windows: .\run.cmd --build)
   ```

   By hand: `./mvnw -q package -DskipTests`, then in terminal 4
   `java -jar inventory-service/target/inventory-service.jar --logging.file.name=logs/inventory-service.log`.
   The other three need no restart for this lab.

### Verify

The tests, after step 4:

```
./mvnw verify -pl inventory-service -am            (Windows: .\mvnw.cmd verify -pl inventory-service -am)
```

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.inventory.DatabasePerServiceTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.inventory.InventoryApiTest
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

The running system, after step 6:

```
Starting inventory-service on port 8084 ...
…
inventory-service is up: http://localhost:8084/actuator/health
```

Its database, created by its own two migrations when it started:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral -t -e "show tables in inventory; select version, description, success from inventory.flyway_schema_history"
```

```
+-----------------------+
| Tables_in_inventory   |
+-----------------------+
| flyway_schema_history |
| reservation_lines     |
| reservations          |
| stock                 |
+-----------------------+
+---------+------------------+---------+
| version | description      | success |
+---------+------------------+---------+
| 1       | inventory schema |       1 |
| 2       | inventory seed   |       1 |
+---------+------------------+---------+
```

Every foreign key of the whole system, and where each points:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral -t -e "select constraint_schema, table_name, constraint_name, unique_constraint_schema as points_into from information_schema.referential_constraints where constraint_schema in ('catalog','pricing','orders','inventory') order by 1, 2"
```

```
+-------------------+--------------------+----------------------------------+-------------+
| CONSTRAINT_SCHEMA | TABLE_NAME         | CONSTRAINT_NAME                  | points_into |
+-------------------+--------------------+----------------------------------+-------------+
| catalog           | categories         | fk_categories_parent             | catalog     |
| catalog           | product_categories | fk_product_categories_product    | catalog     |
| catalog           | product_categories | fk_product_categories_category   | catalog     |
| catalog           | products           | fk_products_category             | catalog     |
| catalog           | variants           | fk_variants_product              | catalog     |
| inventory         | reservation_lines  | fk_reservation_lines_reservation | inventory   |
| orders            | cart_lines         | fk_cart_lines_cart               | orders      |
| orders            | order_lines        | fk_order_lines_order             | orders      |
+-------------------+--------------------+----------------------------------+-------------+
```

In every row the first column equals the last. That table is acceptance criterion 3.

Then the API, with `inventory-service/http/inventory.http` from top to bottom or the Postman folder
*inventory-service*. The answers, in order:

```
GET  /api/inventory/stock/KURTA-M          200  {"sku":"KURTA-M","onHand":40,"reserved":0,"available":40}
POST /api/inventory/reservations           201  {"id":"f4fcddaf-3710-45ff-b9de-153c8b430303","reference":"by-hand-1","status":"HELD","lines":[{"sku":"KURTA-M","quantity":2}]}
POST /api/inventory/reservations (again)   200  the same reservation, the same id
GET  /api/inventory/stock/KURTA-M          200  {"sku":"KURTA-M","onHand":40,"reserved":2,"available":38}
DELETE /api/inventory/reservations/{id}    204
DELETE /api/inventory/reservations/{id}    204  again
GET  /api/inventory/stock/KURTA-M          200  {"sku":"KURTA-M","onHand":40,"reserved":0,"available":40}
```

and the last request of the file, one kurta and three red scarves when there are two:

```
HTTP/1.1 409
Content-Type: application/problem+json

{"detail":"Only 2 of SCARF-RED available, 3 wanted","instance":"/api/inventory/reservations","status":409,"title":"Conflict","type":"https://api.shopcentral.example/problems/conflict","requestId":"70ea0de9-e81e-46ae-b32c-54f03ff3d167"}
```

Ask for the kurta's stock once more: `"reserved":0`. The kurta line had been held when the scarf line
failed, and the transaction took it back.

### Watch out

- **MySQL will not stop you.** All four services use one MySQL user, so this runs:
  `select l.sku, l.name, s.on_hand from orders.order_lines l join inventory.stock s on s.sku = l.sku`. Try
  it in the `mysql` prompt. It is the query the design forbids; what keeps it out of the code is
  `DatabasePerServiceTest.noMigrationOfAnyServiceNamesAnotherServicesDatabase` and review, until each
  service has a user of its own.
- **An applied migration is not edited.** If inventory-service started once with a typo in `V1`, the fix is
  not another edit: reset the `inventory` database, see [Troubleshooting](#troubleshooting).
- **`reserved` is a number, not the truth.** The reservations are the truth and the counter is kept beside
  them in the same transaction. Change one without the other (by hand, in SQL) and stock is lost or
  invented.
- **Two reservations for the last unit at the same moment.** `stock` has a `@Version` column: one request
  wins and the other is refused with a `409` (`concurrent-update`), the mechanism of yesterday's two tabs
  on one cart. The caller may try again.
- **The seed knows SKUs by heart.** `V2__inventory_seed.sql` lists the twenty SKUs of the catalogue's seed.
  Nothing keeps the two lists equal. A product created today through the catalogue's API has no stock row,
  and reserving it answers `404 Stock for SKU … was not found`.
- On Windows, a `run.cmd --build` while a service is still running fails with a message about a file that
  cannot be deleted. `stop.cmd` first.

### Challenge

Try to get the foreign key back. Create `V3__sku_must_exist.sql` beside the other two migrations:

```sql
ALTER TABLE stock ADD CONSTRAINT fk_stock_variant FOREIGN KEY (sku) REFERENCES catalog.variants (sku);
```

**Do not start the service with it**; run only the tests (`./mvnw verify -pl inventory-service -am`). All
twelve fail, and the reason is in the log: `Failed to open the referenced table 'variants'` (error 1824).
The tests' own MySQL has a `catalog` database with no tables, because nobody ran the catalogue's migrations
there, and that is exactly the situation of a service that is deployed alone. Now say what would have
happened on your laptop's database, where `catalog.variants` exists and the user may reference it, and why
that is worse. Delete the file.

### In the real world

- The first step beyond this lab is a database user per service: `GRANT ALL ON inventory.* TO
  'inventory'@'%'` and nothing else. The forbidden join then fails with `SELECT command denied`, and the
  rule no longer depends on anyone remembering it.
- Reservations expire. A real inventory service gives each one a time to live and a job that releases the
  expired ones, because callers crash.
- Stock is the textbook case for a service of its own: the most contended rows, the strictest invariant
  (never below zero), and often a different owner altogether, a warehouse system that the shop only mirrors.
- Whether to reserve at "add to cart" or at checkout is a business decision with an architecture attached:
  the earlier the reservation, the more of them are abandoned and the more the expiry job matters.

## Lab 3 · Checkout across four services: the order of the calls, what happens when step three fails, a manual compensation (30 min)

### Problem

inventory-service can hold stock, and the checkout does not ask it to: this morning's log showed steps 1, 3
and 4. Adding the call is three lines. The difficulty is what those three lines create. From the moment
the reservation is made, the checkout has written something in another service's database, and two more
steps can still fail. If pricing is down, or the order is rejected, three kurtas stay reserved for an order
that does not exist, and nobody will ever sell them. No transaction covers `inventory` and `orders`
together. The checkout has to clean up after itself.

### Concept

A business transaction across services is a saga: local transactions in a chosen order, and for each step
that changed something a compensation that undoes it. Reads that can refuse come first; the step with an
effect elsewhere comes late; a failed compensation must be loud. The order here is catalog, inventory,
pricing, order, so that a failure at step three leaves something to undo. Recap in
[Study notes §3 · A business transaction across services](#3--a-business-transaction-across-services).

### Steps

Before the break, read together and type nothing: open
`order-service/src/main/java/com/shopcentral/order/checkout/application/CheckoutFlow.java`. The class comment
is the design: four steps, which of them change something, and why in this order. `run` has step 1, a
placeholder where step 2 belongs, then steps 3 and 4. Every step begins with `faults.at(n, …)`, which does
nothing unless a request asks for a failure at that step. Then open `order/inventory/domain/Inventory.java`:
two methods, `reserve` and `release`, and the second calls itself "the compensation".

1. **`TODO(lab-3.1)` Step 2: reserve.** In `CheckoutFlow.run`, replace the TODO comment and the placeholder
   line below it with:

   ```java
           StockReservation reservation = inventory.reserve(checkoutId, items.stream()
                   .map(item -> new Inventory.Item(item.sku(), item.quantity())).toList());
           log.info("checkout {} step 2/4 inventory: reservation {} holds the stock", checkoutId, reservation.id());
   ```

   `checkoutId` is the reference: order-service's own name for this checkout, made up before any call. If
   the answer to this request were lost, the same reference could be sent again and would reserve once.

2. **Watch it be wrong.** Delete `@Disabled("enable in Lab 3")` and the import of `Disabled` in
   `order-service/src/test/java/com/shopcentral/order/checkout/CheckoutAcrossFourServicesTest.java`, and run
   order-service's tests:

   ```
   ./mvnw verify -pl order-service -am             (Windows: .\mvnw.cmd verify -pl order-service -am)
   ```

   ```
   [ERROR] Tests run: 9, Failures: 5, Errors: 0, Skipped: 0, … -- in com.shopcentral.order.checkout.CheckoutAcrossFourServicesTest
   …
   [ERROR]   CheckoutAcrossFourServicesTest.whenStepThreeFailsTheReservationOfStepTwoIsReleased:116 No requests exactly matched. Most similar request was:  expected:<
   DELETE
   /api/inventory/reservations/5f0c9d0e-0000-4000-8000-000000000001
   > but was:<
   POST
   /api/inventory/reservations
   >
   ```

   Four tests pass: the happy path, and the failures at steps 1 and 2, where nothing had been written yet.
   Four of the five that fail say the same: a `DELETE` was expected and never sent. The fifth,
   `whenTheCompensationFailsTooTheReservationIsReportedAsStranded`, finds no `STRANDED` entry in the audit
   trail, because nothing tries to undo the reservation yet. This is the system at its
   most dangerous, and it is how such code is usually shipped: it reserves, and it works whenever nothing
   goes wrong.

3. **`TODO(lab-3.3)` From here on there is something to undo.** Replace the TODO comment and everything
   below it up to and including `return order;` with the same two steps inside a `try`:

   ```java
           // From here on there is something to undo.
           try {
               faults.at(3, "pricing");
               PriceQuote quote = pricing.quote(store.currencyCode(), items);
               log.info("checkout {} step 3/4 pricing: {} {} to pay", checkoutId, quote.total().centAmount(),
                       quote.total().currencyCode());

               faults.at(4, "order");
               Order order = recorder.record(draft(store, email, skus, quote, reservation), cart);
               log.info("checkout {} step 4/4 order: {} is stored", checkoutId, order.orderNumber());
               return order;
           } catch (RuntimeException | OrderRejectedException failure) {
               compensate(checkoutId, email, reservation, failure);
               throw failure;
           }
   ```

   The `catch` names both kinds of failure: an unchecked exception from a client (pricing is down) and the
   checked `OrderRejectedException` from step 4 (the daily limit), after which the `orders` database has
   rolled back by itself and the reservation in the other database has not. The failure is thrown on
   unchanged: the caller hears why the checkout failed, not that we tidied up. It does not compile yet.

4. **`TODO(lab-3.4)` The compensation.** Replace the TODO comment with the method:

   ```java
       /**
        * The manual compensation: release what step 2 reserved. It can fail too, and then stock is held for an
        * order that does not exist. That must not be silent: it is logged as an error and written to the audit
        * trail as STRANDED, for a person (or, later, a retrying job) to release.
        */
       private void compensate(String checkoutId, String email, StockReservation reservation, Exception failure) {
           try {
               inventory.release(reservation.id());
               log.warn("checkout {} failed after step 2 ({}): compensated, reservation {} is released", checkoutId,
                       failure.getMessage(), reservation.id());
               attempts.record(email, "COMPENSATED", "reservation " + reservation.id() + " released");
           } catch (RuntimeException compensationFailure) {
               log.error("checkout {} failed after step 2 ({}) and the compensation failed too ({}): "
                               + "reservation {} is still held and has to be released by hand", checkoutId,
                       failure.getMessage(), compensationFailure.getMessage(), reservation.id());
               attempts.record(email, "STRANDED", "reservation " + reservation.id() + " is still held");
           }
       }
   ```

   The inner `catch` is half of the method, and it is the half that is usually missing.

5. **Write it down.** In `docs/architecture.md`, complete the table of section 5: for each of the four
   steps the service, the effect, what happens if it fails, and what undoes it.

6. **Stop, rebuild, start**, as in Lab 2. By hand, only order-service changed: Ctrl+C in terminal 3,
   `./mvnw -q package -DskipTests`, and start it again.

### Verify

The tests:

```
./mvnw verify -pl order-service -am                (Windows: .\mvnw.cmd verify -pl order-service -am)
```

```
[INFO] Tests run: 9, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.order.checkout.CheckoutAcrossFourServicesTest
…
[INFO] Tests run: 49, Failures: 0, Errors: 0, Skipped: 4
[INFO] BUILD SUCCESS
```

Then the running system, with `order-service/http/checkout.http` from top to bottom (Postman: *order-service
/ Checkout across four services*). The stock before:

```
GET http://localhost:8084/api/inventory/stock/KURTA-M
```

```
{"sku":"KURTA-M","onHand":40,"reserved":0,"available":40}
```

A checkout that works. The order remembers its reservation, and three more kurtas are reserved:

```
POST http://localhost:8083/api/orders
Content-Type: application/json
X-Request-Id: checkout-42

{"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}
```

```
HTTP/1.1 201

{"orderNumber":"SC-1002", … ,"status":"PLACED","placedAt":"2026-11-27T10:13:59.637195Z","reservationId":"c4aafa6e-ffc5-4404-9569-b1c9aa6a2a25"}
```

```
{"sku":"KURTA-M","onHand":40,"reserved":3,"available":37}
```

The same checkout with the failure switched on for step 3:

```
POST http://localhost:8083/api/orders
Content-Type: application/json
X-Request-Id: checkout-43
X-Fail-At-Step: 3

{"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}
```

```
HTTP/1.1 502
X-Request-Id: checkout-43
Content-Type: application/problem+json

{"detail":"Injected failure at step 3 (pricing)","instance":"/api/orders","status":502,"title":"Bad Gateway","type":"https://api.shopcentral.example/problems/upstream-failure","requestId":"checkout-43","service":"pricing"}
```

The stock afterwards is what it was before this request, not three more:

```
{"sku":"KURTA-M","onHand":40,"reserved":3,"available":37}
```

and the audit trail, newest first, says what was done about it:

```
GET http://localhost:8083/api/order-attempts
```

```
[{"email":"asha@example.com","outcome":"COMPENSATED","detail":"reservation 0045a703-e4a5-48ec-a4c5-d59def38752f released","at":"2026-11-27T10:14:00.453733Z"},
 {"email":"asha@example.com","outcome":"PLACED","detail":"SC-1002","at":"2026-11-27T10:14:00.137669Z"}, …]
```

The whole story of the failed request, in order-service's log (`grep checkout-43 logs/order-service.log`,
`findstr checkout-43 logs\order-service.log`):

```
… INFO  … [checkout-43] c.s.o.checkout.application.CheckoutFlow  : checkout 28c7e6ef-… step 1/4 catalog: store in and 2 SKU(s) are known and on sale
… INFO  … [checkout-43] c.s.o.checkout.application.CheckoutFlow  : checkout 28c7e6ef-… step 2/4 inventory: reservation 0045a703-e4a5-48ec-a4c5-d59def38752f holds the stock
… WARN  … [checkout-43] c.s.o.checkout.application.CheckoutFlow  : checkout 28c7e6ef-… failed after step 2 (Injected failure at step 3 (pricing)): compensated, reservation 0045a703-e4a5-48ec-a4c5-d59def38752f is released
… WARN  … [checkout-43] c.s.shared.api.ApiExceptionHandler       : pricing failed: Injected failure at step 3 (pricing)
… INFO  … [checkout-43] http.requests                            : POST /api/orders -> 502 (220 ms)
```

The last two requests of the file: three red scarves when there are two stop at step 2 with inventory's own
words, `409` and `"detail":"Only 2 of SCARF-RED available, 3 wanted"`; and `X-Fail-At-Step: 2` answers `502`
with `"detail":"Injected failure at step 2 (inventory)"` and no `COMPENSATED` entry, because nothing had
been reserved.

### Watch out

- **The compensation only covers what this request knows it did.** If the *reservation* request times out,
  order-service has no reservation id and compensates nothing, although inventory may have held the stock.
  Reserving is safe to repeat under the same reference, so the cure exists; using it is Day 5.
- **If order-service dies between step 2 and step 4**, nobody is left to compensate, and nothing here finds
  the reservation. A sweep of old `HELD` reservations that belong to no order is the repair; it is not
  built.
- **A reservation is never used up.** A placed order's reservation stays `HELD`, which here means "this
  stock belongs to that order". Every successful checkout of this session raises `reserved` for good;
  shipping would consume it.
- **`X-Fail-At-Step` is a teaching aid.** It works only while `shopcentral.checkout.fault-injection` is
  `true` (in order-service's `application.yml`, with a comment) and only inside a web request. In a real
  deployment the property is `false` or the class is not there.
- **Do not make `CheckoutFlow.run` `@Transactional`.** It would hold a database connection across three
  remote calls, and it would roll back nothing in the other services anyway.
- **What do you trust in another service's answer?** `draft` looks up the name of every SKU in the quote. A
  quote that priced a SKU nobody asked about would end in a `500` here. The real pricing-service only prices
  what it is asked; a stand-in in a test once did not.

### Challenge

Fail the checkout at step 4 instead: send the failing request with `X-Fail-At-Step: 4`. Before you look,
predict three things: the status, whether pricing was asked (its log tells you), and the newest entry of the
audit trail. Then the harder case, which cannot be produced by hand because it needs inventory-service to
die between the reservation and the release: read the test
`whenTheCompensationFailsTooTheReservationIsReportedAsStranded`, and answer in two lines each: who in your
organisation would notice a `STRANDED` entry today, and what would the job look like that retries the
release?

### In the real world

- This is the saga pattern in its smallest form: orchestrated, one compensation. Workflow engines (Temporal,
  Camunda, AWS Step Functions) exist because real sagas have ten steps, must survive the orchestrator's
  restart, and need their state stored between steps.
- Payments make the order of steps a business discussion: authorise early (it can be released), capture
  late (a refund costs money and shows on a statement).
- The alternative to compensating is not to need it: many shops let the order through and settle stock
  afterwards, with an apology mail for the rare oversell. That is a legitimate design, chosen by the
  business and not by the developer.
- On Day 8 this flow is expressed as a Camel routing slip, where the list of steps is data.

## Lab 4 · Correlation ids across calls and logs (20 min)

### Problem

The checkout of Lab 3 was sent with `X-Request-Id: checkout-42`. Search for it:

```
grep -c checkout-42 logs/*.log                  (Windows: findstr /m checkout-42 logs\*.log)
```

```
logs/catalog-service.log:0
logs/inventory-service.log:0
logs/order-service.log:6
logs/pricing-service.log:0
```

(`findstr /m` prints the names of the files that contain the text: one name.) Six lines in one service. The
other three did work for this checkout, five requests of it, and logged each under a random id of its own.
When that checkout fails in production, the question "what did inventory do for it?" has no answer. Each
service already has a request id, since Day 1. Nothing carries it from one service to the next.

### Concept

A correlation id has three jobs: accept or create it at the edge, write it on every log line through the
MDC, and pass it on with every outgoing call. The first two exist; today is the third. It is done once, in
the shared starter, with an interceptor that Spring Boot adds to every client it builds, so that no client
in any service has to remember the header. Recap in
[Study notes §4 · Correlation ids across calls and logs](#4--correlation-ids-across-calls-and-logs).

### Steps

All three steps are in the module `shopcentral-starter`, under `src/main/`. No service is edited in this
lab, and that is the point of it.

1. **`TODO(lab-4.1)` The interceptor.** Open
   `java/com/shopcentral/starter/RequestIdPropagationInterceptor.java`. It is called for every request a
   client sends. In `intercept`, replace the TODO comment with:

   ```java
           String requestId = MDC.get(RequestIdFilter.MDC_KEY);
           if (requestId != null && request.getHeaders().getFirst(header) == null) {
               request.getHeaders().set(header, requestId);
           }
   ```

   The id is read from the logging context, where `RequestIdFilter` put it when the incoming request
   arrived. That works because the outgoing call is made on the same thread.

2. **`TODO(lab-4.2)` Every client, without asking.** Open `ShopCentralClientAutoConfiguration.java` in the
   same folder. Replace the TODO comment with three beans:

   ```java
       @Bean
       @ConditionalOnMissingBean
       RequestIdPropagationInterceptor requestIdPropagationInterceptor(RequestIdProperties properties) {
           return new RequestIdPropagationInterceptor(properties.header());
       }

       @Bean
       RestClientCustomizer requestIdRestClientCustomizer(RequestIdPropagationInterceptor interceptor) {
           return builder -> builder.requestInterceptor(interceptor);
       }

       @Bean
       RestTemplateCustomizer requestIdRestTemplateCustomizer(RequestIdPropagationInterceptor interceptor) {
           return template -> template.getInterceptors().add(interceptor);
       }
   ```

   Spring Boot applies every `RestClientCustomizer` to the `RestClient.Builder` it injects, and every
   `RestTemplateCustomizer` to what a `RestTemplateBuilder` builds. order-service has three kinds of client:
   a `RestClient` for pricing, a `RestTemplate` for the store, `@HttpExchange` interfaces for the SKUs and
   for inventory. All three are built from those two builders. Read the annotations above the class: it
   applies only when the HTTP client classes are present, so catalog-service, which calls nobody, does not
   get it.

3. **`TODO(lab-4.3)` Register it.** A class with `@AutoConfiguration` is not found by scanning. Open
   `resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` and replace
   the TODO line with:

   ```
   com.shopcentral.starter.ShopCentralClientAutoConfiguration
   ```

4. **Enable the tests.** Delete `@Disabled("enable in Lab 4")` and the import of `Disabled` in
   `shopcentral-starter/src/test/java/com/shopcentral/starter/RequestIdPropagationTest.java` and in
   `order-service/src/test/java/com/shopcentral/order/checkout/CorrelationIdTest.java`.

5. **Stop, rebuild, start.** The starter is inside every JAR, so all four services restart:

   ```
   ./stop.sh                                       (Windows: .\stop.cmd)
   ./run.sh --build                                (Windows: .\run.cmd --build)
   ```

   By hand: Ctrl+C in all four terminals, `./mvnw -q package -DskipTests`, and the four `java -jar` lines
   again.

### Verify

The tests:

```
./mvnw verify -pl order-service -am                (Windows: .\mvnw.cmd verify -pl order-service -am)
```

```
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.starter.RequestIdPropagationTest
…
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.order.checkout.CorrelationIdTest
…
[INFO] Tests run: 49, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

Then send the `checkout-42` request of `order-service/http/checkout.http` again (the second request of the
file) and search the four logs:

```
grep checkout-42 logs/*.log                     (Windows: findstr checkout-42 logs\*.log)
```

Twelve lines in four files. `grep` and `findstr` print them file by file; here they are in the order of
their timestamps, which is the checkout as it happened:

```
logs/catalog-service.log:2026-11-27T15:46:01.550+05:30  INFO 81340 --- [catalog-service] [io-8081-exec-3] [checkout-42] http.requests                            : GET /api/stores/in -> 200 (179 ms)
logs/catalog-service.log:2026-11-27T15:46:01.632+05:30  INFO 81340 --- [catalog-service] [io-8081-exec-4] [checkout-42] http.requests                            : GET /api/variants/KURTA-M -> 200 (56 ms)
logs/catalog-service.log:2026-11-27T15:46:01.666+05:30  INFO 81340 --- [catalog-service] [io-8081-exec-5] [checkout-42] http.requests                            : GET /api/variants/SPEAKER-BLK -> 200 (26 ms)
logs/order-service.log:2026-11-27T15:46:01.667+05:30  INFO 81343 --- [order-service] [io-8083-exec-3] [checkout-42] c.s.o.checkout.application.CheckoutFlow  : checkout 1859c23e-e192-4c5f-be4d-96d0fe8c9a7f step 1/4 catalog: store in and 2 SKU(s) are known and on sale
logs/inventory-service.log:2026-11-27T15:46:02.112+05:30  INFO 81342 --- [inventory-service] [io-8084-exec-3] [checkout-42] c.s.i.r.application.ReservationService   : Reserved fe89889e-3171-4e3c-b22f-54df0bc26751 for 1859c23e-e192-4c5f-be4d-96d0fe8c9a7f: [Line[sku=KURTA-M, quantity=3], Line[sku=SPEAKER-BLK, quantity=1]]
logs/inventory-service.log:2026-11-27T15:46:02.128+05:30  INFO 81342 --- [inventory-service] [io-8084-exec-3] [checkout-42] http.requests                            : POST /api/inventory/reservations -> 201 (447 ms)
logs/order-service.log:2026-11-27T15:46:02.132+05:30  INFO 81343 --- [order-service] [io-8083-exec-3] [checkout-42] c.s.o.checkout.application.CheckoutFlow  : checkout 1859c23e-e192-4c5f-be4d-96d0fe8c9a7f step 2/4 inventory: reservation fe89889e-3171-4e3c-b22f-54df0bc26751 holds the stock
logs/pricing-service.log:2026-11-27T15:46:02.532+05:30  INFO 81341 --- [pricing-service] [io-8082-exec-2] [checkout-42] http.requests                            : POST /api/pricing/quotes -> 200 (377 ms)
logs/order-service.log:2026-11-27T15:46:02.541+05:30  INFO 81343 --- [order-service] [io-8083-exec-3] [checkout-42] c.s.o.checkout.application.CheckoutFlow  : checkout 1859c23e-e192-4c5f-be4d-96d0fe8c9a7f step 3/4 pricing: 789412 INR to pay
logs/order-service.log:2026-11-27T15:46:02.878+05:30  INFO 81343 --- [order-service] [io-8083-exec-3] [checkout-42] c.s.o.checkout.application.CheckoutFlow  : checkout 1859c23e-e192-4c5f-be4d-96d0fe8c9a7f step 4/4 order: SC-1003 is stored
logs/order-service.log:2026-11-27T15:46:02.879+05:30  INFO 81343 --- [order-service] [io-8083-exec-3] [checkout-42] order-events                             : OrderPlaced orderNumber=SC-1003 store=in email=asha@example.com total=789412 INR
logs/order-service.log:2026-11-27T15:46:02.889+05:30  INFO 81343 --- [order-service] [io-8083-exec-3] [checkout-42] http.requests                            : POST /api/orders -> 201 (1610 ms)
```

Read the durations: 179 + 56 + 26 ms in the catalogue, 447 in inventory, 377 in pricing, 1610 for the
whole checkout, on four JVMs that had just started. The time of a checkout is the sum of its calls, plus
the network between them.

Now the failing request, `checkout-43` with `X-Fail-At-Step: 3`, and its id in inventory's log
(`grep checkout-43 logs/inventory-service.log`):

```
… [inventory-service] [io-8084-exec-4] [checkout-43] c.s.i.r.application.ReservationService   : Reserved 52e87770-cc98-4cc8-95c2-3267e5c270e3 for 9f97881b-bf3b-43b9-a5cf-63a4484ea6de: [Line[sku=KURTA-M, quantity=3], Line[sku=SPEAKER-BLK, quantity=1]]
… [inventory-service] [io-8084-exec-4] [checkout-43] http.requests                            : POST /api/inventory/reservations -> 201 (41 ms)
… [inventory-service] [io-8084-exec-5] [checkout-43] c.s.i.r.application.ReservationService   : Released 52e87770-cc98-4cc8-95c2-3267e5c270e3 of 9f97881b-bf3b-43b9-a5cf-63a4484ea6de
… [inventory-service] [io-8084-exec-5] [checkout-43] http.requests                            : DELETE /api/inventory/reservations/52e87770-cc98-4cc8-95c2-3267e5c270e3 -> 204 (59 ms)
```

Reserved and released, 60 milliseconds apart, under the id the caller chose: the compensation is part of
the same request. `logs/pricing-service.log` has no line for `checkout-43`: the failure was injected before
pricing was asked. The id is also in the `502` answer, as `"requestId":"checkout-43"`.

If you start the services by hand, the log files are appended to at every start, so the first search also
shows the six lines of Lab 3.

### Watch out

- **Only clients from Spring Boot's builders are reached.** A client made with `RestClient.builder()` (the
  static method) or `new RestTemplate()` gets no customizer and sends no id. Inject `RestClient.Builder` or
  `RestTemplateBuilder`, as every client in order-service does.
- **`MockRestServiceServer.bindTo(builder)` and a later `.requestFactory(…)` do not mix**, which is why
  `CorrelationIdTest` checks the header on real HTTP requests received by stand-in servers.
- **The MDC belongs to a thread.** Every call here is made on the request's thread. The day something is
  handed to an executor, an `@Async` method or a message listener, the id has to be carried over by hand.
- **An incoming id is input.** `RequestIdFilter` accepts letters, digits, `.`, `_` and `-`, up to 64
  characters, and replaces anything else with a generated id. A header is written into your logs; treat it
  like any other text from outside.
- **`http.requests` writes one line per request in every service**: twelve lines for one checkout. It can be
  switched off with `shopcentral.request-id.log-requests=false`, or by setting the logger `http.requests` to
  `WARN`; health checks under `/actuator` are never logged.
- **Forgetting step 3 fails silently.** The class compiles, the services start, and no header is sent.
  `RequestIdPropagationTest` passes all the same, because it names the class directly; `CorrelationIdTest`
  is the one that notices.

### Challenge

Follow a request that started without an id. Send the `checkout-42` request without its `X-Request-Id`
line, read the generated id from the response header, and find the checkout in all four logs with it. Then
change the header's name for the whole system without touching a class: start all four services with the
environment variable `SHOPCENTRAL_REQUESTID_HEADER=X-Correlation-Id`, send the request with that header,
and search again. Why must all four be changed together?

### In the real world

- Nobody greps four files in production. The logs of all services are shipped to one store (Elasticsearch
  or OpenSearch, Loki, Splunk, CloudWatch), usually as JSON with the id as a field of its own, and
  "everything for `checkout-42`" is one query.
- The standard form of this id is the `traceparent` header of W3C Trace Context. With Micrometer Tracing and
  OpenTelemetry on the class path, Spring Boot creates, logs and propagates it, and adds what a plain id
  cannot give: the timing of every hop, drawn as a timeline.
- Gateways create the id when the client sent none, and return it to the client. "Give me the request id
  from the error page" is the most useful sentence a support desk can learn.
- An id travels in messages too: as a header of a JMS or Kafka message, put back into the MDC by the
  listener. Day 7 does that for the order events.

## Ship it

1. **The whole build from scratch**, with nothing skipped:

   ```
   ./mvnw clean verify                              (Windows: .\stop.cmd, then .\mvnw.cmd clean verify)
   ```

   ```
   [INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 108, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 49, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

   On Windows stop the services first: `clean` deletes the JARs, and a running JAR cannot be deleted. Start
   them again afterwards.

2. **No leftovers.** Search the project for `TODO(lab-` and for `@Disabled`: none should be found. If you
   start the services by hand, the three TODO lines in `run.sh`, `run.cmd` and `stop.cmd` are still there;
   do step 5 of Lab 2 now, so that the scripts are right for whoever uses them next.

3. **The topic without a lab.** Read
   [Advantages, disadvantages and primary benefits of microservices](#advantages-disadvantages-and-primary-benefits-of-microservices),
   then complete section 8 of `docs/architecture.md`: three things this system gained since Day 3, three it
   paid. Use what you saw today, not the textbook.

4. **One paragraph in `docs/modules.md`.** After the table under "What happened to `shared`" and its closing
   paragraph, record what the starter does since today:

   ```
   From Day 4 the starter also sends the request id on: `ShopCentralClientAutoConfiguration` adds
   `RequestIdPropagationInterceptor` to every `RestClient.Builder` and `RestTemplateBuilder` Spring Boot hands out,
   and `RequestIdFilter` writes one `http.requests` log line per answered request.
   ```

5. **The reference answer for `docs/architecture.md`.** Compare yours with it. Different wording is fine; a
   different *fact* is worth a minute with the code.

   *Section 1, the service map.*

   | Service | Port | Owns | Asks | Is asked by |
   |---|---|---|---|---|
   | `catalog-service` | 8081 | stores, categories, products, variants; the supplier feed | nobody | order-service |
   | `pricing-service` | 8082 | a price per SKU and currency; the discount rules; quotes | nobody | order-service |
   | `inventory-service` | 8084 | stock per SKU; reservations | nobody | order-service |
   | `order-service` | 8083 | carts, orders, the order number, the audit trail of attempts | catalog, inventory, pricing | the shopper |

   The arrows: shopper to order (`POST /api/orders`, the cart routes); order to catalog
   (`GET /api/stores/{key}`, `GET /api/variants/{sku}`); order to inventory
   (`POST /api/inventory/reservations`, `DELETE /api/inventory/reservations/{id}`); order to pricing
   (`POST /api/pricing/quotes`); each service to its own database and to no other. The finished drawing is
   in the study notes, under [Topology: who calls whom](#topology-who-calls-whom).

   *Section 2, topology.* (1) Only order-service calls; the other three only answer; the longest chain is
   one call deep. (2) The catalogue needs catalog-service and MySQL; a checkout needs all four. (3) 0.995⁴ ≈
   0.980: about 98%. (4) In one place, `CheckoutFlow` in order-service: orchestration.

   *Section 3, granularity.*

   | Service | Changes when … | Load | Consistent … |
   |---|---|---|---|
   | pricing | commercial rules change: prices, promotions, discount rules | read | inside one quote (nothing is stored per quote) |
   | inventory | stock moves: a reservation, a release, a delivery | write, contended | inside one reservation with all its lines |
   | order | the checkout process changes; an order is placed | write | inside one order with its lines and its cart |

   Too coarse: every change to a discount rule would be a release of the product catalogue. Too fine: a
   variant means nothing without its product, they are read together and saved in one transaction; a
   transaction that wants to cross a boundary says the boundary is wrong.

   *Section 4, database scope.*

   | Data | Owner | Database | Who else needs it | How they get it |
   |---|---|---|---|---|
   | The price of a SKU | pricing-service | `pricing` | order-service, for the totals | `POST /api/pricing/quotes`; the unit price is copied into `orders.order_lines` |
   | The stock of a SKU | inventory-service | `inventory` | order-service, to hold it | `POST /api/inventory/reservations`; order-service never reads the count |
   | An order and its lines | order-service | `orders` | nobody yet (a notification service on Day 6) | `GET /api/orders/{orderNumber}`; later an event |
   | A reservation | inventory-service | `inventory` | order-service, to release it | it stores the reservation's **id** in `orders.orders.reservation_id`: an id, not a foreign key |

   (1) Nothing: the same text, by agreement. (2) A call to the catalogue per SKU, combined in memory; or,
   for a list, a read model kept up to date by events. The name on the order line is a copy on purpose and
   is not "current". (3) It can read and write every database, as `visibleDatabases` shows; next, a user per
   service with rights on its own database only.

   *Section 5, the business transaction.*

   | Step | Service | Effect | If it fails | To undo it |
   |---|---|---|---|---|
   | 1 | catalog | none (reads) | stop; nothing happened | nothing |
   | 2 | inventory | stock is reserved (its own local transaction) | stop; inventory rolled itself back | release the reservation |
   | 3 | pricing | none (computes) | **compensate step 2**, then fail | nothing |
   | 4 | order | order and closed cart stored (one local transaction) | the database rolls back; **compensate step 2** | not undone here |

   *Section 6, deployment.*

   | | In the course | In production |
   |---|---|---|
   | The unit | one executable JAR per service, with Tomcat inside | the same JAR, usually in a container image, one pipeline per service |
   | Processes, and who starts them | four JVMs on a laptop, started by `run.sh`, `run.cmd` or by hand; MySQL by Compose | several instances of each, started and restarted by a platform |
   | How a service finds another | a fixed address per service, `shopcentral.clients.*.base-url` | a registry or the platform's DNS: a second instance has no place in a fixed address |
   | Configuration | `application.yml` inside the JAR, overridden by environment variables | outside the JAR entirely: environment, a config server, a secrets store |
   | Alive? | `/actuator/health`, polled by the run script | `/actuator/health/liveness` and `/readiness`, asked by the platform |

   And honestly: one repository, one build and one release for all four today. Independent deployment is
   possible with this structure and not yet practised.

   *Section 7, the column "Here".* Communication: order-service calls the others directly over HTTP;
   nothing sits between them; the logic is `CheckoutFlow`. Contracts: resources and status codes,
   `application/problem+json` everywhere, the `.http` files and the Postman collection, no WSDL and no
   OpenAPI document. Data: four databases; order-service's `SkuInfo` is not the catalogue's `Product`.
   Transactions: local ones, and one compensation (`CheckoutFlow.compensate`). Governance: one small starter
   with the error contract and the request id; everything else per service. Deployment: four JARs, four
   processes. The honest question: the orchestration is the same job, in a different place: in a service,
   in Java, owned, tested and released by the team whose process it is, and not in a shared product that
   every team must go through.

   *Section 8.* The table "Gained, paid" at the end of the study notes.

6. **The acceptance criteria.** Walk the seven of the [feature brief](#feature-brief) with your neighbour as
   reviewer. For criterion 3 show the foreign-key query of Lab 2, for 6 send the failing request in front of
   them, for 7 run the `grep`.

7. **Commit**, if you work in Git: one commit per lab is ideal, and `docs/architecture.md` belongs in the
   first.

## Wrap-up: what you can now do

- Say what a service is, and what distinguishes microservices from the SOA of the 2000s: what is shared and
  where the logic sits.
- Name, for each web-service concept (description, format, fault, discovery, reliability, transactions,
  security, mediation), what carries it in a microservices system.
- Choose between HTTP with JSON, gRPC and messaging for a call, and say what OpenAPI, OAuth 2.0 and JWT are
  for.
- Draw a system's topology and read availability, latency and coupling off the drawing.
- Argue a service boundary with forces instead of taste, and recognise a cut that is too fine.
- Give a service its own database, with its own migrations, and say what replaces the join, the foreign key
  and the transaction.
- Order the steps of a business transaction across services, write a compensation, and make a failed
  compensation visible.
- Inject a failure to exercise the path that normally never runs.
- Carry one id through every service's calls and logs, and say where that mechanism ends (another thread).
- List what microservices cost, and say when a modular monolith is the better answer.

Three questions to take home: Which tables in your own system are read by more than one application, and
who would have to agree before a column is renamed? Which of your business transactions crosses a service
boundary, and what happens today when its second step fails? And if a customer reports a failed request at
10:14, how many log files do you open?

The four services stay as they are for Session 2. Leave them running, or stop them with `./stop.sh`
(`.\stop.cmd`); leave MySQL running.

## Next session

**D4-S2 · Service discovery with Eureka, load balancing and Feign.** The services find each other through a
registry. order-service knows the other three by `http://localhost:8081` and its neighbours today, which is
one fixed address per service and has no place for a second instance. Session 2 adds a discovery server,
registers the four services with it, starts a second catalog-service and watches a load-balanced client
alternate between the two, writes the same call with OpenFeign, and then stops an instance to see what a
dead one costs and for how long. Its starter is this session, finished.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `docker compose up`: `Bind for 127.0.0.1:3306 failed: port is already allocated` | Something else holds 3306. Stop it, or move the port for both sides: `MYSQL_PORT=13306 ./run.sh` (PowerShell: `$env:MYSQL_PORT=13306` first, then `.\run.cmd`). The tests need nothing changed. |
| A service: `Web server failed to start. Port 8084 was already in use` | Another process has the port, often yesterday's services: stop them in yesterday's folder. Or move the port with the service's variable (`INVENTORY_PORT=18084`); order-service must be started with the same variable to find it. |
| `run.sh` / `run.cmd`: `inventory-service did not start`, and its log says `Schema validation: missing table [reservation_lines]` | Lab 2 step 1 is missing or the table is misspelt. If the service has already started once with the wrong `V1`, also reset the `inventory` database, below. |
| inventory-service: `Migration checksum mismatch for migration version 1`, or `Detected failed migration to version 1` | `V1__inventory_schema.sql` was edited after it had been applied, or failed half way. Reset the `inventory` database, below. |
| inventory-service: `Detected applied migration not resolved locally: 3` | The service was started with the Challenge's `V3` file, which has since been deleted. Reset the `inventory` database, below. |
| **Resetting the `inventory` database only** | Stop inventory-service, then `docker compose exec mysql mysql -uroot -proot -e "drop database inventory; create database inventory character set utf8mb4 collate utf8mb4_0900_ai_ci"`, then start the service: Flyway applies both migrations from nothing. The other databases are not touched, and the user's rights on `inventory` survive the drop. All reservations are gone; orders that name one keep a dangling id, which is what an id without a foreign key allows. |
| Resetting everything | `./stop.sh`, `docker compose down -v`, `./run.sh`. Every database of the course on this machine is recreated and reseeded by the services. |
| `UnsupportedOperationException: TODO(lab-2.2)` (or `2.3`) in a `500` answer | A placeholder body is still there. The message is the step. |
| A checkout answers `503` with `"service":"inventory-service"` and `could not be reached` | inventory-service is not running, or runs on another port than order-service looks at. `GET http://localhost:8084/actuator/health`; with moved ports, check `INVENTORY_PORT` in the terminal that started order-service. |
| A checkout answers `404` with `Stock for SKU … was not found` | The catalogue knows the SKU and inventory has no stock row for it: a product created after the seed. Use a seeded SKU, or insert a row into `inventory.stock`. |
| A checkout answers `409 Only 0 of … available` for a SKU that had 40 | Reservations of placed orders are never consumed in this course, and every successful checkout adds to `reserved`. Reset the `inventory` database, or use another SKU. |
| A checkout answers `409` with a message about the daily limit | 25 orders in 24 hours for one e-mail address (`shopcentral.order.daily-limit`). Use another address in the request. Note the `COMPENSATED` entry it leaves: step 4 failed after step 2. |
| `X-Fail-At-Step: 3` has no effect, the order is placed | The header name is misspelt, or `shopcentral.checkout.fault-injection` is not `true` in the configuration order-service started with, or the JAR is older than Lab 3: stop, `--build`, start. |
| After Lab 3 the failing request answers `502` but `reserved` went up by three | The `try` of step 3 or the call to `compensate` is missing, or the old JAR is running. `CheckoutAcrossFourServicesTest` tells which. |
| Lab 4: `grep checkout-42` still finds lines in order-service only | The imports line of step 3 is missing, or not every service was rebuilt and restarted: the starter is inside each JAR. `./stop.sh`, `./run.sh --build`. |
| Lab 4: the search finds lines from before the restart as well | Services started by hand append to their log files. Delete the `logs` folder before starting, or use a new id. |
| `grep`/`findstr` finds nothing at all and there is no `logs` folder | The services were started by hand without `--logging.file.name=logs/<service>.log`; their log is in their terminal. Restart them with the argument. |
| Windows: `.\run.cmd --build` fails with `Failed to delete …\target\….jar` or `The process cannot access the file` | A service is still running and holds its JAR. `.\stop.cmd` first. If a window survives, close it by hand, or find the process with `netstat -ano | findstr :8084` and end it with `taskkill /PID <number> /F`. |
| Windows: `.\stop.cmd` leaves a service running | The scripts find a service by its window title or by the path of its JAR. A service started from another folder or with another command line matches neither: close its window, or use `netstat` and `taskkill` as above. |
| Windows: a service window closes at once and `logs\<service>.log` says `'java' is not recognized` | `java` is not on the `PATH` of the window that ran the script. Open a new terminal after installing the JDK, check `java -version`. |
| macOS, Linux: `./run.sh: Permission denied` | The copy lost the executable bit: `chmod +x run.sh stop.sh mvnw`. |
| Tests: `Could not find a valid Docker environment` | The Docker engine is not running, or Testcontainers cannot find it. **Colima:** from the terminal the build finds it by itself (a Maven profile switches on when `~/.colima/default/docker.sock` exists). For tests run **from the IDE**, set `DOCKER_HOST=unix://<your home>/.colima/default/docker.sock` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` in the run configuration. |
| `./mvnw verify -pl inventory-service` fails with `Could not find artifact com.shopcentral:shopcentral-starter` | `-am` is missing: the modules it needs are built in the same run, never installed. |
| PowerShell: `curl` prints an object, or fails on `-H` | `curl` is an alias there. Use `curl.exe`, the `http/` files or Postman. |
| The Mermaid drawing in `docs/architecture.md` shows as text | The preview of your IDE does not render Mermaid. GitHub does; or paste the block into <https://mermaid.live>. The drawing on paper is a full answer. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the session is in the `solution` folder on the `solution` branch, but parts of it only work once every lab is done. Session 2 starts from its own starter, so nothing is lost. |

<!-- /portal:hands-on-lab -->
