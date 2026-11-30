# Apache Camel in ShopCentral

Days 7 and 8. This file grows with the tags `d7-s1` to `d8-s2`: the words as they are used here, every route
with its endpoints, and where each requested topic is covered. `docs/camel-seams.md` is the reading from the
day before: the two places Camel plugs into, and why they were built as seams.

## 1. Terminology and architecture, as used here

Camel is an integration framework: it moves messages between systems that do not know each other and changes
them on the way. The patterns it implements have names (Enterprise Integration Patterns: content-based
router, splitter, aggregator, routing slip, …), and the names are the method names of its DSL.

| Word | What it is | Where to see it |
|---|---|---|
| **CamelContext** | Camel's container, one per application: it holds the routes, the components and the type converters, and starts and stops them. Spring Boot creates it (`camel-spring-boot-starter`) beside the `ApplicationContext`; Camel finds beans in Spring's context and properties in Spring's `Environment`. | The log at start-up: `Apache Camel 4.23.0 (camel-1) started`; `GET /actuator/camelroutes`; `FirstRouteTest` |
| **Route** | One path a message takes: from one consumer endpoint through a number of steps. It has an id and can be started and stopped by itself. | `FeedInboxStatusRoute`: `feed-inbox-status` |
| **RouteBuilder** | A class whose `configure()` describes routes with the Java DSL. It runs once, at start-up; it builds the route and is not called per message. A `RouteBuilder` that is a Spring `@Component` is found and started. | every `*Route` and `*Routes` class in an `infrastructure` package |
| **Endpoint** | Where messages come from (`from`) or go to (`to`), named by a URI: `timer:feed-inbox?period=30s`, `file:feeds/inbox?include=…`. | the "from" column of the table below |
| **Component** | The factory of endpoints for one technology; the scheme of the URI names it: `timer`, `file`, `bean`, `log`, `direct`, `mock`. A component arrives as a dependency (a starter); the core ones come with `camel-spring-boot-starter`. | `camel.getComponent("timer")` in `FirstRouteTest` |
| **Consumer, producer** | The two sides of an endpoint. A consumer brings messages *into* a route (the file consumer polls a folder); a producer sends a message *to* an endpoint. Careful: a Camel consumer is the beginning of a route. | `from(...)` is a consumer, `.to(...)` a producer |
| **Exchange** | What travels along a route: the message, an id, properties that belong to the trip (the timer's counter), and an exception if a step failed. | `${exchangeId}` in the first route's log line |
| **Message** | A body (any Java object) and headers (a map). Every step may replace the body. | `${body}`, `${header.CamelFileName}` |
| **Processor** | The smallest step: `process(Exchange)`. Everything in a route is one; your own has the whole exchange in its hands. | `OnlyWhenChanged`, `FeedFileRequestId` |
| **Bean call** | A step that calls a method of an ordinary object; the return value becomes the body. The object needs no Camel type. | `.bean(inbox, "status")`, `.bean(importer, "importFeed(${body.supplier}, ${body.items})")` |
| **Data format** | Turns bytes into objects (`unmarshal`) and back (`marshal`): JSON with `camel-jackson`, XML with `camel-jacksonxml`. | `SupplierFeedFileRoutes` |
| **Simple** | Camel's small expression language over the exchange: `${body.supplier}`, `${file:name}`, `${header.x}`. | every `.log(...)` |
| **Property placeholder** | `{{shopcentral.feed.inbox}}` in a URI: resolved from Spring's `Environment`, so from the configuration repository. | `SupplierFeedFileRoutes` |
| **ProducerTemplate** | The way from ordinary code into Camel: sends a message to an endpoint. | the tests |

Where the routes live. Camel is infrastructure: a way for data to arrive and leave. Every route is in a
feature's `infrastructure` package and ends in, or starts from, a method of the `application` layer that
existed before Camel: `SupplierFeedImporter.importFeed`. A route translates and transports; it has no business
rule.

Two JSON libraries. Camel's data formats are built on Jackson 2 (`com.fasterxml.jackson`); Spring Boot 4's own
JSON, the one of the REST API, is Jackson 3 (`tools.jackson`). Both are on the classpath and do not meet: a
route's `unmarshal().json(...)` uses Jackson 2, a controller's `@RequestBody` Jackson 3. Jackson 2's XML
module on the classpath would also make Spring MVC answer `Accept: application/xml`; `shopcentral-starter`
takes that converter out again, so the API stays JSON.

## 2. The routes

| Service | Route id | From | What it does | To | Class |
|---|---|---|---|---|---|
| catalog-service | `feed-inbox-status` | `timer:feed-inbox?period={{shopcentral.feed.status-period}}` | asks the bean `FeedInbox` what is in the three folders; `OnlyWhenChanged` stops the exchange when nothing changed | a log line | `FeedInboxStatusRoute` |
| catalog-service | `supplier-feed-json` | `file:{{shopcentral.feed.inbox}}?include=.*\.json&readLock=changed&move=../done/…&moveFailed=../error/…` | a request id per file; unmarshals JSON into `SupplierFeed` | `SupplierFeedImporter.importFeed` (bean call) | `SupplierFeedFileRoutes` |
| catalog-service | `supplier-feed-xml` | the same folder, `include=.*\.xml` | a request id per file; unmarshals XML into `HarbourlineCatalogue`; `FeedTranslator` turns it into `SupplierFeed` | `SupplierFeedImporter.importFeed` (bean call) | `SupplierFeedFileRoutes` |

## 3. The requested topics, and where each is covered

| # | Topic | Tag | Route and class | Test |
|---|---|---|---|---|
| 1 | Getting started with Apache Camel and enterprise integration | `d7-s1` | `feed-inbox-status`, `FeedInboxStatusRoute`; section 1 above | `FirstRouteTest.springBootMadeACamelContextAndStartedOurRoute` |
| 2 | Creating your first Camel route | `d7-s1` | `feed-inbox-status`, `FeedInboxStatusRoute` | `FirstRouteTest` |
| 3 | Using Spring beans for transformation in routes | `d7-s1` | `feed-inbox-status`: `.bean(inbox, "status")`, `FeedInbox`; `supplier-feed-xml`: `FeedTranslator` | `BeansAndProcessorsTest.whatTheBeanMethodReturnsIsTheNewBody` |
| 4 | Processing using Camel processors | `d7-s1` | `OnlyWhenChanged`, `FeedFileRequestId` | `BeansAndProcessorsTest.theProcessorStopsAnExchangeThatBringsNothingNew`, `FeedFileRouteTest.everyLogLineOfOneFileCarriesThatFilesRequestId` |
| 5 | A route to play with files | `d7-s1` | `supplier-feed-json`, `supplier-feed-xml`, `SupplierFeedFileRoutes` | `FeedFileRouteTest` |
| 9 | Camel terminology and architecture | `d7-s1` | section 1 above; the Javadoc of `FeedInboxStatusRoute` | `FirstRouteTest.aRouteStartsAtAnEndpointAndAnEndpointBelongsToAComponent`, `aTimerMakesANewExchangeEveryPeriod` |
| 10, 12 | Unmarshalling JSON and XML to Java beans (first on files; in an ActiveMQ route from `d7-s2`) | `d7-s1` | `supplier-feed-json` (`SupplierFeed`), `supplier-feed-xml` (`HarbourlineCatalogue`) | `UnmarshallingTest` |
| 11 | Transformation and processing after unmarshalling | `d7-s1` | `supplier-feed-xml`: `FeedTranslator.fromHarbourline` | `UnmarshallingTest.theTranslatorTurnsTheSuppliersShapeIntoOurs` |

The topics of `d7-s2` to `d8-s2` are added with their tags.
