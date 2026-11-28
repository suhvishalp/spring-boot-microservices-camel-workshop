# ShopCentral's architecture, drawn

Lab 1 of Day 4, Session 1: architecture, not code. You complete this document from what is in the repository.
Every cell marked `?` is yours; the cells that are filled in show the level of detail that is wanted. Work in
pairs. An answer counts when you can name the file that proves it.

Where to look: `docs/modules.md`, each service's `src/main/resources/application.yml` and `db/migration/`,
`docker/mysql/01-databases.sql`, `compose.yaml`, `run.sh` or `run.cmd`, and in order-service the packages
`catalog`, `pricing` and `inventory` (the clients) and `checkout/application/CheckoutFlow.java`.

## 1. The service map

Complete the table, then the drawing. inventory-service is in the repository and joins the running system in
Lab 2; draw it as it will be.

| Service | Port | Owns (and nobody else writes or reads it) | Asks | Is asked by |
|---|---|---|---|---|
| `catalog-service` | 8081 | stores, categories, products, variants; the supplier feed | nobody | order-service |
| `pricing-service` | ? | ? | ? | ? |
| `inventory-service` | ? | ? | ? | ? |
| `order-service` | ? | ? | ? | ? |

The drawing: one box per service, one cylinder per database, one arrow per kind of call, labelled with the
method and the path. On paper is as good as in Mermaid. Three lines are given; the rest are yours.

```mermaid
flowchart TD
    shopper([shopper, Postman, the .http files])
    order[order-service<br/>8083]
    catalog[catalog-service<br/>8081]
    pricing[pricing-service<br/>8082]
    inventory[inventory-service<br/>8084]
    catalogdb[(catalog)]
    pricingdb[(pricing)]
    ordersdb[(orders)]
    inventorydb[(inventory)]

    shopper -->|"POST /api/orders"| order
    order -->|"GET /api/stores/{key}"| catalog
    catalog --- catalogdb
```

## 2. Topology

Answer each in one or two lines.

1. Which services call other services, and which only answer? What is the longest chain of calls?
   `?`
2. Which services must be up for `GET /api/products` to answer? Which for a checkout?
   `?`
3. If each service is up 99.5% of the time, how often can a checkout work? (Multiply.)
   `?`
4. Where is the knowledge of the checkout's steps: in one place or spread out? Name the class.
   `?`

## 3. Granularity: why these four

| Service | Changes when … | Read or write heavy | Its data must be consistent … |
|---|---|---|---|
| catalog | merchandising adds or describes products; a supplier sends a feed | read | inside one product with its variants |
| pricing | ? | ? | ? |
| inventory | ? | ? | ? |
| order | ? | ? | ? |

Two tests of the cut. Answer each in a line.

- Too coarse? What would it cost to put catalog and pricing into one service?
  `?`
- Too fine? What would go wrong with a service of its own for variants?
  `?`

## 4. Database scope

| Data | The one service that owns it | Database | Who else needs it | How they get it |
|---|---|---|---|---|
| A product's name | catalog-service | `catalog` | order-service, for an order line | `GET /api/variants/{sku}`, and a **copy** in `orders.order_lines.name` |
| The price of a SKU | ? | ? | ? | ? |
| The stock of a SKU | ? | ? | ? | ? |
| An order and its lines | ? | ? | ? | ? |
| A reservation | ? | ? | ? | ? |

1. The column `sku` appears in four databases. What ties the four together in MySQL?
   `?`
2. "Show me every order with the product's current name" was one `JOIN` in a single database. What is it now?
   `?`
3. All four services connect with the same MySQL user. What does that user allow that the design forbids, and
   what would the next step be in a real system?
   `?`

## 5. A business transaction across services

Leave this table until Lab 3; you complete it there.

| Step | Service | Effect | If it fails | To undo it |
|---|---|---|---|---|
| 1 | catalog | none (reads) | stop; nothing happened | nothing |
| 2 | ? | ? | ? | ? |
| 3 | ? | ? | ? | ? |
| 4 | ? | ? | ? | ? |

## 6. Deployment view

| | In the course | In production |
|---|---|---|
| The unit that is deployed | one executable JAR per service, with Tomcat inside | ? |
| How many processes, and who starts them | ? | ? |
| How a service finds another | ? | ? |
| Where configuration comes from | ? | ? |
| What tells you a service is alive | ? | ? |

## 7. SOA and microservices, applied to this system

The first two columns are the textbook. The third is ShopCentral: say what it does, and where you saw it.

| | Classic SOA, as it was commonly built | Microservices | Here |
|---|---|---|---|
| Scope | the enterprise: services reused across applications | one application, cut into services that are released separately | four services of one shop |
| Communication | an enterprise service bus routes, transforms and orchestrates | smart endpoints, dumb pipes: plain HTTP, the logic is in the services | ? |
| Contracts | WSDL and XSD, SOAP envelopes, WS-* standards | HTTP's own semantics, JSON, problem details; OpenAPI where a formal contract is wanted | ? |
| Data | often one shared database, or a canonical data model for all | a database per service, a model per service | ? |
| Transactions | distributed: two-phase commit, WS-AtomicTransaction | local transactions and compensation | ? |
| Governance | central: one team owns the bus and the canonical model | per service: a team owns one service end to end | ? |
| Deployment | several services in one application server, released together | one process per service, released alone | ? |

One honest question to finish: order-service orchestrates the checkout, which is the job an ESB had. What is
the difference?
`?`

## 8. Is it worth it?

Leave this until the end of the session. Compared with the single application of Day 3, Session 1, which did
the same business: three things gained, three things paid.

| Gained | Paid |
|---|---|
| ? | ? |
| ? | ? |
| ? | ? |
