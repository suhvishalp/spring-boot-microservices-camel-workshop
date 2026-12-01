# D7-S2 · Messaging with Camel: ActiveMQ, Kafka and HTTP

**Order events move between two services.** Day 7 · Session 2 · 110 minutes · about 95 minutes of labs · runs:
order-service on port 8083 and notification-service on 8087 with catalog-, pricing- and inventory-service, the
config server and the registry, MySQL 8.4, ActiveMQ Classic 6 on ports 61616 and 8161 and, in Lab 4, Kafka 4 on
port 9092 in containers; the gateway on 8080 and Redis for the checkpoint

<!-- portal:study-notes -->

## 1 · A message broker, ActiveMQ in a container, and a sender route

### A third party between sender and receiver

Until today every call in ShopCentral was **request and response**: the caller waits, the callee answers, and
both must be up at the same moment. Since Day 6, order-service tells notification-service about a new order
that way, with one HTTP request after the order is stored. If notification-service is down at that moment,
the shopper still gets the order, and the confirmation is lost: there is nowhere to keep it.

A **message broker** is a server that sits between the two and keeps the message. The sender hands the
message to the broker and goes on; the broker stores it; the receiver takes it when it can.

```
 request and response (Day 6)                 messaging (today)

 order-service ──POST──> notification-service      order-service ──send──> broker ──deliver──> notification-service
       │  waits for the answer                           │  returns when the       │ keeps the message
       │  notification down: lost                        │  broker has it          │ while the receiver is down
```

| | A direct call | A message through a broker |
|---|---|---|
| Both must be running | at the same moment | no: the broker is the only thing that must be up |
| The sender waits for | the receiver's work | the broker's receipt, about a millisecond |
| The sender knows | every receiver by address | one destination's name |
| A second receiver | a second call, in the sender's code | a second subscriber, and no change to the sender |
| An answer | comes back | does not exist: a message is a one-way fact |
| Ordering, duplicates | one request, one answer | the broker's rules apply, and a message can arrive twice |

The last row is the price. A message is **asynchronous**: the sender learns that the broker has it, not that
anybody did anything with it. That fits a fact that has already happened ("order SC-1001 was placed"), and
fits badly a question that needs an answer now ("what does this cost?"). Commands and queries stay HTTP;
events become messages.

### Queues and topics: point-to-point and publish-subscribe

A broker offers two kinds of **destination**, and the choice decides who gets a message.

```
 QUEUE (point-to-point)                               TOPIC (publish-subscribe)

            ┌─────────────┐   m1 ──> consumer A                  ┌─────────────┐  m1, m2 ──> subscriber A
 producer ─>│ m3 m2 m1    │   m2 ──> consumer B       producer ─>│   m2 m1     │  m1, m2 ──> subscriber B
            └─────────────┘   each message to ONE                └─────────────┘  each message to EVERY
            kept until a consumer takes it                       subscriber that is there
```

| | Queue | Topic (JMS) |
|---|---|---|
| Who gets a message | exactly one of the consumers that are connected | every subscriber |
| Nobody connected | the message waits | the message is gone (unless a subscription is *durable*) |
| Two instances of one service | share the work: each message goes to one of them | each gets every message, so each would send the confirmation |
| Fits | work to be done once: send a confirmation, reserve stock | news for several parties: a warehouse, analytics and confirmations all want "order placed" |

Two instances of notification-service on a queue are **competing consumers**: that is how a queue scales. A
JMS topic with several interested services gives each service the whole stream, but then two instances of the
*same* service both get everything, and a topic subscriber that was down missed what was sent meanwhile.
Kafka, in topic 4, resolves both with consumer groups. For today's event, one confirmation per order, a queue is
the right destination on ActiveMQ.

### JMS in one page

ActiveMQ Classic is a **JMS** broker. JMS (Jakarta Messaging, `jakarta.jms`) is the standard Java API for
brokers, as JDBC is for databases: the code talks to interfaces, the broker's client library implements them.

| JMS type | What it is |
|---|---|
| `ConnectionFactory` | Knows the broker's address and account; makes connections. Configured once per application |
| `Destination` | A `Queue` or a `Topic`, by name |
| `Message` | Headers, properties, a body |
| `MessageProducer`, `MessageConsumer` | Send to and receive from a destination |

A **message** has three parts:

| Part | Who fills it | Examples |
|---|---|---|
| Headers | JMS itself, a fixed set | `JMSMessageID` (`ID:…`, unique, set when the message is sent), `JMSTimestamp`, `JMSCorrelationID`, `JMSDeliveryMode` (persistent by default), `JMSRedelivered`, `JMSExpiration`, `JMSPriority` |
| Properties | the application, freely | `requestId=checkout-42`, `orderNumber=SC-1001` |
| Body | the application | a `TextMessage` (a string: JSON or XML), a `BytesMessage`, a `MapMessage`, an `ObjectMessage` (a serialised Java object: avoid it) |

Two rules about properties matter today. A property's **name must be a valid Java identifier**: letters,
digits, `_` and `$`, no hyphen and no dot. And its value is a string, a number or a boolean. Properties are
what a consumer, or a person in the broker's console, can read without opening the body.

Writing JMS by hand is a dozen lines of connections, sessions and `try`/`finally` for every send. Spring's
`JmsTemplate` shortens that; Camel's JMS components shorten it to an endpoint URI.

### ActiveMQ Classic 6 in a container

Apache ActiveMQ comes in two lines. **ActiveMQ Classic** (versions 5 and 6) is the long-standing broker;
**ActiveMQ Artemis** is the newer engine. This course runs Classic 6, from the official image.

| | |
|---|---|
| Image | `apache/activemq-classic:6.2.0` |
| Port 61616 | the broker, protocol **OpenWire** (ActiveMQ's own): the services connect to `tcp://localhost:61616` |
| Port 8161 | the **web console** and the broker's small HTTP API: `http://localhost:8161`, user `admin`, password `admin` |
| Other ports in the image | AMQP 5672, STOMP 61613, MQTT 1883, WebSocket 61614: not published here, not needed |
| Accounts | `ACTIVEMQ_CONNECTION_USER`/`_PASSWORD` for the broker, `ACTIVEMQ_WEB_USER`/`_PASSWORD` for the console |
| Heap | 1 GB by default; `ACTIVEMQ_OPTS_MEMORY: -Xms64M -Xmx256M` gives a classroom broker a quarter of that |
| Queues | made when they are first used, by a producer or a consumer. Nothing is declared in advance |
| Storage | KahaDB, in the container. A message survives `docker compose stop` and `start`, and is gone with `down` |

The Compose service, as the starter has it (shortened):

```yaml
activemq:
  image: apache/activemq-classic:6.2.0
  environment:
    ACTIVEMQ_CONNECTION_USER: ${ACTIVEMQ_USER:-admin}
    ACTIVEMQ_CONNECTION_PASSWORD: ${ACTIVEMQ_PASSWORD:-admin}
    ACTIVEMQ_WEB_USER: ${ACTIVEMQ_USER:-admin}
    ACTIVEMQ_WEB_PASSWORD: ${ACTIVEMQ_PASSWORD:-admin}
    ACTIVEMQ_OPTS_MEMORY: -Xms64M -Xmx256M
  ports:
    - "127.0.0.1:${ACTIVEMQ_PORT:-61616}:61616"
    - "127.0.0.1:${ACTIVEMQ_CONSOLE_PORT:-8161}:8161"
```

The ports are bound to `127.0.0.1`: the broker is reachable from this machine and not from the network, which
is what a classroom account of `admin`/`admin` calls for.

**The console.** `http://localhost:8161`, log in, then *Manage ActiveMQ broker*. The page **Queues** has one
row per queue with four counters:

| Counter | Meaning |
|---|---|
| Number Of Pending Messages | waiting in the queue now: the **queue depth** |
| Number Of Consumers | connected receivers |
| Messages Enqueued | sent to the queue since the broker started |
| Messages Dequeued | taken from it and acknowledged |

A click on the queue's name lists the messages that wait (*browsing* does not consume them); a click on a
message shows its headers, its properties and its body. *Send To* puts a message on a queue by hand. The same
console also has a small **REST API**, which the labs use from a terminal: `POST /api/message/<queue>?type=queue`
sends its body as a message, and `/api/jolokia/…` reads the broker's management values, the queue depth among
them.

### Camel's component for ActiveMQ Classic 6

| | |
|---|---|
| Dependency | `camel-activemq6-starter`, and `org.messaginghub:pooled-jms` (the connection pool the component uses) |
| URI | `activemq6:queue:shopcentral.orders.placed`, `activemq6:topic:…`; `queue:` is the default |
| Configured once | `camel.component.activemq6.broker-url`, `.username`, `.password` |
| Built on | `camel-jms`, and Spring's JMS listener container |

Much material, and Camel's own older pages, write `activemq:queue:…` with `camel-activemq-starter`. That is the
component for ActiveMQ **5**; ActiveMQ 6 is Jakarta EE and has a component of its own, whose scheme is
`activemq6:`. The options are those of `camel-jms`.

```java
// A route that sends whatever reaches it to a queue, as a text message:
from("direct:greetings")
        .to("activemq6:queue:greetings?jmsMessageType=Text");
```

The broker's address is configuration, written once for every route of the service:

```yaml
camel:
  component:
    activemq6:
      broker-url: tcp://localhost:${ACTIVEMQ_PORT:61616}
      username: ${ACTIVEMQ_USER:admin}
      password: ${ACTIVEMQ_PASSWORD:admin}
```

Two details in it. **`tcp://`, not `failover:(tcp://…)`.** With `failover:` the client waits for the broker
to come back before a send returns: right for a background job, wrong for a send that a shopper's checkout is
waiting behind. **A plain-text password** makes Camel log a `SECURITY WARNING` at start-up, also when it comes
from a placeholder; the classroom's account is excused by name in `camel.security.allowed-properties`. A real
one comes from the environment or as a `{cipher}` value from the config server.

### A sender route, and how ordinary code reaches it

A route starts at a **consumer endpoint**. A route that sends events has nothing to consume: the event is in a
Java method call. Two Camel pieces make the bridge.

| Piece | What it does |
|---|---|
| `ProducerTemplate` | A Spring bean that Camel provides. `sendBody(uri, body)` and `sendBodyAndHeader(uri, body, name, value)` send one message to an endpoint from any Java code |
| `direct:name` | An endpoint that is a method call. Sending to `direct:order-placed` runs the route that starts there, **on the caller's thread**, and returns when the route is done, or throws what the route threw |

```
OrderEventPublisher.publish(event)                 (the port: business code calls this)
   └── an adapter:  camel.sendBodyAndHeader("direct:order-placed", event, "requestId", id)
          └── route: from("direct:order-placed")
                       .marshal(json)                 the record becomes bytes of JSON
                       .to("activemq6:queue:…")       the broker has it when this returns
```

Three choices in such a route:

- **`marshal`** turns the body, a Java object, into bytes in a data format (here JSON). It is the opposite of
  the `unmarshal` of this morning.
- **`jmsMessageType=Text`.** `marshal` produces bytes, and Camel would send a `BytesMessage`. The console shows
  that as a row of numbers. A `TextMessage` can be read by a person.
- **`errorHandler(noErrorHandler())`.** Camel's default error handler would catch a failed send, log it with a
  stack trace and report success to the caller. Here the caller, the adapter, is the one that knows what a
  failure means, so the exception goes back to it.

And the adapter itself never lets an exception escape. When it runs, the order is stored: a broker that is down
costs a warning, never the shopper's `201`.

### Why the event is sent after the commit

`OrderService` publishes `OrderPlaced` when `CheckoutFlow` has returned, and the order's local transaction has
committed. Never inside it:

| Sent inside the transaction | Sent after the commit |
|---|---|
| The transaction rolls back after the send (a constraint, a timeout): a confirmation goes out for an order that does not exist | Only orders that exist are announced |
| The receiver is fast and reads the order back before the commit: not found | What the event says is already visible to everybody |
| The broker is slow: the transaction, and its row locks, wait for it | The transaction is short; the send happens afterwards |

What remains is a **gap**: the process can die between the commit and the send, or the broker can be down at
that moment. Then the order exists and nothing announces it; today that costs a warning in the log. The
complete cure is the **transactional outbox**: the event is written to a table *in the same transaction* as
the order, and a separate step reads that table and sends what is in it, again and again until the broker
has it. A queue protects against a receiver that is down; only an outbox table protects against a broker that
is down.

### Message headers, and the request id across the broker

A Camel message has headers, and the JMS component maps them to JMS **properties** on the way out and back on
the way in. Since Day 6 one request id follows a checkout through six logs; it lives in the thread's logging
context (the MDC) and travels as the HTTP header `X-Request-Id`. A broker is not HTTP, and the consumer's thread
has never seen the sender's request, so the id has to be carried on purpose:

```
order-service                              ActiveMQ                     notification-service
MDC requestId=events-1                                                  MDC requestId=events-1
   │ header requestId=events-1  ──> JMS property requestId ──>  header requestId  │
   └ ProducerTemplate.sendBodyAndHeader                          a processor puts it back into the MDC
```

The header is called **`requestId`**, not `X-Request-Id`: a JMS property name cannot contain a hyphen. Camel
would encode one (`X_HYPHEN_Request_HYPHEN_Id`, its `JmsKeyFormatStrategy`), which works between two Camel
applications and is unreadable for everybody else. `requestId` is valid in JMS and in Kafka alike. On the
receiving side the first step of the route puts the header into the MDC, and every log line, and the
confirmation's row, carries it.

## 2 · A receiver route: a JSON message unmarshalled to a bean, and processed

### The consuming side of a queue

```java
from("activemq6:queue:greetings")            // a consumer: Camel listens on the queue
        .log("Got ${body}");
```

`from("activemq6:queue:…")` starts a JMS listener on the queue when the CamelContext starts. The broker pushes
each message to one connected consumer; the route runs once per message, on a thread of the listener (named
like `Camel (camel-1) thread #4 - JmsConsumer[shopcentral.orders.placed]`). One consumer thread by default
(`concurrentConsumers=1`), so the messages of the queue are handled one after another in the order they
arrived.

What the route receives from a `TextMessage` is a `String` body, and the JMS headers and properties as
Camel headers: `${header.JMSMessageID}`, `${header.requestId}`.

### Unmarshalling JSON into a bean

This morning a file's JSON became a `SupplierFeed`. A message's JSON becomes a bean the same way: a **data
format** in an `unmarshal` step.

```java
from("activemq6:queue:greetings")
        .unmarshal().json(JsonLibrary.Jackson, Greeting.class)    // String -> Greeting
        .log("${body.name} says ${body.text}");
```

The message of today is the JSON the REST API would write for the event:

```json
{"orderNumber": "SC-1001", "storeKey": "in", "email": "asha@example.com",
 "total": {"currencyCode": "INR", "centAmount": 789412}, "placedAt": "2026-12-09T09:30:00Z"}
```

The two sides do not share a class. order-service has its `OrderPlaced`; notification-service has its own
`OrderPlacedNotice`, a record with the same five components. They share the **format**, which is the contract.
Three settings make Camel's data format agree with it:

| Setting | Why |
|---|---|
| `JavaTimeModule` registered | Camel's data formats are **Jackson 2** (`com.fasterxml.jackson`); Spring Boot 4's own JSON is Jackson 3 (`tools.jackson`). Jackson 2 does not know `java.time.Instant` without this module |
| `WRITE_DATES_AS_TIMESTAMPS` off (sender) | otherwise the instant is written as a number of seconds, `1765272600.000000000`, and not as `"2026-12-09T09:30:00Z"` |
| `FAIL_ON_UNKNOWN_PROPERTIES` off (receiver) | a **tolerant reader**: when order-service adds a field one day, this service ignores it instead of failing on every message |

A record needs no annotation: Jackson 2 binds it through its canonical constructor. Writing these settings in
one small class per service (`new JacksonDataFormat(mapper, OrderPlacedNotice.class)`) decides the format
once, for every route that reads it.

### Transformation and processing after unmarshalling

Unmarshalling fills a bean with whatever the message said. It does not ask whether that is usable. Over HTTP a
controller's `@Valid` asks; a message has no controller. So the step after `unmarshal` is the place for two
jobs, done with this morning's two tools:

| Job | Tool | Example today |
|---|---|---|
| **Check and tidy** the bean: refuse what cannot be used, normalise what can | a Spring bean called with `.bean(check, "checked")`: no Camel type, testable on its own; its return value is the new body | no order number or no address: an exception; the address trimmed and in lower case |
| **Process** the exchange: read or set headers, look at the whole message | a `Processor`, here a lambda: `.process(exchange -> …)` | the order number into a header, for the log line at the end |

Then the route calls the **seam**, `ConfirmationService.orderPlaced(notice)`, the same method
`POST /api/notifications/order-placed` has called since Day 6. The route translates and transports; the
business rule (one confirmation per order) stays in the service.

```
order-placed-from-activemq:  queue -> request id -> String -> unmarshal JSON -> direct:order-placed-notice
order-placed-notice:         check and tidy (bean) -> header (processor) -> ConfirmationService.orderPlaced
```

Why two routes: tomorrow's Kafka receiver ends in the same `direct:order-placed-notice`, and everything after
the unmarshalling is written once. `direct:` as a reusable endpoint is the subject of D8-S1; today it is used
twice.

### Acknowledgement: when the broker forgets a message

A broker deletes a message when the consumer **acknowledges** it. When that happens is a setting, and it
decides what a failure costs.

| Mode (`acknowledgementModeName`, `transacted`) | The message is acknowledged | When the route throws |
|---|---|---|
| `AUTO_ACKNOWLEDGE`, the default | by Spring's listener container **before** the route runs | the message is gone; the error handler's log line is all that is left |
| `CLIENT_ACKNOWLEDGE` | after the route returned without an exception | the broker delivers it again, best effort |
| `transacted=true` | when the local JMS transaction commits, after the route | the transaction rolls back and the broker redelivers it |

Today's receiver uses the default. **On Day 7 a message whose route fails is lost**: a notice that the check
refuses, or a database that is down while the message is handled. That is deliberate for one more day; D8-S2
gives the route an error handler with redelivery and a dead-letter queue.

### Redelivery and the dead-letter queue

**Redelivery** is a second (third, …) attempt at a message whose handling failed. It exists in two places:

- **In the broker**, for a message that was not acknowledged: ActiveMQ Classic delivers it again, by default up
  to six times, and then moves it to the dead-letter queue `ActiveMQ.DLQ`. The message carries
  `JMSRedelivered=true` from the second attempt.
- **In Camel**, inside the route: an error handler retries the failed step (`maximumRedeliveries`, a delay,
  back-off) without the broker knowing, and at the end sends the message to a **dead-letter channel** of the
  route's choosing.

A message that can never succeed (unparseable, missing fields) should not be retried at all: it goes to the
dead letters at once, where a person can look at it. Telling the two kinds of failure apart is D8-S2's work.

### At least once, and the idempotent receiver

Redelivery and acknowledgement together give **at-least-once delivery**: a message is not lost (with the right
mode), and it can arrive twice, for example when the consumer crashed after its work and before the
acknowledgement. Exactly-once across a broker and a database is expensive and rare; the usual answer is a
receiver for which twice is the same as once. `ConfirmationService.orderPlaced` is that: the order number is
the key, a second notice answers with the confirmation that is there and sends nothing.

## 3 · An XML message on the same queue

### XML into the same bean

A second sender, an older system, publishes the same event as XML:

```xml
<orderPlaced>
  <orderNumber>SC-9002</orderNumber>
  <storeKey>uk</storeKey>
  <email>meera@example.com</email>
  <total>
    <currencyCode>GBP</currencyCode>
    <centAmount>4999</centAmount>
  </total>
  <placedAt>2026-12-09T09:30:00Z</placedAt>
</orderPlaced>
```

`camel-jacksonxml` is Jackson's XML module behind Camel's `unmarshal`: an element becomes a property of the
same name, a nested element a nested object, and the **same record** is filled as from JSON. The name of the
root element is not checked. The data format needs the same two settings as the JSON one: the module for
`java.time`, and tolerance for elements it does not know.

```java
XmlMapper mapper = new XmlMapper();                       // com.fasterxml.jackson.dataformat.xml
mapper.registerModule(new JavaTimeModule());
JacksonXMLDataFormat xml = new JacksonXMLDataFormat(mapper, Greeting.class);

from("direct:greetings-xml").unmarshal(xml).log("${body.name}");
```

This morning's supplier feed was XML of a supplier's own shape, with attributes and nesting of its own, so it
needed its own classes with annotations and a translation afterwards. Today's XML has the shape of our bean,
element for property, and needs neither. Which of the two you meet decides whether the XML gets classes of its
own.

### Two formats, one queue: a first `choice`

One queue, two senders, two formats. The receiver has to look at each message and pick the data format. That
is Camel's **content-based router**, `choice`, here in its smallest form:

```java
.choice()
    .when(body().startsWith("<"))     // a predicate on the message
        .unmarshal(xml)
    .otherwise()
        .unmarshal(json)
.end()                                // both branches continue here
```

`when` takes a **predicate**, an expression that is true or false; `body().startsWith("<")` is one built in
Java. `otherwise` is what happens when no `when` matched. `end()` closes the choice, and the steps after it run
for every branch. D8-S1 Lab 1 teaches `choice` and the Simple language properly; this is a preview, used because
one route that handles both formats needs one decision.

| | JSON | XML |
|---|---|---|
| Size of today's message | 166 bytes | 263 bytes, indented |
| Types | strings, numbers, booleans, null, arrays | everything is text; a schema says what it means |
| Attributes, namespaces, mixed content | none | all three exist, and a mapper has to be told about them |
| Validation against a contract | JSON Schema, optional | XSD, common in older systems |
| Where you meet it | new APIs, Kafka, most queues | banks, insurers, SOAP, EDI, supplier systems of a certain age |

## 4 · Kafka with Camel: topics, partitions, consumer groups and offsets

### A log, not a queue

**Apache Kafka** is not a message broker in the JMS sense. It is a distributed **log**: a topic is an
append-only sequence of records, kept for a set time whether or not anybody read them. Reading takes nothing
away. That one difference explains the rest of the page.

```
 topic shopcentral.orders.placed, partition 0

 offset:   0        1        2        3        4
         [SC-1007][SC-1008][SC-1009][SC-1010][SC-1011]  ──> new records are appended here
                              ▲                    ▲
          group notification-service           group analytics
          has read up to offset 2               is up to date
```

### Topics, partitions and keys

| Term | Meaning |
|---|---|
| **Record** | A key (optional), a value (the body: bytes, here JSON), headers (name and bytes), a timestamp |
| **Topic** | A named stream of records. Kept for a time (seven days by default), not until it is read |
| **Partition** | A topic is split into partitions; each is an ordered log of its own on one broker. Order is guaranteed **within** a partition, not across them |
| **Key** | Decides the partition: records with the same key go to the same partition, so they stay in order. A record without a key is spread across partitions |
| **Offset** | The position of a record in its partition: 0, 1, 2, … |

The order number is today's key. Every event about one order lands in one partition and is read in the order it
was written. Our topic, created automatically on first use, has one partition (the broker's `num.partitions`
default); a real one has several, so that several consumers can read in parallel.

### Consumer groups and offsets

A consumer reads as a member of a **consumer group**, named by `groupId`.

```
 topic with 3 partitions          group notification-service         group analytics
  P0 ─────────────────────────────> instance 1                    ┌──> instance 1 (all three)
  P1 ─────────────────────────────> instance 1                    │
  P2 ─────────────────────────────> instance 2                    │
     every partition to ONE member of each group; every group gets every record
```

- **Inside a group** the partitions are shared out: each partition is read by one member. Two instances of
  notification-service in one group share the work, like competing consumers on a queue. With one partition, one
  of them reads everything and the other waits.
- **Between groups** nothing is shared: every group reads every record. A warehouse service under a group of its
  own gets all order events too, and notification-service does not notice.
- **The offset** is the group's bookmark per partition. The consumer *commits* it (Camel's consumer does it
  every few seconds by default), and Kafka keeps it. A consumer that restarts continues from the committed
  offset; the records it missed while it was down are simply the ones after its bookmark.
- **`autoOffsetReset`** says where a group starts that has **no** committed offset yet: `latest` (Camel's
  default, only what arrives from now on) or `earliest` (from the beginning of the topic). It does nothing for a
  group that has committed once. Today's receiver says `earliest`, so that orders placed before it first ran are
  not skipped.

`kafka-consumer-groups.sh --describe` shows the bookmark against the end of the log; the difference is the
**lag**, what the group has not read yet:

```
GROUP                TOPIC                     PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG
notification-service shopcentral.orders.placed 0          2               4               2
```

### Kafka 4 in a container

| | |
|---|---|
| Image | `apache/kafka:4.4.0`; the command-line tools are in `/opt/kafka/bin` inside it |
| Mode | **KRaft**: one process is broker and controller; no ZooKeeper (Kafka 4 has none) |
| Port 9092 | the broker, for the services on this machine |
| Heap | 1 GB by default; `KAFKA_HEAP_OPTS: -Xms128m -Xmx384m` here |

A client first asks any broker for the cluster's layout, and the broker answers with the addresses its
**advertised listeners** name; the client then connects to those. So the advertised address must be one the
client can reach: `localhost:<the published port>` for the services. A tool run *inside* the container would be
sent to that same address, where the moved port does not exist. Hence a second listener, `TOOLS` on 19092,
advertised as `localhost:19092` and used only by `docker compose exec kafka …`.

### Camel's component for Kafka

| | |
|---|---|
| Dependency | `camel-kafka-starter` |
| URI | `kafka:shopcentral.orders.placed?…`; the brokers once, `camel.component.kafka.brokers` |
| The record's key, out | the header `KafkaConstants.KEY` (its text is `CamelKafkaKey`) |
| What a consumer is told | headers `CamelKafkaKey`, `CamelKafkaTopic`, `CamelKafkaPartition`, `CamelKafkaOffset` |
| Other headers | become Kafka headers on the way out (as bytes), and come back as `byte[]` on the way in |

```java
from("direct:greetings")
        .setHeader(KafkaConstants.KEY, simple("${body.name}"))
        .marshal().json()
        .to("kafka:greetings");

from("kafka:greetings?groupId=greeters&autoOffsetReset=earliest")
        .log("${header.CamelKafkaKey} at offset ${header.CamelKafkaOffset}: ${body}");
```

Material written for Camel 3 calls the headers `kafka.KEY`, `kafka.TOPIC`. In Camel 4 `${header[kafka.KEY]}` is
silently empty. Use `KafkaConstants` in Java and the `CamelKafka…` names in Simple.

The producer has defaults made for throughput, and a sender inside a checkout needs other ones:

| Option | Default | Today | Why |
|---|---|---|---|
| `maxBlockMs` | 60000 | 3000 | how long a send waits for a broker that is not there; the shopper waits with it |
| `requestTimeoutMs`, `deliveryTimeoutMs` | 30000, 120000 | 3000, 4000 | how long a record may take to be acknowledged |
| `lingerMs` | 5 | 0 | waiting to batch records saves nothing at one order at a time |
| `synchronous` | false | true | the producer answers on a thread of its own; without this the steps after `.to("kafka:…")` run there, where the logging context has no request id |

### The same route on a queue and on a topic

The two sender routes differ in two lines; the two receiver routes in the endpoint and in how the request id
arrives. What differs is the broker's behaviour.

| | ActiveMQ queue | Kafka topic |
|---|---|---|
| Sender endpoint | `activemq6:queue:shopcentral.orders.placed?jmsMessageType=Text` | `kafka:shopcentral.orders.placed?…&synchronous=true`, plus the key |
| Receiver endpoint | `activemq6:queue:shopcentral.orders.placed` | `kafka:shopcentral.orders.placed?groupId=notification-service&autoOffsetReset=earliest` |
| A consumed message | is deleted | stays; the group's offset moves |
| Receiver down | messages pile up: the queue depth grows | records are written as usual: the group's lag grows |
| A second service wants the events | needs another queue (or a topic, and then durable subscriptions) | reads under its own group, nothing changes |
| Replay last week | impossible: consumed is gone | reset the group's offset |
| Order | per queue, with one consumer | per partition, by key |
| The request id header arrives as | a `String` | a `byte[]` |
| Seen in | the web console | the command-line tools |

### One transport at a time

Both pairs of routes start or end at the same `direct:` endpoints, and a `direct:` endpoint takes exactly one
consumer: two routes from `direct:order-placed` stop the application at start-up. So only one pair may exist.
Spring's `@ConditionalOnProperty` on a `RouteBuilder` class decides whether the bean, and with it the route, is
made at all:

```java
@Component
@ConditionalOnProperty(name = "shopcentral.order-events.transport", havingValue = "kafka")
public class KafkaGreetingRoute extends RouteBuilder { … }
```

`havingValue = "activemq", matchIfMissing = true` on the other pair makes ActiveMQ the default. The route that
is not chosen is not built, so it connects to nothing: a service on ActiveMQ does not need Kafka to run. The
price: switching means a restart, and **both services must say the same**, or orders go to a topic nobody reads.

## 5 · Calling a REST API from a route

### The `http` component

`camel-http` (on Apache HttpClient 5) makes `http:` and `https:` endpoints. A `to("http://host:port/path")` sends
the message as an HTTP request and puts the answer into the message: the response body as the new body, the
status as the header `CamelHttpResponseCode`.

```java
from("direct:weather")
        .setHeader(Exchange.HTTP_METHOD, constant("GET"))
        .setBody(constant(null))
        .to("http://localhost:9999/api/weather/pune")
        .unmarshal().json(JsonLibrary.Jackson, Weather.class);
```

Three rules of the component catch everybody once:

| Rule | Consequence |
|---|---|
| **The method follows the body** unless the header `CamelHttpMethod` (`Exchange.HTTP_METHOD`) says otherwise: a body makes a `POST`, no body a `GET` | a route that carries a bean and "just calls" an address sends a `POST` with the bean in it |
| **Every header of the message becomes an HTTP header**, except Camel's own (`Camel…`) | the broker's `JMSMessageID`, `JMSDestination`, `requestId` and the rest travel to the other service. `removeHeaders("*", "X-Request-Id")` sends only what is meant |
| **An answer that is not 2xx is an exception** (`HttpOperationFailedException`, `throwExceptionOnFailure=true`) | a `404` for a store that does not exist fails the step like a refused connection does |

Timeouts are set on the component (`camel.component.http.connect-timeout`, `response-timeout`, in
milliseconds). The connect timeout's default is three minutes, which in a message route means three minutes of
a queue standing still.

### `to` and `toD`

`to("http://…/api/stores/in")` is fixed when the route is built. The store's key is in each message, so the URI
must be computed per message: **`toD`**, the dynamic `to`, evaluates Simple in the URI for every exchange.

```java
.toD("{{shopcentral.notification.catalog-url}}/api/stores/${exchangeProperty.storeKey}")
//    property placeholder, once at start-up           Simple, per message
```

`{{…}}` is resolved once from Spring's configuration; `${…}` per message. And the address is a real host and
port: a route does not resolve `lb://catalog-service` or a bare service name in the registry, as Feign and the
gateway do. Through the gateway would work too, at the cost of a hop and a rate-limit token per message.

### The Content Enricher: `enrich` and an aggregation strategy

The event carries the store's key, `in`, and the confirmation should name the store, *ShopCentral India*. The
name is in the catalogue. Fetching it from a route is the **Content Enricher** pattern:

```
 the notice ──enrich──> a copy goes to direct:store-of-order ──> GET /api/stores/in ──> {"key":"in","name":…}
     │                                                                                        │
     └──────────── AggregationStrategy.aggregate(original, answer) <──────────────────────────┘
                   returns the exchange that travels on: the notice, now with the store's name
```

`enrich(uri, strategy, aggregateOnException)` sends a **copy** of the exchange to another endpoint and gives the
original and the answer to an `AggregationStrategy`, whose return value goes on. Without a strategy the answer
would simply replace the body, and the notice would be gone. With `aggregateOnException` true the strategy is
also asked when the call failed, and it decides what a failure means. Here: nothing. A confirmation without the
store's name is better than no confirmation, so the strategy logs a warning and returns the notice unchanged.

The call is made in a route of its own behind `direct:`, with no error handler of Camel's: a failure goes back
to the `enrich`, whose strategy has an answer to it. Camel's default handler would only log the same failure a
second time.

### What the call costs the route

| The catalogue | The route | The confirmation |
|---|---|---|
| answers in milliseconds | waits for it | has the store's name |
| is down | fails fast (connection refused) | goes out without the name, and a warning says why |
| hangs | waits up to `response-timeout`, here two seconds | goes out without the name, two seconds late |
| does not know the store (`404`) | an exception, as above | goes out without the name |

The receiver handles one message at a time, so every second the catalogue makes it wait is a second the queue
stands still. That is the reason for short timeouts, and the reason the request id travels on to the catalogue:
its log line for the call carries the order's id, and the trace of an order now reaches across the broker and
back into the catalogue.

## Interview questions

1. **What does a message broker give you that a direct HTTP call does not?**
   It stores the message, so sender and receiver need not run at the same time; the sender waits only for the
   broker's receipt; and the sender knows a destination, not its receivers. The cost: no answer, and a message
   can arrive late or twice.

2. **Queue or topic?**
   A queue gives each message to one consumer and keeps it while there is none: work done once, shared by
   competing consumers. A topic gives each message to every subscriber: news for several parties.

3. **Which ports does ActiveMQ Classic use in this course, and what is on each?**
   61616 for the broker (OpenWire, `tcp://localhost:61616`); 8161 for the web console and its HTTP API, user
   `admin`, password `admin`.

4. **What is the queue depth, and where do you see it?**
   The number of messages waiting in the queue: *Number Of Pending Messages* on the console's Queues page, or
   the `QueueSize` attribute of the queue's management bean through `/api/jolokia`.

5. **Which Camel component talks to ActiveMQ Classic 6, and what is its URI?**
   `camel-activemq6` (the starter `camel-activemq6-starter`, with `pooled-jms`), `activemq6:queue:<name>` or
   `activemq6:topic:<name>`. `activemq:` is the component for ActiveMQ 5.

6. **How does ordinary Java code hand a message to a route?**
   With a `ProducerTemplate`, sending to an endpoint, usually `direct:`. `direct:` runs the route on the caller's
   thread and returns its result or throws its exception.

7. **Why `jmsMessageType=Text` after a `marshal`?**
   `marshal` produces bytes, so Camel would send a `BytesMessage`. A `TextMessage` is readable in the console and
   by any consumer that expects text.

8. **Why is an event published after the database commit, and what gap remains?**
   Inside the transaction an event could announce an order that is then rolled back, or arrive before the order
   is visible, and the transaction would wait for the broker. After the commit, a crash or a broker outage
   between commit and send loses the event; a transactional outbox closes that gap.

9. **How does a request id cross a message broker?**
   As a message header (a JMS property, a Kafka header), set from the sender's logging context when sending and
   put into the receiver's logging context by the first step of the receiving route.

10. **Why `requestId` and not `X-Request-Id` as the header name?**
    A JMS property name must be a Java identifier; a hyphen is not allowed. Camel would encode it, and nobody but
    another Camel application could read it.

11. **What does unmarshalling do, and what does it not do?**
    It turns the message's bytes into a bean with a data format. It does not check that the bean is usable; that
    is a step after it.

12. **Spring Boot 4 uses Jackson 3. Why does a Camel route need `JavaTimeModule`?**
    Camel's Jackson data formats are Jackson 2, which needs the `java.time` module to read and write an
    `Instant`, and `WRITE_DATES_AS_TIMESTAMPS` off to write it as ISO text.

13. **What is a tolerant reader?**
    A consumer that ignores fields it does not know (`FAIL_ON_UNKNOWN_PROPERTIES` off), so that the producer can
    add fields without breaking it.

14. **A bean or a processor for the step after unmarshalling?**
    A bean for work on the body that needs no Camel type: checking, tidying, translating; it is testable alone.
    A processor when the step needs the exchange: headers, properties, the whole message.

15. **What happens to a message whose route throws, with Camel's JMS consumer as configured by default?**
    It is lost: the listener container acknowledged it before the route ran, and the default error handler only
    logs. Client acknowledgement or a transacted consumer, or an error handler with a dead-letter channel, keep it.

16. **What is a dead-letter queue?**
    Where messages go that could not be handled after their redeliveries: ActiveMQ's `ActiveMQ.DLQ`, or a
    destination of the route's choosing. A person or a tool looks at them there.

17. **Why must a message receiver be idempotent?**
    Delivery is at least once: after a crash between the work and the acknowledgement, or a redelivery, the same
    message arrives again. Twice must have the effect of once, here one confirmation per order number.

18. **How does one route read JSON and XML from the same queue?**
    A `choice` on the content, `when(body().startsWith("<"))` with the XML data format, `otherwise()` with the JSON
    one, both filling the same bean.

19. **What is a Kafka partition, and what decides which partition a record goes to?**
    An ordered log, a slice of a topic. The record's key: same key, same partition, kept in order.

20. **What is a consumer group?**
    The consumers that share a topic's partitions, each partition to one member. Every group gets every record;
    inside a group the work is shared.

21. **What is an offset, and what does `autoOffsetReset=earliest` do?**
    A record's position in its partition, and per group the bookmark of what it has read. `earliest` makes a group
    that has no committed offset start at the beginning of the topic; it changes nothing for a group that has one.

22. **What is consumer lag?**
    The difference between the end of a partition's log and the group's committed offset: how far behind the group
    is.

23. **The same event on an ActiveMQ queue and on a Kafka topic: name three differences.**
    A consumed queue message is deleted, a record stays; a second service reads a topic under its own group without
    a change, a queue would need another destination; a record can be read again by resetting an offset; with the
    receiver down the queue depth grows on ActiveMQ and the lag on Kafka.

24. **Which headers does Camel's Kafka consumer set, and what is the trap?**
    `CamelKafkaKey`, `CamelKafkaTopic`, `CamelKafkaPartition`, `CamelKafkaOffset` (`KafkaConstants`). Camel 3's
    names, `kafka.KEY` and so on, are empty in Camel 4 without an error.

25. **Why `synchronous=true` on a Kafka producer endpoint in this course?**
    Otherwise the producer completes the exchange on its own callback thread, and the steps after it lose the
    thread's logging context, the request id with it.

26. **What do `kafka-consumer-groups.sh --describe` and `kafka-console-consumer.sh --from-beginning` show?**
    The group's offset, the end of the log and the lag per partition; and every record of the topic from its
    start, which shows that reading took nothing away.

27. **How does a Camel route make an HTTP call?**
    `camel-http`: `to("http://…")`, or `toD(…)` when the URI depends on the message. The method follows the body
    unless `Exchange.HTTP_METHOD` is set; the message's headers become HTTP headers; a non-2xx answer is an
    exception.

28. **`to` or `toD`?**
    `to` is resolved once when the route is built; `toD` evaluates its URI per message. Placeholders `{{…}}` are
    resolved at start-up in both.

29. **What is the Content Enricher, and what is the aggregation strategy for?**
    A step that fetches more data from another endpoint and merges it into the message. `enrich` sends a copy;
    the strategy combines original and answer, and with `aggregateOnException` decides what a failed call means.

30. **The catalogue is down. Should the confirmation fail?**
    No: the store's name is a nicety. The strategy keeps the notice, logs a warning, and the confirmation goes out
    without the name. Short timeouts keep the queue from standing still.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

Since Day 6, order-service tells notification-service about every new order with one HTTP request, and a
confirmation is lost whenever notification-service is down at that moment. Today the event travels through a
message broker instead, with Camel routes at both ends.

- ActiveMQ Classic runs in a container beside MySQL. You find your way around its console: the queue, its depth,
  a message's body and properties.
- In order-service, a Camel **sender route** puts every `OrderPlaced` event on the queue
  `shopcentral.orders.placed` as JSON, after the order is committed, with the request id in a message header. A
  broker that is down costs a warning, never the shopper's order.
- In notification-service, a **receiver route** takes the message, unmarshals the JSON into a bean, checks and
  tidies it, and records the confirmation, under the request id of the order.
- The same queue also takes the event as **XML**, from a second sender, into the same bean.
- The same two services send and receive over **Kafka** instead, chosen by one property, and you compare a topic
  with a queue on the thing that matters: what happens to the events while the receiver is down.
- The receiver **calls the catalogue's REST API** from the route to put the store's name on the confirmation, and
  confirms the order anyway when the catalogue is down.
- `./trace.sh` follows one order from the gateway across the broker into the confirmation's row.

## Feature brief

**As** the team that runs ShopCentral, **we want** order events to travel through a message broker, with Camel
routes at both ends, **so that** a confirmation is not lost while notification-service is down, order-service
does not wait for it, and one order can still be followed by its request id from the gateway to the
confirmation.

Acceptance criteria:

1. `./mvnw verify` is green with **406 tests, none skipped**: 17 in the starter, 19 in config-server, 8 in
   discovery-server, 127 in catalog-service, 27 in pricing-service, 22 in inventory-service, 24 in
   notification-service, 99 in order-service, 63 in api-gateway.
2. An order placed on order-service answers `201`, and its event is on the queue `shopcentral.orders.placed` as a
   JMS text message whose body is the order's JSON and whose properties include `requestId` and `orderNumber`.
3. With ActiveMQ stopped, an order still answers `201` within a second, and order-service logs one warning.
4. notification-service turns the message into a confirmation whose `requestId` is the id of the order's
   request. A JSON and an XML message put on the queue by hand both become confirmations; the same message twice
   is one confirmation; a message that is not a usable notice stores nothing.
5. With notification-service stopped, two orders wait in the queue (*Number Of Pending Messages* 2) and are
   confirmed when it starts again.
6. With `ORDER_EVENTS=kafka` the same holds over the Kafka topic `shopcentral.orders.placed`: the record's key is
   the order number, the consumer group `notification-service` has a lag of 2 while the service is down, and 0
   after it started again. Only one pair of routes exists at a time.
7. A confirmation names the store, fetched from `GET /api/stores/{key}` of the catalogue under the order's request
   id. With catalog-service stopped, the confirmation goes out without the name, and a warning says why.
8. `./trace.sh` finds the order's request id in the logs of api-gateway, order-service, catalog-, inventory-,
   pricing- and notification-service, and in `notification.order_confirmations`.

How you work: a copy of the starter (or a branch), a green build after every lab, a commit after every lab if
you use Git.

## Before the session

**Stop the previous session's system first.** Run `./stop.sh` (Windows: `.\stop.cmd`) in the folder of the
session you worked in last. Its processes keep their ports otherwise, and the run script would report today's
services as up because the old ones answer its health check, while today's have failed with `Port … was
already in use`.

**You need** JDK 17 or newer, your IDE, Git on the command line, `curl`, a browser, and a running Docker engine
with the images `mysql:8.4`, `redis:7.4-alpine`, **`apache/activemq-classic:6.2.0`**, **`apache/kafka:4.4.0`**
and `testcontainers/ryuk:0.14.0`, as installed with the course's [set-up guide](../../SETUP.md). The two brokers
are new today: check with `docker image ls apache/activemq-classic` and `docker image ls apache/kafka`. The
tests start both brokers in containers of their own, so without the images the first build fails.

**Open the starter.** Copy this session's `starter/` folder to a place of your own **inside your home directory**
(Colima and Rancher Desktop share only that with containers), and open the copy in your IDE as a Maven project.
The starter is this morning's session, finished, plus some code that is not today's lesson.

**Run the first build.** The tests start their own MySQL, ActiveMQ and Kafka containers, so they need Docker but
not the Compose containers. In a terminal where `CONFIG_PORT` is not set, expected after about two and a half
minutes:

```
./mvnw verify                                               (Windows: .\mvnw.cmd verify)
```

```
[INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 127, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 16
[INFO] Tests run: 99, Failures: 0, Errors: 0, Skipped: 11
[INFO] Tests run: 63, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  02:15 min
```

The 27 skipped tests are today's work: 16 in notification-service, 11 in order-service. Seven test classes carry
`@Disabled("enable in Lab N")`, and each lab's Verify removes one or two.

**The commands of the session.**

| | macOS, Linux | Windows (PowerShell) |
|---|---|---|
| Build and test everything | `./mvnw verify` | `.\mvnw.cmd verify` |
| Run one test class | `./mvnw test -pl order-service -am -Dtest=BrokerDownTest -Dsurefire.failIfNoSpecifiedTests=false` | `.\mvnw.cmd test -pl order-service -am "-Dtest=BrokerDownTest" "-Dsurefire.failIfNoSpecifiedTests=false"` |
| Build one service's JAR | `./mvnw -q package -DskipTests -pl order-service -am` | `.\mvnw.cmd -q package -DskipTests -pl order-service -am` |
| Start what is not running | `./run.sh` | `.\run.cmd` |
| Stop one service | `kill $(cat .run/order-service.pid)` | close the minimised window `sbmc-order-service` |
| Stop everything except the containers | `./stop.sh` | `.\stop.cmd` |
| Follow one request | `./trace.sh` | `.\trace.cmd` |
| Search a log | `grep -h "events-1" logs/order-service.log` | `findstr /L /C:"events-1" logs\order-service.log` |
| A MySQL prompt | `docker compose exec mysql mysql -ushopcentral -pshopcentral` | the same |
| Kafka's tools | `docker compose exec kafka /opt/kafka/bin/kafka-topics.sh …` | the same |

All of today's code is in two modules, `order-service` (Lab 1, half of Lab 4) and `notification-service` (the
rest). `-pl <module> -am` builds the module and what it needs; name both modules, comma-separated, when a lab
changed both. Running a test class from your IDE is equivalent and quicker. In PowerShell, put every `-D…`
argument that contains a dot in double quotes, and type `curl.exe`, not `curl`.

**Start the system: the light start.** Today needs seven of the eight JVMs (no gateway until the checkpoint)
and, at first, only MySQL. Set two variables **once in the terminal you run the system from**, and from then on
`./run.sh` starts what is missing and leaves running processes alone:

```
macOS, Linux:   export INFRA="mysql"
                export START="config-server discovery-server catalog-service inventory-service pricing-service notification-service order-service"
                ./run.sh

PowerShell:     $env:INFRA="mysql"
                $env:START="config-server discovery-server catalog-service inventory-service pricing-service notification-service order-service"
                .\run.cmd
```

```
Starting the containers: mysql (MySQL 3306, Redis 6379, ActiveMQ 61616 with its console on 8161, Kafka 9092) ...
Made the configuration repository: …/local-config-repo
Starting config-server on port 8888 ...
config-server is up: http://localhost:8888/actuator/health
Starting discovery-server on port 8761 ...
discovery-server is up: http://localhost:8761/actuator/health
Starting catalog-service on port 8081 ...
Starting pricing-service on port 8082 ...
Starting inventory-service on port 8084 ...
Starting notification-service on port 8087 ...
Starting order-service on port 8083 ...
catalog-service is up: http://localhost:8081/actuator/health
…
order-service is up: http://localhost:8083/actuator/health
```

About twenty seconds once the JARs are built. `INFRA` names the containers the script starts (default: all
four), `START` the processes (default: all eight). Orders are placed on order-service's own port, 8083; nothing
today needs the gateway until the checkpoint. The data of the earlier days is in MySQL's volume and is used as
it is, so your order numbers will be higher than the ones shown here.

**Restarting one service after a lab.** Labs 1, 2, 3 and 5 change one service, Lab 4 two. The step "restart
order-service" means:

- **macOS, Linux:** stop the one process, build the one JAR, let the script start what is missing.

  ```
  kill $(cat .run/order-service.pid)
  ./mvnw -q package -DskipTests -pl order-service -am
  ./run.sh
  ```

- **Windows:** close the minimised window named `sbmc-order-service` (a running JAR cannot be replaced), then
  `.\mvnw.cmd -q package -DskipTests -pl order-service -am` and `.\run.cmd`. Or, the simple way, `.\stop.cmd` and
  `.\run.cmd --build`: everything, about a minute.
- **Any platform, by hand:** a service in a terminal of its own, from the project folder:
  `java -Xmx256m -jar order-service/target/order-service.jar`. Its log is then in that terminal, not in `logs/`.

The services are started from JARs and not with `spring-boot:run`, which fails in the parent and library
modules of a multi-module build.

**The configuration repository**, as on Day 5: `config-repo/` is what the tests read, `local-config-repo/` is
what the config server serves, made from it when missing. Today's settings are already in both. After a change
in `config-repo/`, run `./config-repo.sh --reset` (Windows: `.\config-repo.cmd --reset`) and restart the
service.

**The Windows scripts have not been run on a Windows machine by the authors** (`run.cmd`, `stop.cmd`,
`config-repo.cmd`, `trace.cmd`, `second-catalog.cmd`). If one misbehaves, use the by-hand way above and
[Troubleshooting](#troubleshooting); `jps -lm` lists the running JVMs and `taskkill /PID <pid> /F` ends one.

**Memory.** Measured on the authors' machine with each JVM at `-Xmx256m` (the scripts' `JVM_ARGS` default), a
few minutes after the start and after some orders. The physical footprint counts memory that macOS has
compressed, so it is the honest figure; the resident size the process list shows is lower.

| State | JVMs | Containers | Together |
|---|---|---|---|
| Labs 1 to 3 and 5: seven JVMs, MySQL, ActiveMQ | 2.3 GB (config-server 0.2 GB to order-service 0.5 GB) | MySQL 0.5 GB, ActiveMQ 0.2 GB | **about 3.0 GB** |
| Lab 4: the same JVMs, MySQL, ActiveMQ and Kafka | 2.35 GB | MySQL 0.5 GB, ActiveMQ 0.2 GB, Kafka 0.35 GB | **about 3.4 GB** |
| The checkpoint: eight JVMs, MySQL, Redis, ActiveMQ | 2.5 GB | 0.75 GB | **about 3.2 GB** |

**On a machine with 8 GB**, beside an IDE and a browser:

| Lab | The light start | Saves |
|---|---|---|
| 1 to 3, 5 | as above; close other programs; run tests from the IDE one class at a time with the system running, or stop the system (`./stop.sh`) for `./mvnw verify` | the test containers |
| 4 | `docker compose stop activemq` and `INFRA="mysql kafka"`: on Kafka nothing connects to ActiveMQ. Lab 5 brings it back with `INFRA="mysql activemq"`, and what waited in its queue is still there | 0.2 GB |
| any | `JVM_ARGS=-Xmx192m` (PowerShell `$env:JVM_ARGS="-Xmx192m"`) before the run script | about 0.3 GB |
| checkpoint | close the IDE for the last fifteen minutes | 1 to 2 GB |

**Ports and other settings.** Every port can be set from the environment, in every terminal you use for the
system or a script. New today:

| Variable | Default | Read by |
|---|---|---|
| `ACTIVEMQ_PORT` | 61616 | `compose.yaml` (the broker's port on your machine) and the two services (`camel.component.activemq6.broker-url`) |
| `ACTIVEMQ_CONSOLE_PORT` | 8161 | `compose.yaml` (the console and its HTTP API) |
| `ACTIVEMQ_USER`, `ACTIVEMQ_PASSWORD` | `admin`, `admin` | the broker, the console and the two services |
| `KAFKA_PORT` | 9092 | `compose.yaml` (the port, and the address Kafka advertises) and the two services (`camel.component.kafka.brokers`) |
| `INFRA` | `mysql redis activemq kafka` | the run scripts: the containers to start |
| `ORDER_EVENTS` | empty: `activemq` | the run scripts: `kafka` sets `shopcentral.order-events.transport` for every process they start |

The others are as on Day 6: `MYSQL_PORT`, `REDIS_PORT`, `CONFIG_PORT`, `DISCOVERY_PORT`, `CATALOG_PORT`,
`PRICING_PORT`, `ORDER_PORT`, `INVENTORY_PORT`, `NOTIFICATION_PORT`, `GATEWAY_PORT`, `JVM_ARGS`, `RUN_ARGS`.

```
macOS, Linux:    export ACTIVEMQ_PORT=16161 ACTIVEMQ_CONSOLE_PORT=18161 KAFKA_PORT=19192
PowerShell:      $env:ACTIVEMQ_PORT=16161; $env:ACTIVEMQ_CONSOLE_PORT=18161; $env:KAFKA_PORT=19192
```

With a moved console port, every `http://localhost:8161` in this guide becomes your port, and the `@activemq`
line at the top of `order-service/http/order-events.http` too. Kafka's own tools inside the container use
`localhost:19092` whatever `KAFKA_PORT` is (topic 4 has the reason).

**What is already there.** So that the labs stay on today's subject, the starter has:

- **`compose.yaml` with both brokers**, ActiveMQ Classic and Kafka, with their ports, accounts and small heaps;
  the run scripts with `INFRA` and `ORDER_EVENTS`; `trace.sh` and `trace.cmd`, which follow the request id across
  the broker.
- **Every dependency** in the two services' POMs: `camel-spring-boot-starter`, `camel-jackson-starter`,
  `camel-activemq6-starter`, `org.messaginghub:pooled-jms`, `camel-kafka-starter`, `jackson-datatype-jsr310`, and
  in notification-service `camel-jacksonxml-starter` and `camel-http-starter`.
- **The configuration**: `camel.component.activemq6.*` and `camel.component.kafka.brokers` in
  `config-repo/application.yml`; `shopcentral.order-events.*` (transport, queue, topic, group) in
  `config-repo/order-service.yml` and `config-repo/notification-service.yml`; the catalogue's address and the
  HTTP timeouts for Lab 5; `camelroutes` in both services' Actuator lists.
- **The old HTTP notification is gone**: `NotifyingOrderEventPublisher` and its client were removed, so in the
  starter the chain of publishers ends at the log line and nobody is told about an order. Lab 1 puts the new
  adapter in its place. `POST /api/notifications/order-placed` stays, for trying notification-service by hand.
- **The format of the message**, decided once: `OrderEventJson` in order-service and `OrderPlacedFormats.json()`
  in notification-service (the Jackson 2 settings of [topic 2](#2--a-receiver-route-a-json-message-unmarshalled-to-a-bean-and-processed)).
- **The receiving side's helpers**: `MessageRequestId` (the processor that puts the header `requestId` into the
  logging context), `OrderPlacedNoticeCheck` with its rule, `CatalogueStore`, and the store's name outside the
  route (`OrderPlacedNotice.storeName`, a column `store_name` by migration `V2`, the suffix on the confirmation's
  log line).
- **Skeletons** of every class the labs write in: the route classes with their ids and constants, empty
  `configure()` methods with `TODO`s, the imports already in place.
- **`messages/`**: three sample messages and a `README.md` with the console's steps and the Kafka commands;
  `order-service/http/order-events.http`; Postman folders *Order events with Camel (D7-S2)* in order-service and
  notification-service.
- **In the tests**: `shopcentral-testing`'s `ActiveMq` and `Kafka` containers, and a `Messaging` helper.

**Finding your way.** The starter has `TODO(lab-x.y)` comments, x the lab and y the step. IntelliJ IDEA lists
them under *View → Tool Windows → TODO*; in VS Code search for `TODO(lab-`. Every code block below is complete;
the comments in them are for reading, and you need not type them.

**For the trainer: the clock.** Lab minutes include the few minutes of teaching from the study notes that open
each lab.

| Time | Block |
|---|---|
| 11:40 | Opening: what is lost today when notification-service is down; the feature brief (5) |
| 11:45 | Lab 1 (20) |
| 12:05 | Lab 2 (20) |
| 12:25 | Lab 3 (10) |
| 12:35 | Slack: anybody's Lab 2 Verify that is not done yet |
| 12:40 | **Break.** Labs 1 to 3 are done: the build is green, the system runs on ActiveMQ |
| 12:55 | Lab 4 (25) |
| 13:20 | Lab 5 (20) |
| 13:40 | Ship it and wrap-up (5) |
| 13:45 | The day's checkpoint |

The break comes 60 minutes into the session, after Lab 3. Labs 1 and 4 are the tight ones: Lab 1 has the
broker's console to explore, Lab 4 a restart of two services and Kafka's slow command-line tools. If the room is
behind at 12:05, show the broker-down step of Lab 1 on the trainer's screen. If it is behind at 13:15, show the
consumer-group commands of Lab 4 on the trainer's screen and let the room do the stopped-receiver comparison;
that comparison is the point of the session and must not be skipped.

## Lab 1 · ActiveMQ as a Docker container; a sender route in the order service (20 min)

### Problem

Place an order (the order request of `order-service/http/order-events.http`, which uses the request id `events-1`, or):

```
curl -i -X POST http://localhost:8083/api/orders -H "Content-Type: application/json" -H "X-Request-Id: before-1" -d '{"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}'
```

```
HTTP/1.1 201
X-Request-Id: before-1
Location: /api/orders/SC-1001
```

`logs/order-service.log` ends the checkout with one line about the event, and `logs/notification-service.log`
has nothing:

```
… [before-1] c.s.o.checkout.application.CheckoutFlow  : checkout 1db034d3-… step 4/4 order: SC-1001 is stored
… [before-1] order-events                             : OrderPlaced orderNumber=SC-1001 store=in email=asha@example.com total=789412 INR
… [before-1] http.requests                            : POST /api/orders -> 201 (955 ms)
```

The HTTP notification of Day 6 has been taken out, and nothing has taken its place: the order is stored, and
nobody is told. `GET http://localhost:8083/actuator/camelroutes` answers `[]`: Camel is running in order-service
(`Apache Camel 4.23.0 (camel-1) started`, `Routes startup (total:0)` in its log) and has no route.

### Concept

A broker keeps a message until a receiver takes it. The order event goes to an ActiveMQ queue through a Camel
route: the adapter of the port hands the record to `direct:order-placed` with the request id as a header, the
route marshals it to JSON and sends it as a text message, and a failure is a warning because the order is
committed. Recap in
[Study notes §1 · A message broker](#1--a-message-broker-activemq-in-a-container-and-a-sender-route).

### Steps

1. **The broker.** Read the service `activemq` in `compose.yaml`: the image, the two ports bound to `127.0.0.1`,
   the accounts, the heap. Start it, and from now on let the run script start it too:

   ```
   docker compose up -d --wait activemq
   docker compose ps
   ```

   ```
   NAME              IMAGE                           …   STATUS                    PORTS
   sbmc-activemq-1   apache/activemq-classic:6.2.0   …   Up 12 seconds (healthy)   1099/tcp, 1883/tcp, 5672/tcp, 61613-61614/tcp, 127.0.0.1:8161->8161/tcp, 127.0.0.1:61616->61616/tcp
   sbmc-mysql-1      mysql:8.4                       …   Up 3 minutes (healthy)    33060/tcp, 127.0.0.1:3306->3306/tcp
   ```

   ```
   macOS, Linux:   export INFRA="mysql activemq"
   PowerShell:     $env:INFRA="mysql activemq"
   ```

   Open `http://localhost:8161` in a browser, log in as `admin` / `admin`, choose **Manage ActiveMQ broker**, then
   **Queues**: the list is empty. A queue is made when it is first used.

   Then read what connects the services to it: the block `camel.component.activemq6` in
   `config-repo/application.yml` (`tcp://localhost:${ACTIVEMQ_PORT:61616}`, the account), and
   `shopcentral.order-events` in `config-repo/order-service.yml` (the queue's name).

2. **`TODO(lab-1.2)` The sender route.** In
   `order-service/src/main/java/com/shopcentral/order/order/infrastructure/ActiveMqOrderEventRoute.java`, replace
   the TODO comment in `configure()` with:

   ```java
           from(CamelOrderEventPublisher.ENDPOINT)
                   .routeId(ROUTE_ID)
                   // No error handler of Camel's here: a failure goes straight back to the caller, the publisher,
                   // which knows what it means (the order stands, a warning).
                   .errorHandler(noErrorHandler())
                   // Read from the body while it still is a record: a header for the log line below, and, as a
                   // property of the JMS message, something to look at in the broker's console.
                   .setHeader("orderNumber", simple("${body.orderNumber}"))
                   .marshal(OrderEventJson.dataFormat())
                   // activemq6: the component, queue: the kind of destination, then its name.
                   // jmsMessageType=Text: marshal produced bytes, and a text message can be read in the console.
                   .to("activemq6:queue:{{shopcentral.order-events.queue}}?jmsMessageType=Text")
                   .log("OrderPlaced ${header.orderNumber} sent to the queue {{shopcentral.order-events.queue}}");
   ```

   `CamelOrderEventPublisher.ENDPOINT` is `direct:order-placed`. Open `OrderEventJson` beside it: four lines of
   Jackson that make the JSON of the message the JSON of the REST API.

3. **`TODO(lab-1.3)` The adapter.** `CamelOrderEventPublisher` implements the port `OrderEventPublisher`. It
   already passes the event on to the logging publisher; then it must hand it to the route. Replace the TODO
   comment in `publish` with:

   ```java
           try {
               camel.sendBodyAndHeader(ENDPOINT, event, REQUEST_ID, MDC.get(RequestIdFilter.MDC_KEY));
           } catch (RuntimeException failure) {
               // Not rethrown: the order exists.
               log.warn("OrderPlaced orderNumber={} was not sent ({}): no confirmation will be sent",
                       event.orderNumber(), rootCause(failure).getMessage());
           }
   ```

   `REQUEST_ID` is `"requestId"`: the header the id travels in. The route runs on this thread (`direct:`), so
   when `sendBodyAndHeader` returns, the broker has the message.

4. **`TODO(lab-1.4)` Into the chain.** `OutboxOrderEventPublisher` is the `@Primary` publisher `OrderService` is
   given; it keeps the event and calls the next one by name. In its constructor, replace the TODO comment and the
   line below it with:

   ```java
       public OutboxOrderEventPublisher(@Qualifier("camelOrderEventPublisher") OrderEventPublisher next) {
   ```

   The chain is now outbox, Camel adapter, log. `OrderService`, `CheckoutFlow` and `OrderPlaced` did not change:
   the event is still published after `CheckoutFlow` has committed the order.

### Verify

**The tests.** Remove `@Disabled("enable in Lab 1")` from `OrderEventSenderRouteTest` and `BrokerDownTest` in
`order-service/src/test/java/com/shopcentral/order/events/`, and run them (the first run pulls nothing if the
image is there; it starts ActiveMQ in a container of the test's own):

```
./mvnw test -pl order-service -am -Dtest='OrderEventSenderRouteTest,BrokerDownTest' -Dsurefire.failIfNoSpecifiedTests=false
```

PowerShell: `.\mvnw.cmd test -pl order-service -am "-Dtest=OrderEventSenderRouteTest,BrokerDownTest" "-Dsurefire.failIfNoSpecifiedTests=false"`.

```
[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.483 s -- in com.shopcentral.order.events.BrokerDownTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 13.89 s -- in com.shopcentral.order.events.OrderEventSenderRouteTest
[INFO] BUILD SUCCESS
```

Read the eight names: after an order is stored the event is on the queue as JSON; the request id travels in a
header; one order is one message; a checkout that fails sends nothing; when the broker is down, publishing does
not fail.

**The running system.** Restart order-service (see [Before the session](#before-the-session)). Its log now has
`Routes startup (total:1)` and `Started order-events-to-activemq (direct://order-placed)`. Place an order under
the request id `events-1` (the second request of `order-events.http`, or the `curl` of the Problem with
`X-Request-Id: events-1`): `201`, and in `logs/order-service.log`:

```
… [events-1] order-events                             : OrderPlaced orderNumber=SC-1002 store=in email=asha@example.com total=789412 INR
… [events-1] order-events-to-activemq                 : OrderPlaced SC-1002 sent to the queue shopcentral.orders.placed
… [events-1] http.requests                            : POST /api/orders -> 201 (540 ms)
```

**The message in the broker.** In the console, **Queues** now lists `shopcentral.orders.placed`: *Number Of
Pending Messages* 1, *Number Of Consumers* 0, *Messages Enqueued* 1. Nobody consumes the queue yet (that is
Lab 2), so the message waits. Click the queue's name, then the message's id: its body is the JSON of the event,
and its properties are `requestId` `events-1` and `orderNumber` `SC-1002`.

The same from a terminal, through the console's management API (`Jolokia`). One line each; it needs the
`Origin` header:

```
curl -s -u admin:admin -H "Origin: http://localhost" "http://localhost:8161/api/jolokia/read/org.apache.activemq:type=Broker,brokerName=localhost,destinationType=Queue,destinationName=shopcentral.orders.placed/QueueSize,ConsumerCount,EnqueueCount,DequeueCount"
```

```
{"request":{…},"value":{"QueueSize":1,"EnqueueCount":1,"ConsumerCount":0,"DequeueCount":0},"status":200}
```

```
curl -s -u admin:admin -H "Origin: http://localhost" "http://localhost:8161/api/jolokia/exec/org.apache.activemq:type=Broker,brokerName=localhost,destinationType=Queue,destinationName=shopcentral.orders.placed/browse()"
```

shortened, one message:

```
"JMSMessageID": "ID:…-53582-1796013595770-1:1:1:1:1",
"JMSDeliveryMode": "PERSISTENT",
"JMSDestination": "queue://shopcentral.orders.placed",
"StringProperties": {"orderNumber": "SC-1002", "Content_HYPHEN_Type": "application/json", "requestId": "events-1"},
"Text": "{\"orderNumber\":\"SC-1002\",\"storeKey\":\"in\",\"email\":\"asha@example.com\",\"total\":{\"currencyCode\":\"INR\",\"centAmount\":789412},\"placedAt\":\"2026-11-30T04:39:55.562786Z\"}"
```

Three things to see: the instant is ISO text, not a number; the request id is a property you can read without
opening the body; and `Content_HYPHEN_Type`. The data format set a header `Content-Type`, and Camel had to encode
the hyphen to make it a legal JMS property name: that is why our own header is called `requestId`.

**The broker down.** Stop the broker, place an order, start the broker again:

```
docker compose stop activemq
curl -s -o /dev/null -w "%{http_code} in %{time_total} s\n" -X POST http://localhost:8083/api/orders -H "Content-Type: application/json" -H "X-Request-Id: events-2" -d '{"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 1}]}'
docker compose start activemq
```

```
201 in 0.048828 s
```

```
… WARN … [events-2] order-events : OrderPlaced orderNumber=SC-1003 was not sent (Connection refused): no confirmation will be sent
```

The shopper has the order; the event for SC-1003 is lost, and the log says so. The message for SC-1002 is still
in the queue after the restart (*Number Of Pending Messages* 1): it was sent persistent and the broker stored it.
The counters *Enqueued* and *Dequeued* start again from 0; they are statistics of the broker's run, not of the
queue.

### Watch out

- **`activemq6:`, not `activemq:`.** Most examples on the web, and older Camel pages, use `activemq:` and
  `camel-activemq-starter`: that is ActiveMQ 5. With the wrong scheme the service does not start:
  `No component found with scheme: activemq`.
- **A route that is not a bean does not exist.** The class is a `@Component`; `Routes startup (total:0)` in the
  log after the restart means order-service runs the old JAR.
- **Without `jmsMessageType=Text`** the message is a `BytesMessage`: the console shows a row of numbers instead of
  JSON, and a receiver that expects text gets bytes.
- **The Jolokia API answers `403` with `Origin null is not allowed to call this agent`** without the `Origin`
  header. The console in a browser is not affected.
- **Forgetting step 4** compiles, starts and sends nothing: the route exists, `/actuator/camelroutes` lists it,
  and the chain never calls the adapter. The log has no `sent to the queue` line.
- **`failover:(tcp://…)` in the broker URL** would make the send with the broker down wait until it is back, and
  the shopper's `201` with it. `BrokerDownTest` would hang instead of passing in half a second.
- **A plain-text broker password** produces a `SECURITY WARNING` at start-up. The classroom's `admin` is excused by
  name in `camel.security.allowed-properties`; do not copy that into a real system.

### Challenge

Send the same event once more under another request id: `POST /api/orders` cannot do that (it would be a second
order), but the route can. Write a test, or a few lines in a scratch `@Component` with a `CommandLineRunner`, that
calls `ProducerTemplate.sendBodyAndHeader("direct:order-placed", …)` with an `OrderPlaced` of your own. What do
the console and the log show? Then explain why the adapter, and not the route, decides that a failure is a
warning.

### In the real world

The broker is a managed service or a cluster of its own, with TLS on 61617, an account per application, and
queues created in advance with limits on their size. The event is written to an **outbox table** in the order's
transaction and a relay sends it, so that a broker outage delays confirmations instead of losing them; Debezium
and Spring Modulith's event publication registry are common ways to build that relay. And the message gets a
schema with a version, because the day a field changes, three teams read it.

## Lab 2 · A receiver route in the notification service; the JSON message unmarshalled to a bean and processed (20 min)

### Problem

The message from Lab 1 is still waiting in the queue: *Number Of Pending Messages* 1, *Number Of Consumers* 0.
notification-service is running and has no route (`GET http://localhost:8087/actuator/camelroutes` answers
`[]`), and `GET http://localhost:8087/api/notifications/confirmations/SC-1002` answers `404`. The message needs a
consumer, the JSON a bean, and the bean the check that a controller's `@Valid` would have made.

### Concept

`from("activemq6:queue:…")` makes a JMS consumer that the broker pushes messages to. The route puts the request id
into the logging context, unmarshals the JSON into `OrderPlacedNotice`, and hands the bean to a second route that
checks and tidies it (a bean), notes the order number (a processor) and calls `ConfirmationService.orderPlaced`.
Recap in
[Study notes §2 · A receiver route](#2--a-receiver-route-a-json-message-unmarshalled-to-a-bean-and-processed).

### Steps

All three steps are in `notification-service/src/main/java/com/shopcentral/notification/confirmation/infrastructure/`.

1. **`TODO(lab-2.1)` The receiver route.** In `ActiveMqOrderPlacedRoute.java`, replace the TODO(lab-2.1) comment
   (leave the TODO(lab-3.2) below it) with:

   ```java
           // A consumer on a queue: the broker hands each message to ONE of the consumers that are connected, and
           // keeps it while there is none.
           from("activemq6:queue:{{shopcentral.order-events.queue}}")
                   .routeId(ROUTE_ID)
                   .onCompletion().process(MessageRequestId::clear).end()
                   .process(new MessageRequestId())
                   // A text message arrives as a String; one that was sent as bytes becomes one here.
                   .convertBodyTo(String.class)
                   .log("Message ${header.JMSMessageID} taken from the queue {{shopcentral.order-events.queue}}")
                   .unmarshal(OrderPlacedFormats.json())
                   .to(OrderPlacedNoticeRoute.ENDPOINT);
   ```

   Read `MessageRequestId` (pre-built): the header `requestId`, else the JMS correlation id, else a new
   `msg-xxxxxxxx`, into the MDC; `clear` takes it out again when the exchange is complete, because the consumer's
   thread goes back to waiting for the next message.

2. **`TODO(lab-2.2)` What happens to a notice.** In `OrderPlacedNoticeRoute.java`, replace the TODO(lab-2.2)
   comment (leave the two others) with:

   ```java
           from(ENDPOINT)
                   .routeId(ROUTE_ID)
                   // Transformation and processing after unmarshalling. A Spring bean checks and tidies the
                   // notice; a processor (here a lambda) notes the order number in a header for the log.
                   .bean(check, "checked")
                   .process(exchange -> exchange.getMessage().setHeader("orderNumber",
                           exchange.getMessage().getBody(OrderPlacedNotice.class).orderNumber()))
                   // The seam. The answer, ConfirmationService.Outcome, is the new body.
                   .bean(confirmations, "orderPlaced")
                   .log("OrderPlaced ${header.orderNumber} handled: confirmation sent by this message = ${body.sent}");
   ```

   `ENDPOINT` is `direct:order-placed-notice`. `.bean(confirmations, "orderPlaced")` calls the same method as
   `POST /api/notifications/order-placed`; its answer, an `Outcome`, becomes the body, hence `${body.sent}`.

3. **`TODO(lab-2.3)` The transformation.** In `OrderPlacedNoticeCheck.java`, the check is there; the tidying is not.
   Replace the TODO comment and the line `return notice;` with:

   ```java
           return notice.withEmail(notice.email().trim().toLowerCase(Locale.ROOT));
   ```

### Verify

**The test.** Remove `@Disabled("enable in Lab 2")` from
`notification-service/src/test/java/com/shopcentral/notification/messaging/OrderPlacedReceiverRouteTest.java`:

```
./mvnw test -pl notification-service -am -Dtest=OrderPlacedReceiverRouteTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 10.21 s -- in com.shopcentral.notification.messaging.OrderPlacedReceiverRouteTest
[INFO] BUILD SUCCESS
```

Two of the seven names are the session's argument: `theSameMessageTwiceSendsOneConfirmation` and
`theRequestIdOfTheMessageIsOnEveryLogLineAndInTheRow`.

**The message that waited.** Restart notification-service. The message of Lab 1 is taken within a second of the
start, and `logs/notification-service.log` has:

```
… Routes startup (total:2)
…     Started order-placed-from-activemq (activemq6://queue:shopcentral.orders.placed)
…     Started order-placed-notice (direct://order-placed-notice)
… [.orders.placed]] [events-1] order-placed-from-activemq : Message ID:…-53582-1796013595770-1:1:1:1:1 taken from the queue shopcentral.orders.placed
… [.orders.placed]] [events-1] order-confirmations        : Confirmation of SC-1002 sent to asha@example.com: 789412 INR to pay
… [.orders.placed]] [events-1] order-placed-notice        : OrderPlaced SC-1002 handled: confirmation sent by this message = true
```

`events-1` is the id of the request that placed the order in Lab 1, minutes ago, in another process: it crossed
the broker in the header. `[.orders.placed]]` is the end of the consumer thread's name. The console: *Number Of
Pending Messages* 0, *Number Of Consumers* 1. And the row:

```
curl -s "http://localhost:8087/api/notifications/confirmations?email=asha@example.com"
```

```
[{"orderNumber":"SC-1002","storeKey":"in","email":"asha@example.com","total":{"currencyCode":"INR","centAmount":789412},"placedAt":"2026-11-30T04:39:55.562786Z","sentAt":"2026-11-30T04:40:33.581035Z","requestId":"events-1","storeName":null}, …]
```

`storeName` is `null` until Lab 5.

**A message by hand.** Put the JSON of `messages/order-placed.json` on the queue through the console's HTTP API
(or the console's **Send To**, pasting the file's content into *Message body*):

```
curl -u admin:admin -H "Content-Type: text/plain" -d @messages/order-placed.json "http://localhost:8161/api/message/shopcentral.orders.placed?type=queue"
```

```
Message sent
```

```
… [msg-b5ebe878] order-placed-from-activemq : Message ID:a8a6127fe0ea-40035-1796013613971-4:1:1:1:1 taken from the queue shopcentral.orders.placed
… [msg-b5ebe878] order-confirmations        : Confirmation of SC-9001 sent to asha@example.com: 789412 INR to pay
… [msg-b5ebe878] order-placed-notice        : OrderPlaced SC-9001 handled: confirmation sent by this message = true
```

No `requestId` property on this message, so the route made one, `msg-…`. Send the same file again: `confirmation
sent by this message = false`, and still one row for SC-9001. (If you sent SC-9001 by hand to
`POST /api/notifications/order-placed` on Day 6, it is `false` the first time already: that is the same
idempotence.)

**The rows**, in the table the trace reads:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral -e "SELECT order_number, email, request_id, store_name FROM notification.order_confirmations ORDER BY id DESC LIMIT 2"
```

```
order_number	email	request_id	store_name
SC-9001	asha@example.com	msg-b5ebe878	NULL
SC-1002	asha@example.com	events-1	NULL
```

**A message that is not an order.** `messages/not-an-order.json` has an empty order number and an address
without `@`:

```
curl -u admin:admin -H "Content-Type: text/plain" -d @messages/not-an-order.json "http://localhost:8161/api/message/shopcentral.orders.placed?type=queue"
```

```
… ERROR … [msg-7481a66a] o.a.c.p.e.DefaultErrorHandler : Failed delivery for (MessageId: ID:… on ExchangeId: …) at order-placed-notice. Exhausted after delivery attempt: 1 caught: java.lang.IllegalArgumentException: Not a usable order-placed message: orderNumber, storeKey, an e-mail address, total and placedAt are required
… (Camel's message history and a stack trace)
… WARN  … o.a.c.c.jms.EndpointMessageListener : Execution of JMS message listener failed. Caused by: [org.apache.camel.RuntimeCamelException - java.lang.IllegalArgumentException: Not a usable order-placed message: …]
```

Nothing is stored, and the console shows *Number Of Pending Messages* 0: **the message is gone.** It was
acknowledged before the route ran (study notes, "Acknowledgement"), there is no redelivery and no dead-letter
queue. Remember this line; D8-S2 repairs it.

**The point of the queue.** Stop notification-service (macOS, Linux `kill $(cat .run/notification-service.pid)`;
Windows: close its window), and place two orders:

```
curl -s -o /dev/null -w "%{http_code}\n" -X POST http://localhost:8083/api/orders -H "Content-Type: application/json" -H "X-Request-Id: while-down-1" -d '{"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 1}]}'
curl -s -o /dev/null -w "%{http_code}\n" -X POST http://localhost:8083/api/orders -H "Content-Type: application/json" -H "X-Request-Id: while-down-2" -d '{"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 1}]}'
```

Two `201`s. The console, or the first Jolokia request of Lab 1: `"QueueSize":2,"ConsumerCount":0`. Start
notification-service again (`./run.sh`, or `.\run.cmd`): within a second of its start, `QueueSize` 0 and

```
… [while-down-1] order-confirmations : Confirmation of SC-1004 sent to asha@example.com: 149900 INR to pay
… [while-down-2] order-confirmations : Confirmation of SC-1005 sent to asha@example.com: 149900 INR to pay
```

On Day 6 these two confirmations were lost, with a warning in order-service. Today they waited.

### Watch out

- **`onCompletion` and the MDC.** Without `MessageRequestId::clear` the consumer's thread keeps the last id, and
  the lines of the *next* message that has none would carry the previous order's id until `MessageRequestId`
  replaces it. With a pool of consumers that is wrong lines in the wrong traces.
- **Two JSON libraries.** `OrderPlacedFormats` imports `com.fasterxml.jackson.databind.ObjectMapper` (Jackson 2,
  Camel's). The IDE may offer `tools.jackson.databind.ObjectMapper` (Jackson 3, Spring's) first; it does not fit
  `JacksonDataFormat`, and the compile error looks like a typo.
- **The bean's return value is the new body.** With the starter's `return notice;` the address goes on as it
  came (the test sends `"  Ravi.K@Example.COM "`), and `afterUnmarshallingTheNoticeIsCheckedAndTidied` fails. A method
  that returned `void` would leave the body as it was.
- **A failing message is lost on Day 7.** Do not test with messages you care about; and do not take "the queue is
  empty" as "everything was handled". The ERROR line is the only trace.
- **A message put on the queue while the receiver runs on Kafka** (Lab 4) waits there until the receiver is back
  on ActiveMQ.

### Challenge

Stop the *route* instead of the service. Camel's Actuator endpoint can stop and start routes, but in this state it
is read-only: `curl -X POST -H "Content-Type: application/json" http://localhost:8087/actuator/camelroutes/order-placed-from-activemq/stop`
answers `500`, and the log says `Read only: write action STOP is not allowed`. (Without the `Content-Type` header
the answer is `415`: the endpoint takes an optional JSON body and insists on being told its
type.) Allow it in
**`local-config-repo/notification-service.yml`**, under `management:` beside `endpoints:`:

```yaml
  endpoint:
    camelroutes:
      read-only: false
```

Commit (`git -C local-config-repo commit -am "Routes may be stopped"`), restart notification-service, stop the
route (`204`), place an order, look at the queue (*Pending* 1, *Consumers* 0), start the route
(`…/order-placed-from-activemq/start`, `204`): the confirmation appears. What can an operator do with this that
stopping the service cannot? Undo it with `git -C local-config-repo revert --no-edit HEAD` and restart notification-service once more;
the setting only changes at a restart. (D8-S2 makes it the
configuration of the course.)

### In the real world

A receiver runs as several instances on one queue, with `concurrentConsumers` above one where order does not
matter, and with a transacted or client-acknowledged consumer and a dead-letter queue that somebody watches:
"the DLQ is not empty" is a standard alert. Messages carry a correlation id the way ours carry `requestId`, and
the idempotent receiver is a table of processed message ids or, as here, a natural key with a unique constraint.

## Lab 3 · An XML message on the same queue (10 min)

### Problem

An older till system publishes the same event as XML, to the same queue. Put it there:

```
curl -u admin:admin -H "Content-Type: text/plain" -d @messages/order-placed.xml "http://localhost:8161/api/message/shopcentral.orders.placed?type=queue"
```

The route unmarshals it as JSON, which fails at the first `<`: an ERROR line with
`com.fasterxml.jackson.core.JsonParseException: Unexpected character ('<' (code 60))`, and, as in Lab 2, the
message is gone.

### Concept

`camel-jacksonxml` reads the same message as XML into the same record: element names are property names. The
route has to pick the data format per message, so it gets a first `choice`: `when(body().startsWith("<"))` XML,
`otherwise()` JSON, `end()`. D8-S1 teaches `choice` properly; today it is the smallest form of it. Recap in
[Study notes §3 · An XML message on the same queue](#3--an-xml-message-on-the-same-queue).

### Steps

1. **`TODO(lab-3.1)` The XML data format.** In `OrderPlacedFormats.java` (same folder as Lab 2), replace the TODO
   comment and the `throw` in `xml()` with:

   ```java
           XmlMapper mapper = new XmlMapper();
           mapper.registerModule(new JavaTimeModule());
           mapper.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
           return new JacksonXMLDataFormat(mapper, OrderPlacedNotice.class);
   ```

2. **`TODO(lab-3.2)` Two formats, one route.** In `ActiveMqOrderPlacedRoute.java`, delete the TODO(lab-3.2)
   comment, and replace the line `.unmarshal(OrderPlacedFormats.json())` of Lab 2 with:

   ```java
                   .choice()
                       .when(body().startsWith("<"))
                           // The XML message, into the same bean.
                           .unmarshal(OrderPlacedFormats.xml())
                       .otherwise()
                           // The JSON message.
                           .unmarshal(OrderPlacedFormats.json())
                   .end()
   ```

   The `.to(OrderPlacedNoticeRoute.ENDPOINT)` after it stays: both branches continue there.

### Verify

**The tests.** Remove `@Disabled("enable in Lab 3")` from `XmlOrderPlacedMessageTest`, and run it with Lab 2's:

```
./mvnw test -pl notification-service -am -Dtest='XmlOrderPlacedMessageTest,OrderPlacedReceiverRouteTest' -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 9.709 s -- in com.shopcentral.notification.messaging.XmlOrderPlacedMessageTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.819 s -- in com.shopcentral.notification.messaging.OrderPlacedReceiverRouteTest
[INFO] BUILD SUCCESS
```

**The XML message.** Restart notification-service and send the XML again (the `curl` of the Problem):

```
… [msg-f0226efb] order-placed-from-activemq : Message ID:a8a6127fe0ea-40035-1796013613971-4:2:1:1:1 taken from the queue shopcentral.orders.placed
… [msg-f0226efb] order-confirmations        : Confirmation of SC-9002 sent to meera@example.com: 4999 GBP to pay
… [msg-f0226efb] order-placed-notice        : OrderPlaced SC-9002 handled: confirmation sent by this message = true
```

`GET http://localhost:8087/api/notifications/confirmations/SC-9002`:

```
{"orderNumber":"SC-9002","storeKey":"uk","email":"meera@example.com","total":{"currencyCode":"GBP","centAmount":4999},"placedAt":"2026-12-09T09:30:00Z","sentAt":"2026-11-30T04:40:43.997028Z","requestId":"msg-f0226efb","storeName":null}
```

Send `order-placed.json` once more too: still JSON, still `false` for SC-9001. One queue, two formats, one bean,
one confirmation per order. `messages/README.md` has both requests, and the console steps.

### Watch out

- **The `choice` needs its `end()`.** Without it, the `.to(…)` after it belongs to the `otherwise` branch: JSON
  messages are confirmed and XML messages are unmarshalled and then go nowhere, without an error.
- **`body().startsWith("<")` is a predicate on the text.** It works because the body was converted to a `String`
  first (`convertBodyTo` in Lab 2). An XML message with a byte-order mark or a leading blank line would take the
  JSON branch; `messages/order-placed.xml` has neither.
- **The root element's name is not checked.** `<order>` or `<anything>` fills the same record. A real contract
  would be an XSD, validated in the route before the `unmarshal` (Camel has a `validator:` component).
- **XML has no numbers.** `<centAmount>4999</centAmount>` is text that Jackson converts because the record says
  `long`; `<centAmount>49.99</centAmount>` fails the conversion, and the message is lost as in Lab 2.

### Challenge

Use the console's **Send To** form instead of `curl`: paste the XML, and fill in *Correlation ID* with an id of
your own. Which line of `MessageRequestId` makes that the request id in the log and in the row? Then send a JSON
message with an extra field, `"channel": "app"`: what happens, and which setting of `OrderPlacedFormats` decides
it?

### In the real world

XML on a queue usually comes from systems that are older than the team that reads it: a point-of-sale system, an
ERP, a bank. It comes with an XSD and namespaces, and the route validates and translates it into the team's own
model at the edge, exactly as this morning's supplier feed was translated. A queue that carries two formats
is a transition state; the usual end is one format per destination, or a header (`Content-Type`) that says which
one a message is, and a `choice` on the header rather than on the first character.

## Lab 4 · Sending and receiving on Kafka with Camel (25 min)

### Problem

A second team, analytics, wants every order event too, and wants to read last week's again when its report
changes. On the queue each message goes to one consumer and is deleted when it is taken: a second consumer would
steal confirmations from notification-service, and nothing can be read twice. The company's event platform is
Kafka. The same two services should send and receive there, chosen by configuration, without touching the
checkout or `ConfirmationService`.

### Concept

A Kafka topic is a log: records stay, the key (the order number) picks the partition, and each consumer group
keeps its own offset. Two more route classes start and end at the same `direct:` endpoints as the ActiveMQ ones,
and `@ConditionalOnProperty` on all four makes one pair exist at a time. Recap in
[Study notes §4 · Kafka with Camel](#4--kafka-with-camel-topics-partitions-consumer-groups-and-offsets).

### Steps

Read first: the service `kafka` in `compose.yaml` (KRaft, the two listeners, the heap),
`camel.component.kafka.brokers` in `config-repo/application.yml`, and `transport`, `topic` and `group` under
`shopcentral.order-events` in the two services' files in `config-repo/`.

1. **`TODO(lab-4.1)` One pair at a time.** The two Kafka route classes already carry
   `@ConditionalOnProperty(name = "shopcentral.order-events.transport", havingValue = "kafka")`. The two ActiveMQ
   classes need the opposite. In `order-service/…/order/infrastructure/ActiveMqOrderEventRoute.java` **and** in
   `notification-service/…/confirmation/infrastructure/ActiveMqOrderPlacedRoute.java`, replace the TODO(lab-4.1)
   comment above `@Component` by nothing, and add below `@Component`:

   ```java
   @ConditionalOnProperty(name = "shopcentral.order-events.transport", havingValue = "activemq",
           matchIfMissing = true)
   ```

   Without this, with `transport` set to `kafka` both sender routes would start from `direct:order-placed`, and
   order-service would not start: a `direct:` endpoint takes one consumer.

2. **`TODO(lab-4.2)` The sender route for Kafka.** In
   `order-service/src/main/java/com/shopcentral/order/order/infrastructure/KafkaOrderEventRoute.java`, replace the
   TODO comment in `configure()` with:

   ```java
           from(CamelOrderEventPublisher.ENDPOINT)
                   .routeId(ROUTE_ID)
                   .errorHandler(noErrorHandler())
                   .setHeader("orderNumber", simple("${body.orderNumber}"))
                   // The record's key: records with the same key go to the same partition and keep their order.
                   .setHeader(KafkaConstants.KEY, simple("${body.orderNumber}"))
                   .marshal(OrderEventJson.dataFormat())
                   .convertBodyTo(String.class)
                   // Kafka's client waits a minute for a broker that is not there, and two more for a record it
                   // could not deliver. The shopper's request is waiting behind this line: a few seconds, no more.
                   // synchronous=true: the producer answers on a thread of its own, and without this the rest of
                   // the route would run there, where the logging context has no request id.
                   .to("kafka:{{shopcentral.order-events.topic}}?maxBlockMs=3000&requestTimeoutMs=3000"
                           + "&deliveryTimeoutMs=4000&lingerMs=0&synchronous=true")
                   .log("OrderPlaced ${header.orderNumber} sent to the topic {{shopcentral.order-events.topic}}");
   ```

   Compare it with Lab 1's route line by line: the key and the endpoint are new; the adapter, the publisher chain
   and the JSON are the same.

3. **`TODO(lab-4.3)` The receiver route for Kafka.** In
   `notification-service/src/main/java/com/shopcentral/notification/confirmation/infrastructure/KafkaOrderPlacedRoute.java`,
   replace the TODO comment in `configure()` with:

   ```java
           from("kafka:{{shopcentral.order-events.topic}}?groupId={{shopcentral.order-events.group}}"
                   + "&autoOffsetReset=earliest")
                   .routeId(ROUTE_ID)
                   .onCompletion().process(MessageRequestId::clear).end()
                   // Kafka's headers are bytes; the processor reads the request id from them.
                   .process(new MessageRequestId())
                   // The consumer describes the record in headers: CamelKafkaKey, CamelKafkaTopic, ...
                   .log("Record ${header.CamelKafkaKey} taken from the topic ${header.CamelKafkaTopic} "
                           + "(partition ${header.CamelKafkaPartition}, offset ${header.CamelKafkaOffset})")
                   .unmarshal(OrderPlacedFormats.json())
                   .to(OrderPlacedNoticeRoute.ENDPOINT);
   ```

   It ends where the ActiveMQ route ends, at `direct:order-placed-notice`: the check, the tidying and the
   confirmation are not written twice.

### Verify

**The tests.** Remove `@Disabled("enable in Lab 4")` from `OrderEventsOverKafkaTest` (order-service, `events`)
and from the class `OrderPlacedOverKafkaTest` (notification-service, `messaging`); leave the `@Disabled` on its
method `aRecordOnTheTopicBecomesAConfirmationUnderItsRequestId`, which also expects Lab 5's store name. Both
classes start an application of their own with `transport` set to `kafka`, and Kafka in a container:

```
./mvnw test -pl order-service,notification-service -am -Dtest='OrderEventsOverKafkaTest,OrderPlacedOverKafkaTest' -Dsurefire.failIfNoSpecifiedTests=false
```

```
[WARNING] Tests run: 3, Failures: 0, Errors: 0, Skipped: 1, Time elapsed: 10.93 s -- in com.shopcentral.notification.messaging.OrderPlacedOverKafkaTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 16.00 s -- in com.shopcentral.order.events.OrderEventsOverKafkaTest
[INFO] BUILD SUCCESS
```

Run Lab 1's and Lab 2's tests again as well: with the property not set, the ActiveMQ pair is still the one that
exists (`theSenderRouteForActiveMqIsTheOneThatExists`).

**Switch the running system to Kafka.** Stop the two services, build both, start Kafka with them, with the
property set for both through `ORDER_EVENTS`:

```
macOS, Linux:
  kill $(cat .run/order-service.pid) $(cat .run/notification-service.pid)
  ./mvnw -q package -DskipTests -pl order-service,notification-service -am
  export INFRA="mysql activemq kafka" ORDER_EVENTS=kafka
  ./run.sh

PowerShell (close the windows sbmc-order-service and sbmc-notification-service first):
  .\mvnw.cmd -q package -DskipTests -pl order-service,notification-service -am
  $env:INFRA="mysql activemq kafka"; $env:ORDER_EVENTS="kafka"
  .\run.cmd
```

```
 Container sbmc-kafka-1  Healthy
Order events travel over kafka
…
Starting notification-service on port 8087 ...
Starting order-service on port 8083 ...
…
order-service is up: http://localhost:8083/actuator/health
```

About ten seconds, Kafka's first start included. Which routes exist now:

```
curl -s http://localhost:8083/actuator/camelroutes          [{"id":"order-events-to-kafka", … "status":"Started"}]
curl -s http://localhost:8087/actuator/camelroutes          order-placed-notice, order-placed-from-kafka: Started
```

No ActiveMQ route in either. **Place an order** under `kafka-1` (the `curl` of Lab 1 with that id):

```
order-service:         … [kafka-1] order-events-to-kafka     : OrderPlaced SC-1007 sent to the topic shopcentral.orders.placed
notification-service:  … [kafka-1] order-placed-from-kafka   : Record SC-1007 taken from the topic shopcentral.orders.placed (partition 0, offset 0)
                       … [kafka-1] order-confirmations       : Confirmation of SC-1007 sent to asha@example.com: 789412 INR to pay
                       … [kafka-1] order-placed-notice       : OrderPlaced SC-1007 handled: confirmation sent by this message = true
```

The key is the order number, the topic has one partition, and this was its first record. The request id
crossed Kafka as a record header.

**The topic, from inside the container.** Every record since the topic was made, with its key and headers
(the command waits for more; Ctrl+C, or it stops by itself after the timeout):

```
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:19092 --topic shopcentral.orders.placed --from-beginning --formatter-property print.key=true --formatter-property print.headers=true --timeout-ms 8000
```

```
requestId:kafka-1,orderNumber:SC-1007,Content-Type:application/json	SC-1007	{"orderNumber":"SC-1007","storeKey":"in","email":"asha@example.com","total":{"currencyCode":"INR","centAmount":789412},"placedAt":"2026-11-30T04:42:47.428458Z"}
…
Processed a total of 2 messages
```

The counts and offsets in this lab depend on how many order events went over Kafka before on your
machine. On a topic used for the first time in this lab you see one record fewer here, and the offsets below
are one lower; the lag, which is what this lab is about, is the same.

(Followed by a `TimeoutException` from the tool when `--timeout-ms` ends: that is how it stops.) Kafka's headers
allow a hyphen: `Content-Type` arrives as it was set. Each `docker compose exec` of a Kafka tool starts a JVM in
the container and takes a few seconds.

How far the group `notification-service` has read:

```
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:19092 --describe --group notification-service
```

```
GROUP                TOPIC                     PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG             CONSUMER-ID                                    HOST         CLIENT-ID
notification-service shopcentral.orders.placed 0          2               2               0               consumer-notification-service-1-3f51d663-…     /172.23.0.1  consumer-notification-service-1
```

**The receiver down, once more.** As in Lab 2: stop notification-service, place two orders (`kafka-down-1`,
`kafka-down-2`), and describe the group:

```
Consumer group 'notification-service' has no active members.

GROUP                TOPIC                     PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG             CONSUMER-ID
notification-service shopcentral.orders.placed 0          2               4               2               -
```

Start notification-service again (`./run.sh`, `.\run.cmd`: `ORDER_EVENTS` is still set in that terminal):

```
… [kafka-down-1] order-placed-from-kafka : Record SC-1009 taken from the topic shopcentral.orders.placed (partition 0, offset 2)
… [kafka-down-1] order-confirmations     : Confirmation of SC-1009 sent to asha@example.com: 149900 INR to pay
… [kafka-down-2] order-placed-from-kafka : Record SC-1010 taken from the topic shopcentral.orders.placed (partition 0, offset 3)
… [kafka-down-2] order-confirmations     : Confirmation of SC-1010 sent to asha@example.com: 149900 INR to pay
```

and the group's `CURRENT-OFFSET` is 4, `LAG` 0. Now read the topic from the beginning again (the console consumer
above): all four records are still there. **Compare with Lab 2:**

| Receiver down, two orders placed | ActiveMQ queue (Lab 2) | Kafka topic (now) |
|---|---|---|
| Where the events are | in the queue: *Pending* 2 | in the log, as every record is: `LOG-END-OFFSET` 4 |
| What shows the backlog | the queue depth | the group's lag, 2 |
| When the receiver is back | both confirmed; the queue is empty | both confirmed; the offset moves to 4 |
| Afterwards | the messages are deleted | the records stay for a week; another group can read all of them |
| Day 6, over HTTP | both confirmations lost | |

**A record by hand.** The console producer sends one record per line, without a key:

```
docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:19092 --topic shopcentral.orders.placed < messages/order-placed.json
```

```
… [msg-38c17222] order-placed-from-kafka : Record  taken from the topic shopcentral.orders.placed (partition 0, offset 4)
… [msg-38c17222] order-placed-notice     : OrderPlaced SC-9001 handled: confirmation sent by this message = false
```

No key (the double space after `Record`), no request id header, so a `msg-…` id; and SC-9001 was confirmed in
Lab 2 over ActiveMQ, so it is not confirmed again. In PowerShell, `<` is not supported: use
`Get-Content messages/order-placed.json | docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:19092 --topic shopcentral.orders.placed`.

### Watch out

- **`${header[kafka.KEY]}` is empty.** Camel 3 named the headers `kafka.KEY`, `kafka.TOPIC`, `kafka.PARTITION`,
  `kafka.OFFSET`, and much material still does. In Camel 4 they are `CamelKafkaKey` and so on, and a wrong name is
  silently empty: the log line reads `Record  taken from the topic  (partition , offset )`. In Java use
  `KafkaConstants.KEY`.
- **Without `synchronous=true`** the sender's log line `sent to the topic` has no request id: it runs on the Kafka
  producer's own thread, where the MDC is empty. `OrderEventsOverKafkaTest` would still pass; the trace would not.
- **Changing the transport in one service only** (`--shopcentral.order-events.transport=kafka` for order-service
  alone, or a change in one file of `config-repo/`): orders are placed, the events go to a topic nobody reads, and
  no confirmation appears. `ORDER_EVENTS` sets it for both.
- **`autoOffsetReset=earliest` only applies to a group without an offset.** Rename the group and the new group
  reads the whole topic again: every order of the day comes back, and only the idempotent confirmation keeps the
  shoppers from a second e-mail.
- **Kafka's tools inside the container use `localhost:19092`**, the second listener. With `localhost:9092` they
  work only while `KAFKA_PORT` is 9092; with a moved port they hang reconnecting to an address that does not
  exist inside the container.
- **`--property` is deprecated** in this Kafka's console consumer; it still works with a warning. Older material,
  and `messages/README.md`, use it; `--formatter-property` is the new name.
- **A message put on the ActiveMQ queue now waits there**: the ActiveMQ receiver does not exist while the
  services run on Kafka.
- **One partition, two instances**: a second notification-service in the same group gets no partition and reads
  nothing. Parallelism in Kafka is bounded by the number of partitions.

### Challenge

Be the analytics team: read the topic as a group of your own, from the start, and look at both groups:

```
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:19092 --topic shopcentral.orders.placed --group analytics --from-beginning --timeout-ms 8000
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:19092 --describe --all-groups
```

How many records did `analytics` get, and did notification-service's offset move? Run the first command again:
why does it now print nothing? Then make the topic three partitions
(`kafka-topics.sh --bootstrap-server localhost:19092 --alter --topic shopcentral.orders.placed --partitions 3`),
place three orders, and find out with the console consumer (`--formatter-property print.partition=true`) where each
went and why.

### In the real world

Topics are created in advance with a partition count chosen for the expected parallelism and a replication
factor of three, and producers use `acks=all` with idempotence on. Records carry a schema (Avro or Protobuf with
a schema registry) so that producers and consumers can change at different times. Consumer lag is the first
number on the dashboard of every consuming service. And a team that needs "send to Kafka only if the database
commit happened" builds the outbox of Lab 1's *In the real world*, often with Debezium reading the outbox table
into Kafka.

## Lab 5 · Calling the catalogue's REST API from a route (20 min)

### Problem

The confirmation says `789412 INR to pay`, and the shopper does not know in which of the shops. The event carries
the store's key, `in`, and the store's name is in the catalogue: `GET http://localhost:8081/api/stores/in`
answers `{"key":"in","name":"ShopCentral India","countryCode":"IN","currencyCode":"INR"}`. The order event should
not grow a field for every wish of every receiver; the receiver asks.

### Concept

An `http:` endpoint sends the message as a request: the method follows the body unless `Exchange.HTTP_METHOD`
says otherwise, the message's headers become HTTP headers, a non-2xx answer is an exception. `toD` computes the URI
per message. `enrich` sends a copy of the notice to that call and lets an `AggregationStrategy` merge the answer,
or decide that a failed call changes nothing. Recap in
[Study notes §5 · Calling a REST API from a route](#5--calling-a-rest-api-from-a-route).

### Steps

Read first: `shopcentral.notification.catalog-url` and `camel.component.http.*` in
`config-repo/notification-service.yml` (the address by port, timeouts of one and two seconds), `CatalogueStore`,
and `withStoreName` in `OrderPlacedNotice`.

1. **`TODO(lab-5.1)` The HTTP call.** In `OrderPlacedNoticeRoute.java`, replace the TODO(lab-5.1) comment with a
   second route in the same `configure()`:

   ```java
           from("direct:store-of-order")
                   .routeId(STORE_ROUTE_ID)
                   // A failure goes back to the enrich that called, which has an answer to it.
                   .errorHandler(noErrorHandler())
                   .setProperty("storeKey", simple("${body.storeKey}"))
                   // The http component sends the headers of the message as HTTP headers and the body as the
                   // request's body. Everything goes but the request id, which travels on under its HTTP name.
                   .setHeader("X-Request-Id", header(MessageRequestId.HEADER))
                   .removeHeaders("*", "X-Request-Id")
                   .setHeader("Accept", constant("application/json"))
                   .setHeader(Exchange.HTTP_METHOD, constant("GET"))
                   .setBody(constant(null))
                   // toD: a "dynamic to", its URI is computed per message.
                   .toD("{{shopcentral.notification.catalog-url}}/api/stores/${exchangeProperty.storeKey}")
                   .unmarshal(OrderPlacedFormats.json(CatalogueStore.class));
   ```

   The store's key is kept in an exchange property before the body is emptied: properties are not headers, so
   `removeHeaders` leaves it, and it is never sent.

2. **`TODO(lab-5.2)` Putting the answer into the notice.** In `WithStoreName.java`, replace the TODO comment and
   the line `return original;` in `aggregate` with:

   ```java
           OrderPlacedNotice notice = original.getMessage().getBody(OrderPlacedNotice.class);
           CatalogueStore store = answer == null || answer.getException() != null ? null
                   : answer.getMessage().getBody(CatalogueStore.class);
           if (store == null || store.name() == null) {
               log.warn("The catalogue did not give the name of store '{}' ({}): the confirmation of {} goes out "
                       + "without it", notice.storeKey(), reason(answer), notice.orderNumber());
               return original;
           }
           original.getMessage().setBody(notice.withStoreName(store.name()));
           return original;
   ```

3. **`TODO(lab-5.3)` The enrich.** Back in `OrderPlacedNoticeRoute.java`, delete the TODO(lab-5.3) comment, and
   insert between the `.process(…)` step and the comment `// The seam.` of Lab 2:

   ```java
                   // The Content Enricher: the notice goes to the route below as a copy, and WithStoreName merges
                   // what comes back into the notice that travels on. true: the strategy is asked even when the
                   // call failed.
                   .enrich("direct:store-of-order", new WithStoreName(), true)
   ```

### Verify

**The tests.** Remove `@Disabled("enable in Lab 5")` from `StoreNameFromCatalogueTest`, and the method-level
`@Disabled("enable in Lab 5: …")` in `OrderPlacedOverKafkaTest`. The catalogue in these tests is WireMock, a fake
HTTP server in the test's JVM:

```
./mvnw test -pl notification-service -am -Dtest='StoreNameFromCatalogueTest,OrderPlacedOverKafkaTest' -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 11.49 s -- in com.shopcentral.notification.messaging.OrderPlacedOverKafkaTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 1.099 s -- in com.shopcentral.notification.messaging.StoreNameFromCatalogueTest
[INFO] BUILD SUCCESS
```

`theHttpRequestCarriesTheRequestIdAndNothingOfTheMessage` and `whenTheCatalogueIsDownTheConfirmationGoesOutWithoutTheName`
are the two rules of this lab.

**Back to ActiveMQ, with the new receiver.** Stop both services, clear `ORDER_EVENTS`, build notification-service,
start:

```
macOS, Linux:
  kill $(cat .run/order-service.pid) $(cat .run/notification-service.pid)
  unset ORDER_EVENTS; export INFRA="mysql activemq"
  ./mvnw -q package -DskipTests -pl notification-service -am
  ./run.sh

PowerShell (close the windows sbmc-order-service and sbmc-notification-service first):
  Remove-Item Env:ORDER_EVENTS; $env:INFRA="mysql activemq"
  .\mvnw.cmd -q package -DskipTests -pl notification-service -am
  .\run.cmd
```

`GET http://localhost:8087/actuator/camelroutes`: `order-placed-notice`, `store-of-order`,
`order-placed-from-activemq`. Place an order under `store-1`:

```
notification-service:  … [store-1] order-placed-from-activemq : Message ID:…-54228-1796013893527-1:1:1:1:1 taken from the queue shopcentral.orders.placed
                       … [store-1] order-confirmations        : Confirmation of SC-1011 sent to asha@example.com: 789412 INR to pay (ShopCentral India)
                       … [store-1] order-placed-notice        : OrderPlaced SC-1011 handled: confirmation sent by this message = true
catalog-service:       … [store-1] http.requests              : GET /api/stores/in -> 200 (2 ms)
```

The catalogue's line is the call of the route: the same request id, a third process. And the row,
`GET http://localhost:8087/api/notifications/confirmations?email=asha@example.com`, first entry:

```
{"orderNumber":"SC-1011","storeKey":"in","email":"asha@example.com","total":{"currencyCode":"INR","centAmount":789412},"placedAt":"2026-11-30T04:44:53.323168Z","sentAt":"2026-11-30T04:44:53.692524Z","requestId":"store-1","storeName":"ShopCentral India"}
```

**The catalogue down.** Stop catalog-service (`kill $(cat .run/catalog-service.pid)`; Windows: close
`sbmc-catalog-service`). No order can be placed now (the checkout needs the catalogue), so put a message on the
queue by hand: copy `messages/order-placed.json` to `messages/catalogue-down.json`, change `SC-9001` to `SC-9003`
in the copy, and send it as in Lab 2 (`-d @messages/catalogue-down.json`). In `logs/notification-service.log`:

```
… WARN … [msg-b854d672] c.s.n.c.infrastructure.WithStoreName : The catalogue did not give the name of store 'in' (Connect to http://localhost:8081 failed: Connection refused): the confirmation of SC-9003 goes out without it
… INFO … [msg-b854d672] order-confirmations                   : Confirmation of SC-9003 sent to asha@example.com: 789412 INR to pay
```

Confirmed, without the name, in a few milliseconds. Start catalog-service again (`./run.sh`, `.\run.cmd`) and
delete the copy.

**The trace across the broker** is the checkpoint's; it needs the gateway: see [Ship it](#ship-it).

### Watch out

- **Forget `setBody(constant(null))`** and the method header, and `camel-http` sends a `POST` with the notice in
  the body to `/api/stores/in`: the catalogue answers `405`, the strategy warns, and no confirmation ever has a
  name.
- **Forget `removeHeaders`** and the catalogue receives `JMSMessageID`, `JMSDestination`, `orderNumber`,
  `Content_HYPHEN_Type` and the rest as HTTP headers. `theHttpRequestCarriesTheRequestIdAndNothingOfTheMessage`
  checks it.
- **`to` instead of `toD`**: the URI with `${exchangeProperty.storeKey}` is built once, at start-up, and every
  call asks for the same, wrong, address.
- **Without `true` as the third argument of `enrich`**, a failed call is not given to the strategy: the exception
  ends the exchange, and the confirmation is not sent at all. On Day 7 that also means the message is lost.
- **A store the catalogue does not know is an exception too**: a message with `"storeKey": "xx"` logs
  `HTTP operation failed invoking http://localhost:8081/api/stores/xx with statusCode: 404` in the warning, and is
  confirmed without a name.
- **A route does not resolve service names.** `http://catalog-service/api/stores/in` fails with an unknown host:
  there is no load balancer between a Camel route and the registry. The address is a property with a port.
- **The receiver waits for the catalogue.** Every message waits up to `response-timeout` (two seconds) when the
  catalogue hangs, and the queue behind it waits too. The component's own default is minutes.

### Challenge

Make the catalogue slow instead of down: start a second catalogue on another port that answers slowly (or point
`shopcentral.notification.catalog-url` at `http://10.255.255.1:8081`, an address that never answers, in
`local-config-repo/notification-service.yml`, then commit and restart notification-service). Send three messages
by hand at once. How long does each confirmation take, and what does that do to the queue? What would you change,
in the route or in the design, if the name had to be there? (One answer: put it into the event in order-service,
which knows the store from its checkout. What is the price of that?) Undo the change with `git revert`.

### In the real world

Enrichment from a REST call is common and dangerous in a message route, because the route inherits the
availability of everything it calls. Teams keep such calls few and cached (the name of a store changes once a
year: a cache of a few minutes turns thousands of calls into one), give them a timeout well below the broker's
redelivery delay, and decide for each call whether its failure means "go on without it" or "try the message
again later". A route that cannot do its work without the answer belongs in D8-S2's world of redelivery and
dead letters.

## Ship it

1. **Back to the default transport.** `ORDER_EVENTS` cleared in every terminal; the system on ActiveMQ;
   `local-config-repo/` without a Challenge's change (`git -C local-config-repo status`, or `./config-repo.sh
   --reset`). The copy `messages/catalogue-down.json` deleted.

2. **The whole build from scratch**, nothing skipped, in a terminal where `CONFIG_PORT` is not set. Stop the
   system first on Windows, where a running JAR cannot be replaced:

   ```
   ./mvnw clean verify                              (Windows: .\mvnw.cmd clean verify)
   ```

   ```
   [INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 127, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 99, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 63, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   [INFO] Total time:  02:29 min
   ```

3. **No leftovers.** Search the project for `TODO(lab-` and for `@Disabled`: none should be found.

4. **The whole system, with the gateway**, as the checkpoint wants it. In the terminal of the light start, clear
   `START` and give `INFRA` the gateway's Redis:

   ```
   macOS, Linux:   unset START ORDER_EVENTS; export INFRA="mysql redis activemq"
                   ./stop.sh && ./run.sh --build
   PowerShell:     Remove-Item Env:START; $env:INFRA="mysql redis activemq"
                   .\stop.cmd; .\run.cmd --build
   ```

   Kafka is not needed; `docker compose stop kafka` gives its memory back.

5. **The trace, across the broker.** Ten seconds after the gateway is up:

   ```
   ./trace.sh                                        (Windows: .\trace.cmd)
   ```

   ```
   === POST http://localhost:8080/api/orders   X-Request-Id: trace-101551
   HTTP/1.1 201
   X-Request-Id: trace-101551
   location: /api/orders/SC-1012

   === api-gateway: 2 line(s)
   10:15:51.948 INFO gateway.routes                           : POST /api/orders -> route order -> http://localhost:8083/api/orders -> 201 (330 ms)
   10:15:51.948 INFO http.requests                            : POST /api/orders -> 201 (330 ms)
   === order-service: 7 line(s)
   10:15:51.886 INFO c.s.o.checkout.application.CheckoutFlow  : checkout 6546a74d-… step 1/4 catalog: store in and 2 SKU(s) are known and on sale
   …
   10:15:51.927 INFO c.s.o.checkout.application.CheckoutFlow  : checkout 6546a74d-… step 4/4 order: SC-1012 is stored
   10:15:51.927 INFO order-events                             : OrderPlaced orderNumber=SC-1012 store=in email=asha@example.com total=789412 INR
   10:15:51.938 INFO order-events-to-activemq                 : OrderPlaced SC-1012 sent to the queue shopcentral.orders.placed
   10:15:51.939 INFO http.requests                            : POST /api/orders -> 201 (97 ms)
   === catalog-service: 4 line(s)
   10:15:51.851 INFO http.requests                            : GET /api/stores/in -> 200 (7 ms)
   10:15:51.877 INFO http.requests                            : GET /api/variants/KURTA-M -> 200 (23 ms)
   10:15:51.885 INFO http.requests                            : GET /api/variants/SPEAKER-BLK -> 200 (6 ms)
   10:15:51.943 INFO http.requests                            : GET /api/stores/in -> 200 (2 ms)
   === inventory-service: 2 line(s)
   …
   === pricing-service: 1 line(s)
   10:15:51.912 INFO http.requests                            : POST /api/pricing/quotes -> 200 (9 ms)
   === notification-service: 3 line(s)
   10:15:51.937 INFO order-placed-from-activemq               : Message ID:…-54228-1796013893527-1:2:1:1:1 taken from the queue shopcentral.orders.placed
   10:15:51.946 INFO order-confirmations                      : Confirmation of SC-1012 sent to asha@example.com: 789412 INR to pay (ShopCentral India)
   10:15:51.948 INFO order-placed-notice                      : OrderPlaced SC-1012 handled: confirmation sent by this message = true
   …
   === notification.order_confirmations: the same request id, on the other side of the queue (it travelled in the message header requestId)
   +--------------+------------------+--------+-------------------+----------------------------+--------------+
   | order_number | email            | total  | store_name        | sent_at                    | request_id   |
   +--------------+------------------+--------+-------------------+----------------------------+--------------+
   | SC-1012      | asha@example.com | 789412 | ShopCentral India | 2026-11-30 10:15:51.945377 | trace-101551 |
   +--------------+------------------+--------+-------------------+----------------------------+--------------+
   ```

   Nineteen lines in six logs. Read the times, but do not expect the same order as ours: the sender logs after
   the broker has acknowledged, and the receiver works on its own thread, so `taken from the queue` can come a
   millisecond before or after `sent to the queue`, and the shopper's `201` can leave the gateway before or
   after the confirmation is written. That is the point: the broker is not in the shopper's way. With notification-service stopped, the same trace ends at
   order-service, and the confirmation follows minutes later, under the same id. The fourth catalogue line is
   Lab 5's call. Without a script: Lab 4 of Day 6, steps 4 to 6, with the id of your request.

6. **The acceptance criteria.** Walk the eight of the [feature brief](#feature-brief) with your neighbour as
   reviewer. For criterion 5, the neighbour stops your notification-service.

7. **The documents.** `docs/camel.md` describes the routes you wrote (section 2) and the format of the message
   (section 1); correct what does not match. `messages/README.md` is the reference for the console and the Kafka
   commands.

8. **Commit**, if you work in Git: one commit per lab.

## Wrap-up: what you can now do

- Say what a message broker gives a system that a direct call does not, and what it costs: no answer, late and
  duplicate messages.
- Choose between a queue and a topic, and say what two instances of one service do on each.
- Run ActiveMQ Classic in a container, find a queue's depth, a message's body and its properties in the console
  and through its HTTP API, and put a message on a queue by hand.
- Write a sender route that a Java adapter feeds through `ProducerTemplate` and `direct:`, marshals to JSON and
  sends a text message, and keep a broker outage from failing the business operation.
- Explain why an event is sent after the commit, what gap that leaves, and what a transactional outbox closes.
- Carry a request id across a broker in a header that is legal in JMS and in Kafka, and back into the logging
  context.
- Write a receiver route that unmarshals JSON and XML into one bean, checks and tidies it with a bean, processes
  the exchange with a processor, and ends in a use case that is idempotent.
- Explain acknowledgement modes, redelivery and the dead-letter queue, and say why today's receiver loses a
  message whose route fails.
- Explain Kafka's topics, partitions, keys, consumer groups, offsets and lag; send and receive with Camel's Kafka
  component; read a topic and a group's offsets with Kafka's tools.
- Compare a queue and a topic on the question that matters: what happens to events while the receiver is down.
- Call a REST API from a route with `camel-http` and `toD`, send only the headers that are meant, and merge the
  answer with `enrich` and an aggregation strategy that survives a failed call.

Three questions to take home: Where in your systems does one service tell another about something that has
already happened, synchronously, and what happens to that fact when the receiver is down? Which of your consumers
would do harm if a message arrived twice? And for one event you know: queue or log, and who else would read it
if they could?

**The day's checkpoint, 13:45.** On every machine, before the questions:

| Check | Expected |
|---|---|
| `docker compose ps` | `sbmc-mysql-1`, `sbmc-redis-1` and `sbmc-activemq-1`, all `(healthy)` (Kafka may run too) |
| `./mvnw verify` (already run in Ship it) | 406 tests, `Skipped: 0` in every module, `BUILD SUCCESS` |
| `http://localhost:8761/` | six applications: `API-GATEWAY`, `CATALOG-SERVICE`, `INVENTORY-SERVICE`, `NOTIFICATION-SERVICE`, `ORDER-SERVICE`, `PRICING-SERVICE` |
| `http://localhost:8083/actuator/camelroutes` and `http://localhost:8087/actuator/camelroutes` | `order-events-to-activemq`; `order-placed-from-activemq`, `order-placed-notice`, `store-of-order`; all `Started` |
| **An order through the gateway**: `./trace.sh` (Windows: `.\trace.cmd`) | `201`; lines in six logs, nineteen in all; order-service says `sent to the queue`, notification-service `taken from the queue` under the same id; the last result set is the confirmation's row with that `request_id` and `store_name` `ShopCentral India` |
| The console, **Queues** | `shopcentral.orders.placed`: *Pending* 0, *Consumers* 1 |
| **The supplier feed still imports from its folder**: `cp feeds/northfield.json feeds/inbox/` (Windows: `copy feeds\northfield.json feeds\inbox\`), wait up to thirty seconds | in `logs/catalog-service.log`: `[feed-northfield-…] supplier-feed-json : Feed file northfield.json imported: 5 received, …`; the file is in `feeds/done/` |

The trace row is the day's result: an event that crossed a broker and was stored on the other side under the id of
the request that caused it. If a machine is not there, the fastest way to be ready for tomorrow is tomorrow's
starter, which is today, finished. Stop the system with `./stop.sh` or `.\stop.cmd`; leave the containers running
or stop them with `docker compose down` (without `-v`: the data stays).

Reading for tomorrow: `docs/camel.md`, section 2 (the table of routes), with `SupplierFeedFileRoutes` of this
morning open: tomorrow the two file routes become one that decides by the file's content.

## Next session

**D8-S1 · Routing and transformation patterns.** The feed is routed by its content. Today's `choice` on the first
character was a preview; tomorrow it is the subject: `choice` and the Simple language, reusable endpoints with
`direct:` (two of which you used today) and deciders written as beans, the pipeline and the multicast, and the
supplier feed split into items and routed by content, accepted, sent for review or rejected. All of it in
catalog-service; the order events stay as you leave them. Its starter is this session, finished.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `./run.sh` says a service is already running and starts nothing, right after you stopped it | The old process had not finished stopping (with Kafka it can take seven seconds). Wait until it is gone, then run again: `while kill -0 $(cat .run/<service>.pid) 2>/dev/null; do sleep 1; done; ./run.sh`. |
| The first build fails in order-service or notification-service with an error about pulling `apache/activemq-classic:6.2.0` or `apache/kafka:4.4.0` | The image is not on the machine and there is no network. `docker pull` it with a network; the set-up guide lists both. |
| `docker compose up` for ActiveMQ: `port is already allocated` for 61616 or 8161 | Another broker or program uses the port. `ACTIVEMQ_PORT=16161` and `ACTIVEMQ_CONSOLE_PORT=18161` in every terminal you use (PowerShell `$env:…`), then the run script. |
| Kafka: `port is already allocated` for 9092 | `KAFKA_PORT=19192` in every terminal, then the run script. The tools keep using `localhost:19092` inside the container. |
| The console asks for a login again and again, or the Jolokia request answers `401` | The account is `admin` / `admin` unless `ACTIVEMQ_USER` and `ACTIVEMQ_PASSWORD` were set when the container was created; `docker compose up -d --force-recreate activemq` after changing them. |
| Jolokia: `Origin null is not allowed to call this agent` | Add `-H "Origin: http://localhost"` to the `curl`. |
| Lab 1: the order is `201` and there is no `sent to the queue` line | order-service runs the old JAR (restart it as in [Before the session](#before-the-session)), or step 4 is missing: the outbox still calls `loggingOrderEventPublisher`. |
| Lab 1: `was not sent (Connection refused)` with ActiveMQ running | The service was started with another `ACTIVEMQ_PORT` than the container, or before the change of port: the same variable in both terminals, then restart the service. |
| Lab 1: the console shows the message's body as numbers | `jmsMessageType=Text` is missing from the endpoint. |
| A service does not start: `No component found with scheme: activemq` | The URI says `activemq:`; the component of ActiveMQ 6 is `activemq6:`. |
| Lab 2: notification-service starts, *Number Of Consumers* stays 0 | The old JAR, or the route class has no `@Component`, or (after Lab 4) `ORDER_EVENTS=kafka` is still set in that terminal. `GET /actuator/camelroutes` says which routes exist. |
| Lab 2: the message was taken, no confirmation, an ERROR line | The route threw: read the `caught:` part. `JsonParseException` with `'<'` is an XML message before Lab 3; `Not a usable order-placed message` is the check; `InvalidDefinitionException … Instant` is a mapper without `JavaTimeModule`. The message is lost (Day 7). |
| Lab 2: the hand-sent SC-9001 says `confirmation sent by this message = false` the first time | SC-9001 was confirmed earlier, over HTTP on Day 6 or by an earlier message. That is the idempotence; change the number in a copy of the file to see a `true`. |
| The log lines of the receiver have `[]` or another order's id | `MessageRequestId` is not the first step, or the `onCompletion` with `clear` is missing. |
| Lab 3: XML messages vanish without an error, JSON works | `end()` is missing after the `choice`, so the `.to(…)` is inside `otherwise`. |
| Lab 4: order-service or notification-service does not start with `ORDER_EVENTS=kafka`: `Multiple consumers for the same endpoint is not allowed: direct://order-placed` | Step 1 is missing in that service: both pairs of routes exist. |
| Lab 4: orders are placed, no confirmation, no error | One service is on Kafka, the other on ActiveMQ: both must be restarted with `ORDER_EVENTS` set (or both without it). `/actuator/camelroutes` of each says which. |
| Lab 4: the sender waits three seconds and warns `Topic shopcentral.orders.placed not present in metadata` | Kafka is not running or not healthy: `docker compose ps`; `INFRA` must contain `kafka`. |
| Lab 4: `Record  taken from the topic  (partition , offset )` | Camel 3's header names (`kafka.KEY`) in the log line: use `CamelKafkaKey` and the others. |
| Lab 4: a Kafka tool hangs with `Connection to node 1 … could not be established` | It was given `localhost:9092` while `KAFKA_PORT` is moved. Use `--bootstrap-server localhost:19092`. |
| Lab 4: `kafka-consumer-groups.sh` says the group does not exist | notification-service has not read anything yet as that group: it is not running on Kafka, or not started since the switch. |
| Lab 5: confirmations never have a name, and the warning says `statusCode: 405` | The route sends a `POST`: `setBody(constant(null))` or the `HTTP_METHOD` header is missing. |
| Lab 5: the warning says `Connect to http://localhost:8081 failed` with the catalogue running | `CATALOG_PORT` is moved in the catalogue's terminal and not in notification-service's: the same variable in both. |
| `./trace.sh`: no notification-service section | The confirmation is not made yet (the receiver is down, or slow after a start: run `./trace.sh <id>` again with the id it printed), or the services run on different transports. |
| `./trace.sh`: `(no order was placed under …)` and the answer is not `201` | As on Day 6: a `429` from the rate limiter (wait a second), a `503` from the gateway that does not know a service yet (wait ten seconds), or a service that is not running. |
| A service does not start; its log ends with `Could not locate PropertySource and the fail fast property is set` | The config server is not running or started after the service. `./stop.sh`, `./run.sh`. |
| `./run.sh` starts only some services, or none | `START` is still set in that terminal from the light start: `unset START` (PowerShell `Remove-Item Env:START`). |
| The machine slows to a crawl, or a JVM is killed while starting | Seven JVMs and two or three containers. Use the 8 GB advice of [Before the session](#before-the-session): `JVM_ARGS=-Xmx192m`, ActiveMQ stopped during Lab 4, tests with the system stopped. |
| `./mvnw verify` fails while the system is running, on Windows: `Failed to delete …\target\….jar` | A running JAR cannot be replaced. `.\stop.cmd` first. |
| Tests: `Could not find a valid Docker environment` | The Docker engine is not running, or Testcontainers cannot find it. With Colima, the build from a terminal finds it by itself (a Maven profile in the parent POM); for tests run from the IDE, set `DOCKER_HOST` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` as the comment in that profile says. |
| PowerShell: Maven reports an unknown lifecycle phase such as `.failIfNoSpecifiedTests=false` | The `-D` argument was split at the dot. Put it in double quotes. |
| PowerShell: `curl` prints an object, or fails on `-u` or `-d` | `curl` is an alias there. Use `curl.exe`, the `http/` files or Postman. |
| Windows: `run.cmd` starts nothing, or `stop.cmd` leaves processes behind | The scripts were not tested on Windows. Use the by-hand way; `jps -lm` lists what is running and `taskkill /PID <id> /F` ends one. Tell the trainer what the script printed. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the session is in the `solution` folder on the `solution` branch, but parts of it only work once every lab is done. The next session starts from its own starter, so nothing is lost. |

<!-- /portal:hands-on-lab -->
