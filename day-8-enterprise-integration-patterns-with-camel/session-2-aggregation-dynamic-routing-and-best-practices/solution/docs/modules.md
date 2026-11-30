# The modules, and where shared code lives

From `d3-s2` the build has one module per service and two that are not services.

```
pom.xml                  the parent: versions, the BOMs, the list of modules
shopcentral-starter/     what every service shares at run time
shopcentral-testing/     what every service's tests share (scope test)
catalog-service/         com.shopcentral.catalog.*    8081   database catalog
pricing-service/         com.shopcentral.pricing.*    8082   database pricing
order-service/           com.shopcentral.order.*      8083   database orders
inventory-service/       com.shopcentral.inventory.*  8084   database inventory   (from d4-s1)
discovery-server/        com.shopcentral.discovery    8761   no database          (from d4-s2)
config-server/           com.shopcentral.config       8888   no database          (from d5-s2)
notification-service/    com.shopcentral.notification 8087   database notification (from d6-s2)
api-gateway/             com.shopcentral.gateway      8080   no database          (from d6-s1)
feed-agent/              com.shopcentral.feedagent    none   no database          (from d8-s2; Camel Main, no Spring)
config-repo/             not a module: the configuration files the config server serves (from d5-s2)
```

From `d5-s2` a service's `application.yml` holds only what it must know before it can ask the config server
(its name, the server's address, fail-fast and retry) and what belongs to its code (port, database URL, JPA);
everything else is in `config-repo/`, see `docs/configuration.md`. `config-server` does not use
`shopcentral-starter` either.

`api-gateway` (from `d6-s1`) is a servlet application and does use `shopcentral-starter`: it gets the request
id filter, the error contract and the request id on the calls it forwards, like a service. Its packages are
`routes` and `filter`, not the four roles: it has no domain. See `docs/gateway.md`.

`discovery-server` does not use `shopcentral-starter`: it serves no API of ours, so it needs neither the error
contract nor the request id.

Each service is one Spring Boot application whose main class is in `com.shopcentral.<service>`, so its component
scan covers its own packages and nothing else. Inside, the packages are
`com.shopcentral.<service>.<feature>.<role>` with the roles `api`, `application`, `domain`, `infrastructure`.
Each has its own `src/main/resources/db/migration` (Flyway), `application.yml`, `http/` folder and tests.

## What happened to `shared`

Before the split, `com.shopcentral.shared` was a package every module used. Three services cannot share a
package, so each thing in it had to go somewhere:

| Was in `shared` | Now | Why |
|---|---|---|
| `shared.api.ApiExceptionHandler` | `shopcentral-starter`, registered by auto-configuration | One error contract for the whole system is a rule, and a rule that is copied drifts. |
| `shared.domain.NotFoundException`, `ConflictException`, `InvalidRequestException`, and the new `UpstreamException` | `shopcentral-starter` | They are the vocabulary of that error contract: the handler maps them to 404, 409, 400 and 502/503/504. |
| `shared.domain.Money`, `PageResult` | `shopcentral-starter` | Two value types that are part of the wire format of every API (`{"currencyCode", "centAmount"}`, the page). No behaviour that belongs to one service. |
| `ServiceDatabaseHealthIndicator` (D3-S1) | `shopcentral-starter`, auto-configured when the service has a `JdbcTemplate` and sets `shopcentral.database.name` | Every service has one database and should say which. |
| `RequestIdFilter` and its properties | `shopcentral-starter` (there since D1-S2) | |
| `SeedFile` | pricing-service (`pricing.shared.infrastructure`), and a copy in `shopcentral-testing` for the fakes | Only pricing reads a seed file at run time (the promotions). |
| `BeanInitializationLogger`, `ShopCentralConfiguration` | gone; the `Clock` bean is in order-service | Day 1 teaching aids of the single application. |

The packages kept their names (`com.shopcentral.shared.domain`, `com.shopcentral.shared.api`), so no import
changed in the services. They are not scanned by any service; the handler arrives as a bean of
`ShopCentralAutoConfiguration`.

From `d4-s1` the starter also sends the request id on: `ShopCentralClientAutoConfiguration` adds
`RequestIdPropagationInterceptor` to every `RestClient.Builder` and `RestTemplateBuilder` Spring Boot hands out,
and `RequestIdFilter` writes one `http.requests` log line per answered request.

From `d4-s2`: `ServedByFilter` (the header `X-Served-By: <service>:<port>` on every answer) and
`ShopCentralFeignAutoConfiguration` (the request id on Feign calls, which do not pass a `RestClient`).

## What is deliberately not shared

- **No shared domain model.** order-service does not use catalog-service's `Product` or pricing-service's
  `Quote`. It has its own small records for what it reads from their answers (`StoreInfo`, `SkuInfo`,
  `PriceQuote`), and ignores every field it does not need. A change to a `Product` is then a change to one
  service; with a shared class it would be a release of three.
- **No shared client library.** The clients of a service live in the service that calls
  (`order.catalog.infrastructure`, `order.pricing.infrastructure`), behind ports in its own `domain` package.
- **No shared tables, no shared migrations.** One database per service, one `flyway_schema_history` per database.

The starter is therefore small on purpose: cross-cutting, technical, and the same for every service. The test
to apply before adding to it: "would two services have to be released together if this changed?" If yes, it
does not belong there.

## `shopcentral-testing`

`MySql.forDatabase("orders")` (the MySQL 8.4 container, set up by `docker/mysql/01-databases.sql`), `Http` (a
small client that parses JSON), `ApiCollections` (checks that every request of a service's `.http` files and
of its Postman folder has a handler), `SeedFile`, and WireMock as a dependency. Services depend on it with
`<scope>test</scope>`. Each service has a `testing` package of its own with its meta-annotation
(`@CatalogServiceTest`, `@PricingServiceTest`, `@OrderServiceTest`), which starts the service once for all the
test classes that carry it.
