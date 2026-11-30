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
| **Component** | The factory of endpoints for one technology; the scheme of the URI names it: `timer`, `file`, `bean`, `log`, `direct`, `mock`, and from D7-S2 `activemq6`, `kafka`, `http`. A component arrives as a dependency (a starter); the core ones come with `camel-spring-boot-starter`. It is configured once (`camel.component.activemq6.broker-url`), and a route names only the queue. | `camel.getComponent("timer")` in `FirstRouteTest` |
| **Consumer, producer** | The two sides of an endpoint. A consumer brings messages *into* a route (the file consumer polls a folder); a producer sends a message *to* an endpoint. Careful: a Camel consumer is the beginning of a route. | `from(...)` is a consumer, `.to(...)` a producer |
| **Exchange** | What travels along a route: the message, an id, properties that belong to the trip (the timer's counter), and an exception if a step failed. | `${exchangeId}` in the first route's log line |
| **Message** | A body (any Java object) and headers (a map). Every step may replace the body. | `${body}`, `${header.CamelFileName}` |
| **Processor** | The smallest step: `process(Exchange)`. Everything in a route is one; your own has the whole exchange in its hands. | `OnlyWhenChanged`, `FeedFileRequestId` |
| **Bean call** | A step that calls a method of an ordinary object; the return value becomes the body. The object needs no Camel type. | `.bean(inbox, "status")`, `.bean(importer, "importFeed(${body.supplier}, ${body.items})")` |
| **Data format** | Turns bytes into objects (`unmarshal`) and back (`marshal`): JSON with `camel-jackson`, XML with `camel-jacksonxml`. | `SupplierFeedFileRoutes` |
| **Simple** | Camel's small expression language over the exchange: `${body.supplier}`, `${file:name}`, `${header.x}`. | every `.log(...)` |
| **Property placeholder** | `{{shopcentral.feed.inbox}}` in a URI: resolved from Spring's `Environment`, so from the configuration repository. | `SupplierFeedFileRoutes` |
| **ProducerTemplate** | The way from ordinary code into Camel: sends a message to an endpoint. | `CamelOrderEventPublisher`; the tests |
| **`direct:`** | An endpoint that is a method call: whoever sends to `direct:name` runs the route that starts there, on the same thread, and gets its result or its exception. | `direct:order-placed`, `direct:order-placed-notice` |
| **Queue, topic** | ActiveMQ's queue hands each message to one consumer and keeps it while there is none. Kafka's topic is a log: a record stays, and each consumer group reads it at its own pace. | `activemq6:queue:shopcentral.orders.placed`, `kafka:shopcentral.orders.placed` |
| **EIP** | An Enterprise Integration Pattern: a named solution to a recurring integration problem. In the DSL the name is the method: `choice` (content-based router), `split`, `multicast`, `pipeline`, `enrich`, later `aggregate`, `routingSlip`, `dynamicRouter`. | `SupplierFeedRoutes`, top to bottom |
| **Predicate** | An expression that answers yes or no, for `when(...)`: Simple (`simple("${file:ext} == 'json'")`), a builder (`body().startsWith("<")`), or a bean's method (`method(rules, "outsideAgreement")`). | `supplier-feed-item` |
| **`toD`, `enrich`** | `toD` is a `to` whose URI is computed per message. `enrich` (the Content Enricher) calls another endpoint and merges its answer into the message with an `AggregationStrategy`. | `OrderPlacedNoticeRoute`, `WithStoreName` |

Where the routes live. Camel is infrastructure: a way for data to arrive and leave. Every route is in a
feature's `infrastructure` package and ends in, or starts from, something that existed before Camel:
`SupplierFeedImporter.importFeed` in catalog-service, the port `OrderEventPublisher` in order-service (the
adapter `CamelOrderEventPublisher` hands the event to a route), `ConfirmationService.orderPlaced` in
notification-service. A route translates and transports; it has no business rule.

```
order-service                                   broker                          notification-service
OrderService.complete (after the commit)
  -> OrderEventPublisher.publish   THE PORT
     Outbox -> CamelOrderEventPublisher
          direct:order-placed
          order-events-to-activemq   --JSON-->  queue shopcentral.orders.placed --> order-placed-from-activemq
       or order-events-to-kafka      --JSON-->  topic shopcentral.orders.placed --> order-placed-from-kafka
                                                                                      direct:order-placed-notice
                                                                                      check, enrich (HTTP: catalogue)
                                                                                      ConfirmationService.orderPlaced
```

Which of the two pairs exists is one property in each service, `shopcentral.order-events.transport`
(`activemq` or `kafka`; `ORDER_EVENTS=kafka ./run.sh` sets it for both). The route classes are
`@ConditionalOnProperty`: the pair that is not chosen is not built and connects to nothing.

The format of the message, decided once for both sides: the JSON of the REST API,
`{"orderNumber", "storeKey", "email", "total": {"currencyCode", "centAmount"}, "placedAt": "<ISO-8601 instant>"}`,
written and read by Camel's Jackson 2 data format with the `java.time` module and timestamps as text
(`OrderEventJson` in order-service, `OrderPlacedFormats` in notification-service; the reader ignores fields it
does not know). The alternative, marshalling with Spring's Jackson 3 `JsonMapper` in a processor, would have
given the same text and hidden `marshal` and `unmarshal`, which are the lesson. On ActiveMQ the message is a
JMS text message, readable in the console.

The request id crosses the broker in the message header `requestId` (a name valid as a JMS property and as a
Kafka header; `X-Request-Id` is neither a valid JMS property name). `CamelOrderEventPublisher` takes it from
the logging context when it sends; `MessageRequestId`, the first step of each receiver route, puts it back into
the logging context of the consuming thread, and into the HTTP header `X-Request-Id` of the call to the
catalogue. `./trace.sh` therefore still follows one order through every log and into the confirmation's row.

Two JSON libraries. Camel's data formats are built on Jackson 2 (`com.fasterxml.jackson`); Spring Boot 4's own
JSON, the one of the REST API, is Jackson 3 (`tools.jackson`). Both are on the classpath and do not meet: a
route's `unmarshal().json(...)` uses Jackson 2, a controller's `@RequestBody` Jackson 3. Jackson 2's XML
module on the classpath would also make Spring MVC answer `Accept: application/xml`; `shopcentral-starter`
takes that converter out again, so the API stays JSON.

## 2. The routes

| Service | Route id | From | What it does | To | Class |
|---|---|---|---|---|---|
| catalog-service | `feed-inbox-status` | `timer:feed-inbox?period={{shopcentral.feed.status-period}}` | asks the bean `FeedInbox` what is in the three folders; `OnlyWhenChanged` stops the exchange when nothing changed | a log line | `FeedInboxStatusRoute` |
| catalog-service | `supplier-feed-file` | `file:{{shopcentral.feed.inbox}}?include=.*\.(json\|xml\|csv)&readLock=changed&move=../done/…&moveFailed=../error/…` | a request id per file; **choice** on `${file:ext}`: unmarshal JSON into `SupplierFeed`, or XML into `HarbourlineCatalogue` and translate, otherwise throw; a second choice: no supplier (throw), empty (warn), otherwise on | `direct:feed` | `SupplierFeedRoutes` |
| catalog-service | `supplier-feed` | `direct:feed` (a `SupplierFeed`; **reusable**) | headers `supplier`, `feedSize`; **splitter**: one message per item | `direct:feed-item` | `SupplierFeedRoutes` |
| catalog-service | `supplier-feed-item` | `direct:feed-item` | **content-based router**: `FeedItemRules.outsideAgreement` (bean predicate), `${body.categoryKey} in '{{…review-categories}}'` (Simple), otherwise | `direct:feed-rejected`, `direct:feed-review`, `direct:feed-accepted` | `SupplierFeedRoutes`, `FeedItemRules` |
| catalog-service | `supplier-feed-accepted` | `direct:feed-accepted` | **multicast**: the same item to both | `direct:feed-import`, `direct:feed-audit` | `SupplierFeedRoutes` |
| catalog-service | `supplier-feed-import` | `direct:feed-import` | **pipeline**: item, feed of one (`FeedTranslator.feedOfOne`), report | `SupplierFeedImporter.importFeed` (bean call) | `SupplierFeedRoutes` |
| catalog-service | `supplier-feed-audit` | `direct:feed-audit` | `ACCEPTED …` | the log `feed-audit` | `SupplierFeedRoutes` |
| catalog-service | `supplier-feed-review` | `direct:feed-review` | `REVIEW …`; marshals the item to JSON | `file:{{shopcentral.feed.inbox}}/../review?fileName=<supplier>-<sku>.json` | `SupplierFeedRoutes` |
| catalog-service | `supplier-feed-rejected` | `direct:feed-rejected` | the error route of the feed: `REJECTED …` with the reason | the log `feed-audit` (WARN) | `SupplierFeedRoutes` |
| order-service | `order-events-to-activemq` | `direct:order-placed` (sent to by `CamelOrderEventPublisher`) | marshals `OrderPlaced` to JSON | `activemq6:queue:{{shopcentral.order-events.queue}}?jmsMessageType=Text` | `ActiveMqOrderEventRoute` (transport `activemq`) |
| order-service | `order-events-to-kafka` | `direct:order-placed` | the order number as the record's key; marshals to JSON | `kafka:{{shopcentral.order-events.topic}}` | `KafkaOrderEventRoute` (transport `kafka`) |
| notification-service | `order-placed-from-activemq` | `activemq6:queue:{{shopcentral.order-events.queue}}` | request id from the header into the MDC; a `choice` on the first character: unmarshals XML or JSON into `OrderPlacedNotice` | `direct:order-placed-notice` | `ActiveMqOrderPlacedRoute` (transport `activemq`) |
| notification-service | `order-placed-from-kafka` | `kafka:{{shopcentral.order-events.topic}}?groupId={{shopcentral.order-events.group}}&autoOffsetReset=earliest` | request id from the record's header; unmarshals JSON | `direct:order-placed-notice` | `KafkaOrderPlacedRoute` (transport `kafka`) |
| notification-service | `order-placed-notice` | `direct:order-placed-notice` | `OrderPlacedNoticeCheck` checks and tidies the bean; `enrich` with the store's name (`WithStoreName`) | `ConfirmationService.orderPlaced` (bean call) | `OrderPlacedNoticeRoute` |
| notification-service | `store-of-order` | `direct:store-of-order` (called by the `enrich`) | a GET with the request id and nothing else of the message; unmarshals the answer into `CatalogueStore` | `http:{{shopcentral.notification.catalog-url}}/api/stores/{storeKey}` (`toD`) | `OrderPlacedNoticeRoute` |

## 3. The requested topics, and where each is covered

| # | Topic | Tag | Route and class | Test |
|---|---|---|---|---|
| 1 | Getting started with Apache Camel and enterprise integration | `d7-s1` | `feed-inbox-status`, `FeedInboxStatusRoute`; section 1 above | `FirstRouteTest.springBootMadeACamelContextAndStartedOurRoute` |
| 2 | Creating your first Camel route | `d7-s1` | `feed-inbox-status`, `FeedInboxStatusRoute` | `FirstRouteTest` |
| 3 | Using Spring beans for transformation in routes | `d7-s1` | `feed-inbox-status`: `.bean(inbox, "status")`, `FeedInbox`; the feed's file route: `FeedTranslator` | `BeansAndProcessorsTest.whatTheBeanMethodReturnsIsTheNewBody` |
| 4 | Processing using Camel processors | `d7-s1` | `OnlyWhenChanged`, `FeedFileRequestId` | `BeansAndProcessorsTest.theProcessorStopsAnExchangeThatBringsNothingNew`, `FeedFileRouteTest.everyLogLineOfOneFileCarriesThatFilesRequestId` |
| 5 | A route to play with files | `d7-s1` | at `d7-s1` `supplier-feed-json` and `supplier-feed-xml` (`SupplierFeedFileRoutes`); from `d8-s1` `supplier-feed-file` (`SupplierFeedRoutes`), and a file producer in `supplier-feed-review` | `FeedFileRouteTest` |
| 6 | ActiveMQ as a Docker container | `d7-s2` | `compose.yaml`: `apache/activemq-classic:6.2.0`, 61616 and the console on 8161; `messages/README.md` has the console steps | the tests' own container (`shopcentral-testing`: `ActiveMq`); `OrderEventSenderRouteTest` |
| 7 | A sender route for ActiveMQ in microservice A | `d7-s2` | order-service: `order-events-to-activemq`, `ActiveMqOrderEventRoute`, `CamelOrderEventPublisher` | `OrderEventSenderRouteTest`, `BrokerDownTest` |
| 8 | A receiver route for ActiveMQ in microservice B | `d7-s2` | notification-service: `order-placed-from-activemq`, `ActiveMqOrderPlacedRoute` | `OrderPlacedReceiverRouteTest` |
| 9 | Camel terminology and architecture | `d7-s1` | section 1 above; the Javadoc of `FeedInboxStatusRoute` | `FirstRouteTest.aRouteStartsAtAnEndpointAndAnEndpointBelongsToAComponent`, `aTimerMakesANewExchangeEveryPeriod` |
| 10 | Unmarshalling a JSON message to a Java bean in an ActiveMQ route | `d7-s2` (on files: `d7-s1`) | `order-placed-from-activemq`: `.unmarshal(OrderPlacedFormats.json())` into `OrderPlacedNotice`; the feed's file route | `OrderPlacedReceiverRouteTest.aJsonMessageOnTheQueueBecomesAConfirmation`; `UnmarshallingTest` |
| 11 | Transformation and processing after unmarshalling | `d7-s2` (on files: `d7-s1`) | `order-placed-notice`: `OrderPlacedNoticeCheck.checked`, the header processor; the feed's file route: `FeedTranslator.fromHarbourline` | `OrderPlacedReceiverRouteTest.afterUnmarshallingTheNoticeIsCheckedAndTidied`, `aMessageThatIsNotAUsableNoticeIsRefusedInTheRoute`; `UnmarshallingTest.theTranslatorTurnsTheSuppliersShapeIntoOurs` |
| 12 | Unmarshalling an XML message to a Java bean in an ActiveMQ route | `d7-s2` (on files: `d7-s1`) | `order-placed-from-activemq`: `.unmarshal(OrderPlacedFormats.xml())`; the feed's file route | `XmlOrderPlacedMessageTest`; `UnmarshallingTest.anXmlFeedBecomesBeansInTheSuppliersOwnShape` |
| 13 | Sending and receiving messages on Kafka with Camel | `d7-s2` | `order-events-to-kafka` (`KafkaOrderEventRoute`), `order-placed-from-kafka` (`KafkaOrderPlacedRoute`); `apache/kafka:4.4.0` in `compose.yaml` | `OrderEventsOverKafkaTest`, `OrderPlacedOverKafkaTest` |
| 14 | Making HTTP REST API calls from a route | `d7-s2` | `store-of-order` in `OrderPlacedNoticeRoute` (`camel-http`, `toD`), called through `enrich` with `WithStoreName` | `StoreNameFromCatalogueTest` |

| 15 | Choice and the Simple language | `d8-s1` | `supplier-feed-file`: two choices, `${file:ext} == 'json'`, `${body.items.size} == 0`; `supplier-feed-item`: `${body.categoryKey} in '…'` (first met in `order-placed-from-activemq`) | `ChoiceAndSimpleTest` |
| 16 | Reusable endpoints | `d8-s1` | `direct:feed`, `direct:feed-item`, `direct:feed-accepted`, `-review`, `-rejected`, `-import`, `-audit` in `SupplierFeedRoutes` (and `direct:order-placed`, `direct:order-placed-notice` from `d7-s2`) | `ReusableEndpointsAndDecidersTest.aFeedSentToTheDirectEndpointIsImportedWithoutAnyFile`, `everyStepOfTheFeedIsARouteWithAnEndpointOfItsOwn` |
| 17 | Complex deciders for choice | `d8-s1` | `supplier-feed-item`: `.when(method(rules, "outsideAgreement"))`, `FeedItemRules` | `ReusableEndpointsAndDecidersTest.theDeciderKnowsWhatEachSupplierHasAgreedToDeliver`, `theRouteAsksTheBeanAndRejectsWhatIsOutsideTheAgreement` |
| 18 | Pipeline and multicast | `d8-s1` | `supplier-feed-accepted` (multicast), `supplier-feed-import` (pipeline) | `PipelineAndMulticastTest` |
| 19, 20 | Content-based routing and splitter; splitter | `d8-s1` | `supplier-feed` (`.split(simple("${body.items}"))`), `supplier-feed-item` (the router), `supplier-feed-rejected` (the error route) | `SplitterAndContentBasedRoutingTest` |

The topics of `d8-s2` are added with its tag.
