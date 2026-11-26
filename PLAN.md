# The plan: eight half-days, sixteen sessions

This file is the source of truth for scope and order. Change it first, then the sessions.

## The day

Every day runs 09:00 to 14:00 with three breaks of 15 minutes.

| Time | Block |
|---|---|
| 09:00 – 09:10 | Opening: where the system is, what today adds |
| 09:10 – 10:10 | Session 1, part 1 |
| 10:10 – 10:25 | Break |
| 10:25 – 11:25 | Session 1, part 2 |
| 11:25 – 11:40 | Break |
| 11:40 – 12:40 | Session 2, part 1 |
| 12:40 – 12:55 | Break |
| 12:55 – 13:45 | Session 2, part 2 |
| 13:45 – 14:00 | Checkpoint: the system verified end to end on every machine, questions, reading for tomorrow |

Session 1 is 120 minutes and Session 2 is 110 minutes. In each, the trainer teaches a topic from the study
notes for a few minutes and the group then does its lab; lab minutes are in brackets below.

## The system

ShopCentral, an online store that sells in several categories. It starts as a plain-Java backend with
hand-written wiring, becomes one Spring Boot application, is split into services, and gets Camel routes.

| Service | Owns | Port | Database (MySQL 8.4) |
|---|---|---|---|
| `catalog-service` | Stores, categories, products, variants; the supplier feed (Camel) | 8081 | `catalog` |
| `pricing-service` | Prices and discount rules | 8082 | `pricing` |
| `order-service` | Carts, checkout, orders; order events (Camel) | 8083 | `orders` |
| `inventory-service` | Stock and reservations | 8084 | `inventory` |
| `notification-service` | Order confirmations; receives order events (Camel) | 8087 | `notification` |
| `api-gateway` | The single entry point | 8080 | none |
| `config-server` | Configuration from a Git repository | 8888 | none |
| `discovery-server` | Eureka registry | 8761 | none |

Infrastructure in containers: MySQL 3306 (one server, one database per service, no cross-service tables),
Redis 6379 (gateway rate limiting), ActiveMQ 61616 with its console on 8161, Kafka 9092.

Until Day 4 the single application runs on 8080.

## The sessions

Codes are `D<day>-S<session>`. Lab minutes may move by five when a session is written; topics may not.

### Day 1 · Spring Core and Spring Boot

**D1-S1 · The plain-Java backend and the Spring container** (120)
The hand-written wiring becomes a Spring application.
- Lab 1 The plain-Java backend: run it, read the composition root, write the register of what was built by hand (15)
- Lab 2 The container: `ApplicationContext`, `@Configuration` and `@Bean`, `@Component` and scanning (25)
- Lab 3 Injection: constructor or field `@Autowired`, `@Primary` and `@Qualifier`, a `List` and a `Map` of beans for the discount-rule chain (30)
- Lab 4 Scopes, and the stateful-singleton bug (15)
- Lab 5 The bean lifecycle: callbacks, post-processors and what runs when (20)

**D1-S2 · Spring Boot: starters, auto-configuration and configuration** (110)
The Spring application becomes a Spring Boot application.
- Lab 1 Add Boot: the parent, starters, `@SpringBootApplication` taken apart into `@EnableAutoConfiguration`, `@ComponentScan` and `@Configuration` (20)
- Lab 2 Auto-configuration and opinionated defaults: delete what Boot now provides, read the conditions report, override a bean (25)
- Lab 3 Customising configuration: `application.yml`, profiles, `@ConfigurationProperties` (20)
- Lab 4 Spring Initializr and the Maven build: a multi-module project, the web starter and the data starter on MySQL (20)
- Lab 5 A starter of your own (15)
- Topic without a lab: the data starter on Oracle (driver, dialect, sequences), compared with MySQL

### Day 2 · REST APIs and Spring Data JPA

**D2-S1 · REST APIs with Spring MVC** (120)
The catalogue gets a REST API with one error contract.
- Lab 1 Spring MVC under REST: `DispatcherServlet`, handler mapping, message converters, `@RestController`, `@RequestBody`, `@ResponseBody` (15)
- Lab 2 Resource design: URIs, GET, POST, PUT and DELETE, idempotency, status codes (15)
- Lab 3 Product CRUD with `ResponseEntity`, `Location`, `204` and `404` (30)
- Lab 4 Validation, and one error contract with `ProblemDetail` (25)
- Lab 5 Testing with Postman and `.http` files: a collection that grows with the course (15)

**D2-S2 · Spring Data JPA on MySQL** (110)
The catalogue moves into a database with migrations.
- Lab 1 JPA, Hibernate and Spring Data: the first `@Entity`, `@Id`, `@GeneratedValue`, `@Column`, `@Enumerated`, `@Embedded` (20)
- Lab 2 Flyway migrations and seed data (15)
- Lab 3 `JpaRepository`, derived queries, `@Query`, paging and projections (25)
- Lab 4 REST with JPA: the product API served from the database (20)
- Lab 5 A first relationship: `@ManyToOne` and `@OneToMany` (15)

### Day 3 · Relationships, Actuator, transactions and REST clients

**D3-S1 · Relationships and Actuator** (120)
The data model is completed and the application reports on itself.
- Lab 1 `@ManyToMany`, the owning side, cascade and orphan removal (20)
- Lab 2 The N+1 problem, caught in the SQL log and fixed (25)
- Lab 3 Actuator: introduction, exposing and configuring endpoints, health groups, `info` (25)
- Lab 4 Customising Actuator: a health indicator and an endpoint of your own (20)
- Lab 5 Metrics for one request, read from `/actuator/metrics` (10)

**D3-S2 · Transactions and REST clients** (110)
Orders arrive, and the services start calling each other.
- Lab 1 Carts and orders: `@Transactional`, rollback rules, propagation (25)
- Lab 2 Two tabs, one cart: optimistic locking with `@Version` (20)
- Lab 3 REST clients: `RestClient` with content-type and accept headers, timeouts and error mapping; `RestTemplate` for reading existing code (25)
- Lab 4 Declarative clients with `@HttpExchange` (15)
- Lab 5 Three services, `pricing`, `catalog` and `order`, calling each other (10)
- Topic without a lab: an overview of web services, SOAP and REST

### Day 4 · Microservices architecture and service discovery

**D4-S1 · Microservices architecture, applied** (120)
ShopCentral's boundaries are drawn, and a checkout crosses four services.
- Lab 1 Architecture, not code: SOA and microservices, how microservices implement web-service concepts, protocols and standards, topology, granularity, database scope and deployment, drawn for ShopCentral (25)
- Lab 2 A database per service: the inventory service joins, and no table is shared (20)
- Lab 3 Checkout across four services: the order of the calls, what happens when step three fails, a manual compensation (30)
- Lab 4 Correlation ids across calls and logs (20)
- Topic without a lab: advantages, disadvantages and primary benefits of microservices

**D4-S2 · Service discovery with Eureka, load balancing and Feign** (110)
The services find each other through a registry.
- Lab 1 The discovery server with `@EnableEurekaServer` (15)
- Lab 2 Eureka clients: services register with `@EnableDiscoveryClient` (15)
- Lab 3 Client-side load balancing: a `@LoadBalanced` client across two catalogue instances, and configurable load-balancing rules (25)
- Lab 4 The Feign proxy: the same call with OpenFeign, and service discovery with Feign (20)
- Lab 5 Fault tolerance, first contact: health, heartbeats, self-preservation, and what a dead instance costs (20)

### Day 5 · Resilience and central configuration

**D5-S1 · Fault tolerance with Resilience4j** (120)
The system survives a slow or failing inventory service.
- Lab 1 Break it on purpose: latency and failures injected into the inventory service (10)
- Lab 2 Timeouts everywhere, and why they come first (15)
- Lab 3 Retries with backoff and jitter; idempotency keys so a retried POST is safe (25)
- Lab 4 The circuit breaker pattern and fallbacks with Resilience4j, watched in Actuator (30)
- Lab 5 Bulkheads and rate limiters; checkout degrades gracefully (20)

**D5-S2 · Spring Cloud Config** (110)
Every service reads its configuration from one Git repository.
- Lab 1 The config server backed by a Git repository: one file per service per profile (25)
- Lab 2 The client side: `spring.config.import`, profiles, fail-fast and retry (20)
- Lab 3 Encrypted secrets, and what never goes into Git (20)
- Lab 4 Refresh at runtime with `@RefreshScope` (25)

### Day 6 · The API gateway and the system end to end

**D6-S1 · Spring Cloud Gateway** (120)
One gateway becomes the single entry point.
- Lab 1 Routes, declared in configuration: predicates on path, method, header and query, `lb://` URIs (30)
- Lab 2 Filters: path rewriting, headers and request ids (25)
- Lab 3 A custom global logging filter (25)
- Lab 4 The same routes in Java, and when to prefer which (15)

**D6-S2 · The edge and the whole system** (110)
The system is finished and traced end to end before Camel arrives.
- Lab 1 CORS once, at the edge (15)
- Lab 2 Rate limiting with Redis (25)
- Lab 3 A circuit breaker and fallback at the gateway (15)
- Lab 4 One request followed from the gateway to the database, by its request id (30)
- Lab 5 Where Camel will plug in: the supplier feed and the order events, read in the code (10)

### Day 7 · Apache Camel: routes, files and messaging

**D7-S1 · Getting started with Apache Camel** (120)
The supplier feed flows from a folder into the catalogue.
- Lab 1 Camel and enterprise integration: the first route in a Spring Boot service; terminology and architecture (context, routes, endpoints, exchanges, components) (25)
- Lab 2 Spring beans for transformation, and processors (25)
- Lab 3 A file route for the supplier feed (20)
- Lab 4 Unmarshalling JSON and XML into Java beans, and transforming after unmarshalling (30)

**D7-S2 · Messaging with Camel: ActiveMQ, Kafka and HTTP** (110)
Order events move between two services.
- Lab 1 ActiveMQ as a Docker container; a sender route in the order service (20)
- Lab 2 A receiver route in the notification service; the JSON message unmarshalled to a bean and processed (20)
- Lab 3 An XML message on the same queue (10)
- Lab 4 Sending and receiving on Kafka with Camel (25)
- Lab 5 Calling the catalogue's REST API from a route (20)

### Day 8 · Enterprise integration patterns with Camel

**D8-S1 · Routing and transformation patterns** (120)
The feed is routed by its content.
- Lab 1 Choice and the Simple language (25)
- Lab 2 Reusable endpoints with `direct`, and complex deciders as beans (20)
- Lab 3 Pipeline and multicast (20)
- Lab 4 Content-based routing and the splitter on the supplier feed (30)

**D8-S2 · Aggregation, dynamic routing and best practices** (110)
The patterns are applied to the checkout, and the routes are made fit for production.
- Lab 1 Aggregation: the split feed reassembled, with completion rules (25)
- Lab 2 The routing slip on the checkout flow (15)
- Lab 3 Dynamic routing (20)
- Lab 4 Best practices: dynamic configuration, stand-alone Camel or inside Spring Boot, logging and error handling (20)
- Lab 5 Testing a route (15)

## Coverage of the requested outline

| Requested | Where |
|---|---|
| Day 1: Spring introduction, dependency injection, `@Component`, auto-wiring, `@Autowired`, collections, `@Configuration` | D1-S1 |
| Day 1: why Boot, set-up, opinionated defaults, Initializr, custom configuration, Maven build, `@SpringBootApplication`, `@EnableAutoConfiguration`, `@ComponentScan`, starters, web starter | D1-S2 |
| Day 1: data starter with Oracle | D1-S2 Lab 4 on MySQL; Oracle as a study-notes topic |
| Day 2: Actuator introduction, configuration and customisation of endpoints | D3-S1 |
| Day 2: databases with JPA and Spring Data, common JPA annotations, REST with JPA | D2-S2, D3-S1 |
| Day 2: Spring MVC project, common annotations, REST, `@RestController`, `@RequestBody`, `@ResponseBody`, GET/POST/PUT/DELETE, Postman | D2-S1 |
| Day 2: REST clients, `RestTemplate`, content-type and accept headers | D3-S2 |
| Day 2: microservices with Spring Boot, overview of web services | D3-S2 |
| Day 3: SOA and microservices, web-service concepts, protocols and standards, topology, granularity, database scope, deployment, advantages and disadvantages, primary benefits | D4-S1 |
| Day 3: Spring Cloud, Eureka server and client, `@EnableEurekaServer`, `@EnableDiscoveryClient`, Feign proxy, discovery with Feign, fault tolerance, load-balancing rules | D4-S2 |
| Day 4: circuit breaker pattern, Resilience4j | D5-S1 |
| Day 4: Spring Cloud Config, profiles, Git repository | D5-S2 |
| Day 4: API gateway, Spring Cloud Gateway, filters, a logging filter, declarative predicates, methods and URLs | D6-S1 |
| Day 5: first thirteen Camel items, through HTTP calls from a route | D7-S1, D7-S2 |
| Day 5: choice and Simple through best practices | D8-S1, D8-S2 |

Added beyond the request: the bean lifecycle, a starter of one's own, one error contract, Flyway, the N+1
problem, transactions and locking, timeouts and retries before the circuit breaker, encrypted configuration,
rate limiting, a traced end-to-end review, and testing a Camel route.
