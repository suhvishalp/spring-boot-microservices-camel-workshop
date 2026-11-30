# Where Camel will plug in

The reading of D6-S2 Lab 5. ShopCentral has two places where something arrives from, or leaves for, the
outside of a request: a supplier's feed comes in, and "an order was placed" goes out. Both were built as seams
from the first day: one method on each side that does the work, and small adapters around it that decide how
the data travels. On Day 7 Camel adds adapters. The methods do not change.

It describes the project as it was at the end of Day 6, before Camel; Day 7 has since replaced the stand-ins it names.

## 1. The supplier feed: into catalog-service

```
 today                                                       Day 7 and 8
 a file named by shopcentral.feed.file ---.                  a folder that is watched ----.
   SupplierFeedFile (at start-up, once)   |                    Camel file route           |
                                          v                    unmarshal JSON or XML      v
 POST /api/supplier-feeds/{supplier} ---> SupplierFeedImporter.importFeed(supplier, items) <---'
   SupplierFeedController                        |
                                                 v
                                    catalog database (products, variants)
```

| What | Where |
|---|---|
| **The seam** | `catalog-service/…/catalog/feed/application/SupplierFeedImporter.java`: `FeedReport importFeed(String supplier, List<SupplierFeedItem> items)` |
| Its input | `feed/domain/SupplierFeedItem`: `productKey`, `name`, `brand`, `categoryKey`, `sku`, `variantName` |
| Its answer | `feed/domain/FeedReport`: `supplier`, `received`, `created`, `updated`, `unchanged`, `rejected` (one sentence per item that was not accepted) |
| Caller 1, a file | `feed/infrastructure/SupplierFeedFile`: reads `{"supplier": "...", "items": [...]}` once at start-up when `shopcentral.feed.file` names a file (the `dev` profile names `feeds/northfield.json`) |
| Caller 2, HTTP | `feed/api/SupplierFeedController`: `POST /api/supplier-feeds/{supplier}` with a JSON array of items; through the gateway by the route `supplier-feed` (POST only) |
| A feed to try | `feeds/northfield.json`; `catalog-service/http/supplier-feed.http` |
| Its test | `SupplierFeedImporterTest` in catalog-service |

What the route of Day 7 does, and what it must not do:

- It **watches a folder** (Camel's `file:` component), takes each file once, and moves it away when it is done.
  `SupplierFeedFile` is what it replaces; the HTTP route stays.
- It **unmarshals** the file into `SupplierFeedItem`s, JSON (`camel-jackson`) and XML (`camel-jacksonxml`), and
  takes the supplier's name from the file (its name, or its content).
- It **calls `importFeed`** with a bean call. It does not write to the catalogue's tables, and it does not
  repeat the importer's rules (which category, new or changed, what is rejected).
- On Day 8 the feed is **split** into items, **routed by content** (a category, a supplier), and **aggregated**
  into a report, all in front of the same method.

Three things to know before writing it:

1. **The importer is idempotent per SKU.** An item whose product and variant are already there and equal is
   counted as `unchanged`. A file that is imported twice does no harm.
2. **Two catalogue instances are two routes.** With `second-catalog.sh` running, both instances watch the same
   folder and either may take a file, or both. Point 1 makes that harmless; how the file component keeps two
   consumers apart (its read lock) is worth looking up before the lab relies on it.
3. **A bad item is not an exception.** `importFeed` puts it into `rejected` and goes on. An unreadable *file*
   is the route's problem (error handling, Day 8).

## 2. The order events: out of order-service, into notification-service

```
 order-service                                                              notification-service

 OrderService.complete                                                      ConfirmationService.orderPlaced(notice)
   after CheckoutFlow.run has returned:                                        ^                    ^
   the order is committed                                                      |                    |
        |                                                          ConfirmationController     Day 7: a Camel route
        v                                                          POST /api/notifications/   that takes the message
 OrderEventPublisher.publish(OrderPlaced)        <- THE PORT         order-placed             from the queue
        |
        v
 OutboxOrderEventPublisher     keeps the event (GET /api/order-events)
        |
        v
 NotifyingOrderEventPublisher  -- today: one HTTP request ---------------------'
        |                         Day 7: a Camel adapter in this place puts the same record on a queue
        v
 LoggingOrderEventPublisher    one log line
```

| What | Where |
|---|---|
| **The seam, sending side** | `order-service/…/order/order/domain/OrderEventPublisher.java`: `void publish(OrderPlaced event)` |
| The event | `order/domain/OrderPlaced`: `orderNumber`, `storeKey`, `email`, `total` (`currencyCode`, `centAmount`), `placedAt` |
| Who publishes, and when | `order/application/OrderService.complete`: after the checkout returned, so after the order's transaction has committed, and outside any transaction |
| The adapters today | `order/infrastructure/OutboxOrderEventPublisher` (`@Primary`; keeps events in memory), `NotifyingOrderEventPublisher` (**the stand-in**: HTTP to notification-service), `LoggingOrderEventPublisher` |
| **The seam, receiving side** | `notification-service/…/confirmation/application/ConfirmationService.java`: `Outcome orderPlaced(OrderPlacedNotice notice)` |
| What it receives | `confirmation/domain/OrderPlacedNotice`: the same five fields. Not the same class: each service has its own, and they agree on the JSON |
| Its caller today | `confirmation/api/ConfirmationController`: `POST /api/notifications/order-placed` |
| Their tests | `OrderEventNotificationTest` in order-service, `NotificationApiTest` in notification-service |

The message, as it is on the wire today and as it will be on the queue:

```json
{"orderNumber": "SC-1028", "storeKey": "in", "email": "asha@example.com",
 "total": {"currencyCode": "INR", "centAmount": 789412}, "placedAt": "2026-11-28T04:39:50.200611Z"}
```

What changes on Day 7:

- In order-service, **a Camel adapter of `OrderEventPublisher` takes the place of
  `NotifyingOrderEventPublisher`** in the chain (the `@Qualifier` in `OutboxOrderEventPublisher` names the
  next publisher). It hands the record to a route that marshals it to JSON and sends it to a queue on ActiveMQ,
  later to a Kafka topic. `OrderService` does not change, and neither does a line of the checkout.
- In notification-service, **a route consumes the queue**, unmarshals the JSON into `OrderPlacedNotice`, and
  calls `ConfirmationService.orderPlaced`. The controller can stay: it is how the service is tried by hand.

Why the stand-in is not good enough, each visible today:

| Weakness of the HTTP stand-in | See it | What the queue changes |
|---|---|---|
| notification-service is down: the event is lost. Nobody tries again, and there is nowhere to keep it. | Stop notification-service and place an order: `201`, and in `logs/order-service.log` `OrderPlaced orderNumber=SC-1029 did not reach notification-service (…): no confirmation will be sent`. `OrderEventNotificationTest.whenNotificationServiceIsDownTheOrderStandsAndTheEventIsLost` | The message waits in the broker until the consumer is back. |
| The shopper waits for it: the HTTP request is inside the checkout's request. | The `notification-service` lines of `./trace.sh` lie before the gateway's line. | Sending to a queue takes a millisecond; the confirmation is made after the answer. |
| order-service has to know who listens. A second listener is a second adapter and a second call. | `NotifyingOrderEventPublisher` names `notification-service`. | A topic: whoever is interested subscribes. |

What stays unsolved until somebody builds it:

- **Between the commit and the publish there is a gap.** If order-service dies after the order's transaction
  committed and before `publish` ran, the order exists and no event ever says so. A queue does not close that
  gap. An outbox does: the event is written to a table in the same transaction as the order
  (`OrderRecorder.record`), and a separate step sends what is in the table. `OutboxOrderEventPublisher` has the
  name and not the table.
- **A queue delivers at least once.** The same message can arrive twice. notification-service is ready for
  that: `order_confirmations.order_number` is unique, and `orderPlaced` answers the second notice with the
  confirmation that is there (`NotificationApiTest.theSameNoticeTwiceSendsOneConfirmation`,
  `twoNoticesAtOnceStillSendOne`).

## 3. The request id does not cross a queue by itself

Today one id marks a checkout in six logs and in two tables (`./trace.sh`): it travels as the HTTP header
`X-Request-Id`, and inside each service it lives in the logging context (MDC) of the thread that handles the
request. `ConfirmationService.orderPlaced` reads it from there for the `request_id` column.

A Camel route runs on a thread of its own, and a message is not an HTTP request. On Day 7 the id has to be put
into a **header of the message** when it is sent (from the MDC), and back into the MDC when it is consumed,
or the trace ends at the queue. The same goes for the file route: a feed file has no request id; the route
makes one per file.

## 4. One more call for Day 7: from a route to the catalogue

D7-S2 Lab 5 calls the catalogue's REST API from a route (`camel-http`). The route to call is
`GET /api/variants/{sku}` on catalog-service (`VariantController`): a SKU with its product, which is what an
order event does not carry. By its own port (`http://localhost:8081`) or through the gateway
(`http://localhost:8080`); a Camel route does not resolve `lb://` names.
