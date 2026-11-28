# ShopCentral's architecture, drawn

The artefact of D4-S1 Lab 1 ("architecture, not code"). It describes the system as it is after Day 4, Session 1 and marks
what the later days add. Every claim here can be checked in the repository; the last section says where.

## 1. The service map

```
                         shopper, Postman, the .http files
                                      |
                                      |  HTTP + JSON, errors as application/problem+json
                                      v
                           +---------------------+
                           |    order-service    |  carts, checkout, orders, order events
                           |        8083         |
                           +---------------------+
                             |        |        |
             step 1          | step 2 |        | step 3
   GET /api/stores/{key}     |        |        |  POST /api/pricing/quotes
   GET /api/variants/{sku}   |        |        |
                             v        |        v
              +-----------------+     |     +-----------------+
              | catalog-service |     |     | pricing-service |
              |      8081       |     |     |      8082       |
              +-----------------+     |     +-----------------+
                                      |  POST   /api/inventory/reservations
                                      |  DELETE /api/inventory/reservations/{id}   (compensation)
                                      v
                           +---------------------+
                           |  inventory-service  |
                           |        8084         |
                           +---------------------+

      MySQL 8.4, one server:   catalog      pricing      orders      inventory      (notification)
                               ^ owned by   ^ owned by   ^ owned by  ^ owned by
                               catalog-     pricing-     order-      inventory-
                               service      service      service     service
```

| Service | Owns (and nobody else writes or reads it) | Asks | Is asked by |
|---|---|---|---|
| `catalog-service` | stores, categories, products, variants; the supplier feed | nobody | order-service |
| `pricing-service` | a price per SKU and currency; the discount rules; quotes | nobody | order-service |
| `inventory-service` | stock per SKU; reservations | nobody | order-service |
| `order-service` | carts, orders, the order number, the audit trail of attempts | catalog, inventory, pricing | the shopper |

Still to come: `discovery-server` 8761 (D4-S2), `config-server` 8888 (Day 5), `api-gateway` 8080 and
`notification-service` 8087 (Day 6), ActiveMQ and Kafka for the order events (Day 7).

From Day 4, Session 2 the arrows of the map are resolved by name: each service registers with `discovery-server`
(8761), order-service asks its copy of the registry where `catalog-service` is, and there may be more than one
answer. The map stays the same; `docs/discovery.md` has the registry's side of it.

## 2. Topology

**Today: a hub.** Three services are leaves: they answer and call nobody. One service, order-service,
orchestrates: it knows the order of the steps of a checkout and calls the others one after the other,
synchronously. The dependency graph has no cycle and its depth is one.

What that buys and costs:

- A read of the catalogue or of a price needs one service to be up. A checkout needs all four.
  If each is up 99.5% of the time, a checkout that needs four of them works about 98% of the time
  (0.995⁴ ≈ 0.980): availability multiplies along a synchronous chain. Day 5 (timeouts, retries, circuit
  breakers) is about not making that worse than it has to be.
- The time of a checkout is the sum of its calls. The `http.requests` log lines show it: the line of
  order-service's `POST /api/orders` carries the total, the lines of the other three their share of it (the
  first checkout after a start measured about 1.4 s here, on four cold JVMs).
- The knowledge of the process is in one place (`CheckoutFlow`), which makes it readable and testable, and
  makes order-service the service that changes whenever the process does.

**Later.** The gateway (Day 6) puts a single entry point in front of all four; the hub stays. The order events
(Day 7) add the other style: order-service announces `OrderPlaced` to a queue and does not know who listens
(notification-service). That is choreography beside orchestration, and it is asynchronous: a listener that is
down delays a confirmation mail, not a checkout.

## 3. Granularity: why these four

A boundary is drawn where things change for different reasons and at a different pace, and where a team could
own what is inside:

| Service | Changes when … | Read or write heavy | Its data is consistent … |
|---|---|---|---|
| catalog | merchandising adds or describes products; a supplier sends a feed | read | inside one product with its variants |
| pricing | commercial rules change: prices, promotions, discount rules | read | inside one quote (nothing is stored per quote) |
| inventory | stock moves: a reservation, a release, a delivery | write, contended | inside one reservation with all its lines |
| order | the checkout process changes; an order is placed | write | inside one order with its lines and its cart |

Tests of the cut, applied:

- **Too coarse?** "Catalog and pricing in one service" would put a price next to its product, which is
  convenient, and would mean every change to a discount rule is a release of the product catalogue. They were
  separate modules from the first day for that reason.
- **Too fine?** "A service for stores" or "a service for variants" would split things that are always read
  together and must be consistent together: a variant without its product means nothing. A sign of a cut that
  is too fine is a transaction that wants to span it. Product and variants are one transaction; so are order
  and order lines; so are cart and order at checkout (`OrderRecorder.record`).
- **The cut that hurts** is the one a business transaction crosses: a checkout needs stock *and* an order.
  That is section 5.

Nothing here says "micro" means small in lines of code. catalog-service is the largest of the four and is one
service because it is one thing.

## 4. Database scope

One MySQL server, five databases, one per service (`docker/mysql/01-databases.sql`). Each service has its own
Flyway migrations and its own `flyway_schema_history`, connects to its own database only, and reports it
(`/actuator/health/serviceDatabase`).

- **No shared tables, no cross-database joins, no foreign key that leaves a database.** `inventory.stock.sku`,
  `pricing.prices.sku` and `orders.order_lines.sku` hold the same text as `catalog.variants.sku`, and nothing
  in MySQL ties them together. A service that needs another's data asks its API.
- **Copies instead of references.** An order line stores the product's name as it was when the order was
  placed. That is not redundancy to clean up: the order must read the same after the product is renamed.
- **What is lost:** the join (`orders` with product names is now a call per SKU), the foreign key (inventory
  can hold stock for a SKU the catalogue never had; the test `aSkuIsOnlyTextTheCatalogueIsNotAsked` shows it),
  and the transaction across services (section 5).
- **What is gained:** a service can change its schema without asking anyone, and a slow query in one database
  is one team's problem.

One server for five databases is a choice for a laptop and for a first production: the boundary is logical,
enforced by convention and by one test (`DatabasePerServiceTest.noMigrationOfAnyServiceNamesAnotherServicesDatabase`),
not by the network. In this course every service even uses the same MySQL user, which could read every
database; the comment in `01-databases.sql` says so. The next step in a real system is a user per service
with rights on its own database only; a server per service comes when one service's load demands it.

## 5. A business transaction across services

A checkout writes in two databases: a reservation in `inventory`, an order in `orders`. There is no
transaction over both. `CheckoutFlow` replaces it with an order of steps and a compensation:

| Step | Service | Effect | If it fails | To undo it |
|---|---|---|---|---|
| 1 | catalog | none (reads) | stop; nothing happened | nothing |
| 2 | inventory | stock is reserved (its own local transaction) | stop; inventory rolled itself back | release the reservation |
| 3 | pricing | none (computes) | **compensate step 2**, then fail | nothing |
| 4 | order | order and closed cart stored (one local transaction) | the database rolls back; **compensate step 2** | (not undone here) |

Reads that can refuse come first, so most failures cost nothing. The compensation is itself a remote call and
can fail; then the reservation is logged and recorded as `STRANDED` for a person to release. Between step 2
and step 4 the stock is held for an order that does not exist yet: the system is consistent *eventually*, not
at every moment. This is the saga pattern in its simplest form, orchestrated, with one compensation; Day 5
adds timeouts and retries to it (which is why reserving and releasing are safe to repeat), Day 8 expresses
the flow as a Camel routing slip.

## 6. Deployment view

**In the course**

```
one laptop
  JVM  catalog-service.jar     :8081      \
  JVM  pricing-service.jar     :8082       |  ./run.sh or run.cmd; ports from CATALOG_PORT, PRICING_PORT, …
  JVM  inventory-service.jar   :8084       |
  JVM  order-service.jar       :8083      /
  Docker Compose (project sbmc)
    mysql:8.4                  :3306   volume mysql-data, five databases
```

Each service is one executable JAR with an embedded Tomcat: no application server to install, and the unit
that is built is the unit that runs. A service finds the others through three properties
(`shopcentral.clients.*.base-url`), which is a fixed address per service; that is what D4-S2 replaces with a
registry, because a second instance of catalog-service has no place in a fixed address.

**In production, the same shape with more boxes**

- Each service is deployed, scaled and restarted on its own: its own pipeline, its own version, several
  instances behind a load balancer. `/actuator/health/liveness` and `/readiness` are what the platform asks.
- Configuration comes from outside the JAR (environment variables today, a config server on Day 5).
- A service must start and stay up when another is down, and must stay compatible with the version of the
  other services that is running now, not the one in the same commit. An API change is therefore made in two
  releases: add the new, then remove the old.
- The price is what this repository already shows in small: four processes to start, four logs to read (hence
  one correlation id), four health endpoints, and a checkout that can fail half way.

## 7. SOA and microservices, applied to this system

Both cut a system into services with contracts. They differ in what is shared and where the intelligence sits.

| | Classic SOA, as it was commonly built | Microservices, as ShopCentral is built | Here |
|---|---|---|---|
| Scope | the enterprise: services reused across applications | one application, cut into services that are released separately | four services of one shop |
| Communication | an enterprise service bus routes, transforms and orchestrates | "smart endpoints, dumb pipes": plain HTTP; the logic is in the services | `CheckoutFlow` in order-service; nothing between the services but HTTP |
| Contracts | WSDL and XSD, SOAP envelopes, WS-* standards (WS-Security, WS-ReliableMessaging, WS-AtomicTransaction) | HTTP's own semantics, JSON, a problem document for errors (RFC 9457); OpenAPI where a formal contract is wanted | `.http` files and the Postman collection as the working contract; `ProblemDetail` everywhere |
| Data | often one shared database, or a canonical data model for all | a database per service, a model per service | five databases; `SkuInfo` in order-service is not catalog's `Product` |
| Transactions | distributed (two-phase commit, WS-AtomicTransaction) | local transactions and compensation | section 5 |
| Governance | central: one team owns the bus and the canonical model | per service: a team owns one service end to end | one starter with the few rules all share |
| Deployment | several services in one application server, released together | one process per service, released alone | four JARs |

**How microservices implement the web-service concepts.** The concepts did not go away; the standards that
carried them were replaced by simpler means:

| Concept | SOAP world | Here |
|---|---|---|
| Service description | WSDL | the controller's mappings; `GET /actuator/mappings`; the `.http` files |
| Message format | XML with a schema | JSON, read into records that ignore what they do not need |
| Operation | an RPC-style operation in a SOAP body, always POST | a resource and an HTTP method (`PUT /api/carts/{id}/lines/{sku}`) |
| Fault | SOAP Fault | an HTTP status and `application/problem+json` |
| Discovery | UDDI | fixed addresses today; Eureka in D4-S2 |
| Reliability | WS-ReliableMessaging | timeouts, retries and idempotent operations (Day 5); a broker (Day 7) |
| Transactions | WS-AtomicTransaction | compensation (`CheckoutFlow.compensate`) |
| Security | WS-Security | TLS and tokens at the edge (outside this course's scope) |
| Mediation, routing | the ESB | a gateway that only routes (Day 6); Camel inside a service where integration needs it (Days 7 and 8) |

Protocols and standards in use: HTTP/1.1, JSON, RFC 9457 problem details, the `X-Request-Id` header as a
correlation id (a convention; W3C Trace Context is the standard a tracing system would use), JDBC and SQL
inside each service. To come: Eureka's REST registry protocol, JMS (ActiveMQ) and the Kafka protocol.

An honest reading of the table: ShopCentral's order-service orchestrates, which is the job an ESB had. The
difference is where that logic lives and who owns it: in a service, in Java, tested and released with the
team's own code, not in a shared product configured by another team.

## 8. Is it worth it? (for the topic without a lab)

Compared with the single application of Day 3, Session 1, which did the same business:

| Gained | Paid |
|---|---|
| Each part can be released, scaled and restarted alone | Four processes, four logs, four health checks to run and watch |
| A fault in pricing no longer takes the catalogue down | A checkout now fails if any of four is down, and can fail half way |
| A schema belongs to one service | No join, no foreign key, no transaction across services |
| A boundary the compiler could not enforce is now enforced by the network | A method call became an HTTP call: slower, and it can time out |
| Teams can own a service end to end | Shared rules need a starter, and discipline about what goes into it |

The primary benefit is independent change: of code, of data and of load. The single application is the better
choice for as long as one team can understand it and one release schedule fits everybody. The modules of
Days 1 to 3 were cut the same way the services are, which is why the split moved folders instead of
untangling them; that order of work (boundaries first, processes later) is the transferable lesson.

## 9. Where to check each claim

| Claim | Look at |
|---|---|
| The order of the steps and the compensation | `order-service/…/checkout/application/CheckoutFlow.java`; `CheckoutAcrossFourServicesTest` |
| No shared tables | `DatabasePerServiceTest` in inventory-service; each service's `db/migration` |
| One error contract, one request id | `shopcentral-starter`; `docs/modules.md` |
| Own model per service | `order-service/…/catalog/domain/SkuInfo.java` against `catalog-service/…/product/domain/Product.java` |
| One request across four logs | `order-service/http/checkout.http`, then `grep checkout-42 logs/*.log` |
