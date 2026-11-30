# D7-S1 · Getting started with Apache Camel

**The supplier feed flows from a folder into the catalogue.** Day 7 · Session 1 · 120 minutes · about 100
minutes of labs · runs: catalog-service on port 8081 with its first Camel routes, the config server on 8888,
the registry on 8761, and MySQL 8.4 on port 3306 in a container

<!-- portal:study-notes -->

## 1 · Camel and enterprise integration: the first route, and the words

### What an integration framework is for

Six days of this course were **request and response**: a client asks, a service answers, both are there at the
same time, and both speak the same JSON. Integration is the other kind of work: moving data between systems
that were not built together. They do not share a format, a transport or a timetable. A supplier's system
writes a file at night; a warehouse wants a message when an order is placed; a payment provider calls back an
hour later; an old system can only be reached by FTP.

Whatever the systems, the same handful of problems comes back every time:

| Problem | Example in ShopCentral |
|---|---|
| **Transport**: how the data arrives or leaves | a folder that a supplier writes into; tomorrow a queue and a topic |
| **Format**: what the bytes mean | one supplier sends JSON, the other XML, and neither in our model |
| **Routing**: where a message goes next | JSON to one parser, XML to another; on Day 8, by the item's category |
| **Transformation**: the sender's shape into ours | products with variants inside become one line per variant |
| **Failure**: what happens to a broken file at three in the morning | put it aside, say why, carry on with the next |
| **Duplicates**: the same file or message twice | the second import changes nothing |
| **Observation**: what happened to which file | a request id per file in every log line, the routes in Actuator |

You can solve each of them by hand: a scheduled method that lists a folder, a JSON mapper, a `try`/`catch`,
a `Files.move`. The first time that is quicker. By the fifth supplier it is five slightly different loops,
each with its own bugs in the half-written-file case and the moved-twice case. An **integration framework**
gives you the transports ready-made (as *components*), a small language for describing the path a message
takes (a *route*), and the recurring solutions as named building blocks (the *patterns*). You write the
business method; the framework carries data to it and away from it.

### The Enterprise Integration Patterns book: a vocabulary

In 2003 Gregor Hohpe and Bobby Woolf published *Enterprise Integration Patterns* (Addison-Wesley): 65 patterns
for messaging between systems, each with a name, a problem, a solution and a small icon. The book is about
ideas, not about a product, and its names became the common vocabulary of the field. When an architect says
"put a splitter in front and an aggregator behind", every integration developer knows what is meant.

| Group | Patterns, for example | In this course |
|---|---|---|
| Messaging channels | point-to-point channel, publish-subscribe channel, dead letter channel | ActiveMQ queue and Kafka topic (D7-S2), the dead-letter folder (D8-S2) |
| Message construction | event message, command message, correlation identifier | "an order was placed" (D7-S2), the request id |
| Message routing | content-based router, message filter, splitter, aggregator, routing slip, dynamic router | Day 8 |
| Message transformation | message translator, content enricher, normalizer, canonical data model | today: two supplier formats become one model |
| Messaging endpoints | polling consumer, event-driven consumer, idempotent receiver, competing consumers | today: the file consumer polls; the importer is idempotent |
| System management | wire tap, message history, control bus | the message history in Camel's error log |

Apache Camel, first released in 2007, set out to make these patterns executable. Its Java DSL uses the
book's names as method names: `.split()`, `.aggregate()`, `.choice()` (the content-based router),
`.filter()`, `.enrich()`, `.routingSlip()`, `.dynamicRouter()`, `.wireTap()`, `.idempotentConsumer()`. Learning
Camel is to a large part learning the patterns, and what you learn about the patterns outlives Camel.

### Camel beside Spring Integration, Spring Batch and plain Spring code

Four ways to bring a supplier's file into a Spring Boot service, and when each one is the right one:

| | Apache Camel | Spring Integration | Spring Batch | Plain Spring code |
|---|---|---|---|---|
| What it is | An integration library with its own container (the CamelContext), routes in a DSL, some 300 components | Spring's own implementation of the same patterns: channels, message handlers, adapters, as Spring beans | A framework for large, restartable jobs: read a chunk, process it, write it, record where you are | `@Scheduled`, `Files.list`, a `JsonMapper`, `@JmsListener` or `@KafkaListener` |
| Its unit | a route: from an endpoint, through steps | a flow of channels and handlers | a job of steps, each a reader, processor and writer | a method |
| Strong at | many transports and formats, routing, quick to read: one route on one screen | being Spring all the way down; fine control of channels and threads | millions of records, restart after a failure from the last committed chunk, job history in tables | one transport, one format, few rules |
| Weak at | another container and another vocabulary beside Spring's | fewer ready-made connectors; flows get verbose | not meant for messages that arrive one at a time | the fifth integration, and every failure case written by hand |
| Choose it when | several systems, formats or transports meet in one service | the team wants nothing outside Spring's model | a nightly file of a million lines must be loaded, and restarted where it broke | there is one simple flow and it will stay that way |

The choice is not exclusive. A service may have a Camel route that watches a folder and starts a Spring Batch
job for very large files, and `@KafkaListener` elsewhere. In ShopCentral, Camel brings in the supplier feed
today and carries the order events tomorrow; the business methods behind the routes are plain Spring beans
that existed before Camel came.

### Camel's architecture: the CamelContext and what it holds

```
 Spring's ApplicationContext                                Camel's CamelContext ("camel-1")
 ┌───────────────────────────────┐                          ┌──────────────────────────────────────────────┐
 │ SupplierFeedImporter          │ <── a route calls it ──  │ routes        feed-inbox-status, ...         │
 │ FeedInbox, FeedTranslator     │     as a bean            │ components    timer, file, bean, log, ...    │
 │ the RouteBuilder beans  ──────┼── found at start-up ───> │ endpoints     timer://feed-inbox, ...        │
 │ Environment (config server)   │ <── {{placeholders}} ──  │ data formats  jackson, jacksonXml            │
 └───────────────────────────────┘                          │ type converters, languages (Simple), error   │
                                                            │ handler, health checks                       │
                                                            └──────────────────────────────────────────────┘
```

The **CamelContext** is Camel's container, as the `ApplicationContext` is Spring's. It holds the routes and
everything they use, starts them in order and stops them gracefully. In a Spring Boot service the
`camel-spring-boot-starter` creates one beside Spring's context, and the two cooperate: Camel looks up beans
in Spring's context (its *registry*), reads properties from Spring's `Environment`, and is started and stopped
with the application.

### The words: route, endpoint and URI, component, consumer and producer

| Word | What it is | Example |
|---|---|---|
| **Route** | One path a message takes: from one endpoint through a number of steps. It has an id and can be started and stopped on its own | `feed-inbox-status` |
| **Endpoint** | Where messages come from or go to, named by a **URI** | `timer:feed-inbox?period=30s`, `file:feeds/inbox?include=.*\.json` |
| **Component** | The factory of endpoints for one technology. The URI's scheme, the part before the colon, names it | `timer`, `file`, `bean`, `log`, `direct`, `mock`; tomorrow `activemq6`, `kafka`, `http` |
| **Consumer** | The side of an endpoint that brings messages *into* a route. In `from(...)` | the file consumer, which polls a folder |
| **Producer** | The side of an endpoint that sends a message *to* it. In `.to(...)` | `.to("bean:supplierFeedFile?method=importFile")` |

A URI has three parts: `scheme:path?options`. In `file:feeds/inbox?delay=1s&move=../done/${file:name}`, the
scheme `file` picks the component, the path `feeds/inbox` is the folder, and the options configure this one
endpoint. Every component documents its options; a misspelt option fails the route at start-up with
`There are 1 parameters that couldn't be set on the endpoint`, which is better than being ignored.

**Careful with "consumer".** In messaging, a consumer is usually the *receiving system*. In Camel, a consumer
is the *beginning of a route*: the thing that consumes from an endpoint and starts an exchange. A route is
always started by its consumer: a timer that fires, a file that appears, a message on a queue, a call to
`direct:`. Consumers come in two kinds, and the book names both: an **event-driven consumer** is called when
something arrives (a JMS listener), a **polling consumer** looks at regular intervals (the file component, every
`delay` milliseconds).

### Exchange and message: body, headers, properties

What travels along a route is an **exchange**:

```
 Exchange   id 3EBA3DB66FD9032-0000000000000000, pattern InOnly
 ├── message
 │   ├── headers   CamelFileName=northfield.json, requestId=feed-northfield-100355, ...
 │   └── body      at first the file; after unmarshal a SupplierFeed; after the importer a FeedReport
 ├── properties    CamelTimerCounter=2, ...        (about the trip, not part of the message)
 └── exception     null, or what the failing step threw
```

- The **message** is what one system says to another: a **body** (any Java object) and **headers** (a map
  of names to values). Headers travel with the message: on a JMS queue tomorrow they become JMS properties.
- **Properties** belong to the exchange, the trip through this one Camel application. They are not sent
  anywhere. The timer's counter is one.
- Each step may **replace the body**. That is the normal way a route works: bytes, then a Java bean, then a
  report. A step that returns nothing leaves the body as it was.
- The **exchange id** is unique per exchange and appears in Camel's logs; `${exchangeId}` prints it.

In Camel 4 you read and write the message with `exchange.getMessage()`. Older material shows `getIn()` and
`getOut()`; `getOut()` is deprecated and best forgotten.

### The Java DSL and the `RouteBuilder`: `configure()` describes, it does not run

Routes are written in a **DSL**, a domain-specific language. Camel has several (Java, XML, YAML); this course
uses the Java DSL. A class extends `RouteBuilder` and describes its routes in `configure()`:

```java
@Component
public class HeartbeatRoute extends RouteBuilder {

    @Override
    public void configure() {
        from("timer:heartbeat?period=10s")         // the consumer: an exchange every ten seconds
                .routeId("heartbeat")
                .setBody(constant("still here"))   // a step: replace the body
                .to("log:heartbeat");              // a producer: the log component
    }
}
```

`configure()` runs **once, at start-up**. It does not process a message; it *builds* a description of the
route, which Camel then runs for every exchange. That has two consequences that catch everybody once:

- A `System.out.println` or a breakpoint inside `configure()` fires at start-up, never per message.
  Per-message code belongs in a processor or a bean, which are the next topic.
- Values written into the description are fixed when it is built. A `{{property}}` placeholder in a URI is
  resolved then, so a changed value in the configuration server reaches the route only after a restart.

With `camel-spring-boot-starter`, every `RouteBuilder` that is a Spring bean is found and its routes started.
Such a class can have constructor parameters like any other bean, which is how a route gets the beans it
calls.

### Camel inside Spring Boot: the starter, placeholders, Actuator

What the starter does, and what you see of it:

| | |
|---|---|
| The context | Created and started with the application; the log says `Apache Camel 4.23.0 (camel-1) is starting`, lists `Routes startup (total:…)` with one `Started <id> (<endpoint>)` line per route, and `started in …ms` |
| Placeholders | `{{shopcentral.feed.status-period}}` in a URI is resolved from Spring's `Environment`: `application.yml`, the config server, the command line |
| Beans | `.to("bean:feedInbox")` finds the Spring bean named `feedInbox`; a `@Component` class `FeedInbox` has that name |
| Actuator | `GET /actuator/camelroutes` lists the routes, their state and uptime (once `camelroutes` is in the exposed list); `/actuator/health` gets `camelHealth`, `camelLivenessState`, `camelReadinessState` |
| Settings | `camel.*` properties: `camel.main.name`, `camel.component.<name>.<option>` and many more |

Camel's readiness check has one detail worth knowing: a polling consumer reports itself **not ready until its
first poll**. A health request in the first second after the start can therefore log a warning
`Consumer has not yet polled route`, once per file route. It means what it says and goes away by itself.

The version is not chosen by hand: the parent POM imports Camel's Spring Boot BOM (4.23.0, built for this
Spring Boot 4.2 line), and a module names only the starters it uses.

### The timer component and the Simple language

The **timer** component is the simplest consumer there is: it makes an exchange at fixed intervals, with an
empty body. That is why a first route usually starts with one. Its options include `period` (between two
exchanges), `delay` (before the first, default one second), `repeatCount` (stop after so many) and
`includeMetadata`. In Camel 4 a timer adds nothing to the exchange unless `includeMetadata=true` is set; then
the counter is the exchange *property* `CamelTimerCounter`, and `${header.CamelTimerCounter}`, which older
examples show, is empty.

The text in `.log(...)` is written in **Simple**, Camel's small expression language over the exchange:

| Expression | Value |
|---|---|
| `${body}` | the body, as text |
| `${body.supplier}` | calls `supplier()` (or `getSupplier()`) on the body |
| `${header.requestId}` | a header |
| `${exchangeProperty.CamelTimerCounter}` | a property of the exchange |
| `${exchangeId}` | the exchange's id |
| `${file:name}`, `${file:size}` | the file's name and size, when the exchange came from a file |
| `${date:now:HHmmss}` | the time |

Simple is also used for predicates (`${file:ext} == 'xml'`) on Day 8, and wherever a URI option takes an
expression, such as the file component's `move`.

## 2 · Spring beans for transformation, and processors

### A bean as a step: the return value is the new body

The most useful step is often an ordinary Spring bean. `.bean(object, "method")` calls a method on the object,
and **what the method returns becomes the new body**:

```java
@Component
public class Greeter {                         // no Camel type anywhere

    public String greet(String name) {
        return "Hello, " + name;
    }
}

from("direct:greet")
        .bean(greeter, "greet")                // body "Asha" in, body "Hello, Asha" out
        .to("log:greetings");
```

This is the Message Translator of the book in its plainest form, and it keeps the business code free of
Camel: the bean can be unit-tested with `new`, and a route can be replaced by an HTTP endpoint that calls the
same method. A method that returns `void` leaves the body as it was.

There are two ways to name the bean:

| | Form | When |
|---|---|---|
| By instance | `.bean(greeter, "greet")`, the bean injected into the `RouteBuilder`'s constructor | the usual form: the compiler sees the type, the IDE finds the usages |
| By name, as an endpoint | `.to("bean:greeter?method=greet")` | the bean is looked up in Spring's context by its name; useful in tests, in a URI from configuration, or with `ProducerTemplate` |

### How Camel chooses the method and its arguments

Camel's **bean binding** decides what to pass:

- With one parameter and no hints, the **body** is passed, **converted** to the parameter's type by Camel's
  type converters. A file arrives as a `GenericFile`; a method that takes a `java.io.File`, an
  `InputStream` or a `String` gets the file in that form.
- A parameter of type `Exchange` or `Message` gets the exchange or the message.
- Annotations pick other parts: `@Header("requestId") String id`, `@ExchangeProperty("…")`, `@Body`.
- The method string can name the arguments itself, in Simple:
  `.bean(importer, "importFeed(${body.supplier}, ${body.items})")` calls the two-argument method with two
  values taken from the body. The method stays free of Camel annotations.

Without a method name Camel picks one by the body's type, which is clever until a second method is added to
the bean. Always name the method.

### Processors: the whole exchange in hand

A **processor** is the smallest step Camel knows; in fact every step of a route is one inside. Your own is a
class with one method:

```java
public class StampArrival implements Processor {

    @Override
    public void process(Exchange exchange) {
        exchange.getMessage().setHeader("arrivedAt", Instant.now().toString());
    }
}

from("direct:incoming").process(new StampArrival()).to("log:incoming");
```

A processor can read and change the body, any header, the exchange's properties, and the exchange itself: set
an exception, or **stop** it. `exchange.setRouteStop(true)` ends the routing of that one exchange where it is,
so the steps behind it do not run (the DSL's `.stop()` does the same unconditionally). A short one can be a
lambda: `.process(e -> e.getMessage().setHeader("x", 1))`.

### Bean or processor

| | `.bean(...)` | `.process(...)` |
|---|---|---|
| Sees | the body (and what bean binding passes) | the whole exchange |
| Depends on Camel | no | yes: `Processor`, `Exchange` |
| Returns | the new body | nothing: it changes the exchange |
| Test | a plain unit test, `new` and a call | needs an `Exchange`, or a small CamelContext |
| Use for | business translation and decisions: the importer, a translator, a status | the mechanics of the message: headers, the logging context, stopping, technical checks |

The rule of thumb: what the business would recognise goes into a bean; what only matters because a message is
travelling goes into a processor. Camel also has DSL steps for the common small cases, `.setBody(...)`,
`.setHeader(...)`, `.transform(...)`, `.filter(...)`; reach for a processor when they do not suffice.

### One instance per route, many exchanges

`.process(new OnlyWhenChanged())` creates **one** processor when `configure()` runs, and every exchange of the
route goes through that one instance. A field in it is therefore shared by all exchanges, and if the route
can run exchanges in parallel (a file route with several threads, a queue with several consumers), the field
must be guarded. A timer route runs one exchange at a time, but `synchronized` on a processor with state
costs nothing and saves a bad afternoon later. A processor with no fields needs no care.

A processor that remembers the last body is a small, hand-made version of two patterns of the book: the
**message filter** (let through only what passes a test) and the **idempotent receiver** (ignore what has been
seen). Camel has both ready-made (`.filter(...)`, `.idempotentConsumer(...)`); writing it once by hand shows
what they do.

## 3 · A route to play with files

### The file component as a consumer

`from("file:feeds/inbox")` makes a **polling consumer**: every `delay` milliseconds it lists the folder, and
for each file it finds (in a batch per poll) it starts one exchange whose body is the file. When the route
has finished with the exchange, the consumer decides what happens to the file: by default it is moved into a
subfolder `.camel`; with the options below, wherever you say. The path is relative to the **working
directory of the process**, the folder the service was started in, not to the module or the JAR.

The body is a `GenericFile`, a handle on the file, not its contents. The contents are read when a step needs
them: a type conversion to `String`, `InputStream` or `byte[]`, or a data format's `unmarshal`.

### The options that matter

Checked against the component's own documentation for this Camel version (4.23):

| Option | Default | What it does | Use it |
|---|---|---|---|
| `delay` | `500` ms | time between two polls; `1s` is accepted | `delay=1s`: a second's latency is fine for a feed |
| `initialDelay` | `1000` ms | before the first poll | rarely |
| `include` / `exclude` | none | a regular expression on the file name, **case-insensitive** | `include=.*\.json`: one route per format |
| `antInclude` | none | the same with Ant patterns: `*.json,*.xml` | when regular expressions are too much |
| `move` | `.camel` | where the file goes **after success**; an expression, relative to the watched folder | `move=../done/${file:name}` |
| `moveFailed` | none | where it goes **after a failure**; it is then not picked up again | `moveFailed=../error/${file:name}` |
| `delete` | `false` | delete after success instead of moving | when the file has no value afterwards |
| `noop` | `false` | leave the file where it is; **switches `idempotent` on** so it is not read again | read-only folders, files that belong to someone else |
| `preMove` | none | move the file *before* processing, to mark it as taken | a shared folder |
| `readLock` | `none` | when a file counts as complete: `changed`, `markerFile`, `fileLock`, `rename`, `idempotent`, … | `readLock=changed` |
| `readLockCheckInterval` | `1000` ms | how often `changed` looks again | |
| `idempotent` | `false` | remember files already read and skip them; in memory, the last 1000 by default | with `noop` (implied), or when files cannot be moved |
| `idempotentKey` | the absolute path | what counts as "the same file": `${file:name}-${file:size}` | a supplier who re-sends a corrected file under the same name |
| `idempotentRepository` | in memory | where the keys are kept: a file, a database table | when "already read" must survive a restart |
| `doneFileName` | none | only read a file once a second, empty "done" file exists, e.g. `${file:name}.done` | a sender that cannot rename atomically |
| `recursive` | `false` | look into subfolders | |
| `includeHiddenFiles` | `false` | files whose name starts with a dot are ignored unless this is set | the reason an editor's `.#file.json` lock file is not imported |
| `charset` | the platform's | the encoding to read text in | `charset=UTF-8` when the platforms differ |

The folder is created when it is missing (`autoCreate`, on by default), and so are the targets of `move` and
`moveFailed`.

### Where a file goes: `move` and `moveFailed`

```
 feeds/
 ├── inbox/      the route watches this; files appear here
 ├── done/       move=../done/${file:name}         after the route finished without an exception
 └── error/      moveFailed=../error/${file:name}  after the route threw; the file is not tried again
```

Both are **relative to the watched folder**, hence the `../`. They are Simple expressions, so
`../done/${date:now:yyyy-MM-dd}/${file:name}` makes a folder per day. Without `moveFailed`, a file whose route
fails stays in the inbox and is **tried again at every poll**, for ever, with a stack trace each time. That is
the most common surprise of a first file route, and the reason `moveFailed` belongs in every one. A file that
lands in `done/` under a name that is already there replaces it.

What counts as failure is simple: an exception that no step handled reaches Camel's error handler. The default
one, the `DefaultErrorHandler`, does not redeliver, logs the failure at `ERROR` with the **message history**
(the steps the exchange passed and how long each took) and a stack trace, and marks the exchange as failed;
the file consumer then moves the file to `moveFailed`. Error handling of one's own, with redelivery and a
dead-letter channel, is the subject of the last day.

### Half-written files: `readLock`, done-files, write-then-rename

A file copy is not atomic. If a supplier's upload takes three seconds and Camel polls every second, a
consumer without a read lock can take a file that is half there and fail to parse it, or worse, parse the
first half successfully. Three cures, from the receiving side to the sending side:

| | How | Cost |
|---|---|---|
| `readLock=changed` | Camel looks at the file's size and modification time until they stop changing (one `readLockCheckInterval` apart) | about a second per file; a marker file `<name>.camelLock` is written meanwhile |
| A done-file | the sender writes `feed.json`, then an empty `feed.json.done`; the route has `doneFileName=${file:name}.done` | the sender has to cooperate |
| Write, then rename | the sender writes `feed.json.part` (which the `include` does not match), then renames it to `feed.json`; a rename on one file system is atomic | the sender has to cooperate; the best of the three |

`readLock=changed` is the only one that needs nothing from the sender, which is why it is the default choice
for a folder that people and other programs drop files into. The marker file also keeps a second instance of
the service, watching the same folder, away from a file the first one has started.

### Idempotent reads: reading a file once

"Once" can be arranged in two places:

- **Camel remembers**: `idempotent=true` keeps the keys of files already consumed and skips them. In memory by
  default, so after a restart everything is new again; `idempotentRepository` points at a file-based or a
  database-backed repository when it has to survive. `noop=true` implies it, since a file that is never moved
  would otherwise be read at every poll.
- **The receiver does not care**: the method behind the route is idempotent, so a file read twice changes
  nothing the second time. ShopCentral's importer is (an item that exists and is equal is "unchanged").

With `move`, a consumed file leaves the folder, so Camel needs no memory for it. The importer's idempotency is
still what makes the system safe when the *same content* arrives twice under two names, or two instances race
for one file. Both belong in a design: one avoids the work, the other makes the work harmless.

### The file's headers and the file language

The file consumer sets headers on every exchange, and the **file language** (part of Simple) reads them:

| Header | Simple | Example |
|---|---|---|
| `CamelFileName` | `${file:name}` | `northfield.json` (relative to the watched folder) |
| `CamelFileNameOnly` | `${file:onlyname}` | `northfield.json` |
| | `${file:name.noext}`, `${file:ext}` | `northfield`, `json` |
| `CamelFileLength` | `${file:size}` | `784` |
| `CamelFileAbsolutePath` | `${file:absolute.path}` | the full path |
| `CamelFileLastModified` | `${file:modified}` | the time |

The constants exist in Java too, `Exchange.FILE_NAME`, `Exchange.FILE_NAME_ONLY`, for processors.

### A request id per file

Every request of the last six days carried an id, `X-Request-Id`, that a filter put into the logging context
(SLF4J's **MDC**, a map per thread that the log pattern prints between brackets). A file is not a request:
nobody gave it an id and no filter runs. A processor at the start of the route can make one, put it into a
header (so that it travels with the message) and into the MDC of the thread that runs the route, so that
every log line of this file, the importer's included, carries it. The route must take it out again when the
exchange is complete, `onCompletion`, because the thread goes back to polling and the next file needs its own.

## 4 · Unmarshalling JSON and XML into Java beans, and transforming after unmarshalling

### Data formats: `unmarshal` and `marshal`

A **data format** turns bytes into Java objects and back:

```
          unmarshal                                  marshal
 bytes  ───────────>  Java bean          Java bean  ─────────>  bytes
 (a file, a message)  (a record)         (a record)             (a message, a file)
```

`unmarshal` takes the body (the file, a `String`, an `InputStream`) and replaces it with the object; `marshal`
does the opposite. Camel has data formats for JSON (`camel-jackson`, the data format `jackson`), XML
(`camel-jacksonxml`, the data format `jacksonXml`, and `camel-jaxb` for JAXB), CSV, fixed-length records
(Bindy), Avro, Protobuf, Base64, zip and many more, each in a module of its own. Each one is used the same way:

```java
from("direct:order-json")
        .unmarshal().json(JsonLibrary.Jackson, OrderLine.class)    // the body is now an OrderLine
        .bean(orders, "add");

from("direct:order-xml")
        .unmarshal().jacksonXml(OrderLine.class);
```

What cannot be unmarshalled is an exception in the route, like any other: Jackson's message says where the
bytes stopped making sense (`Unexpected end-of-input: expected close marker for Object`), the error handler
logs it, and a file route moves the file to `moveFailed`.

### JSON with `camel-jackson`

The JSON data format uses Jackson to fill the target class. A **record** works without annotations: Jackson
knows a record's components and binds them through its canonical constructor. The JSON's field names must
match the record's component names; Jackson's annotations (`@JsonProperty("product_key")`) map names that
differ.

```json
{"supplier": "northfield", "items": [{"productKey": "wool-jumper", "sku": "JUMPER-M", ...}]}
```

```java
public record SupplierFeed(String supplier, List<SupplierFeedItem> items) { }
```

The generic type of the list is read from the record, so the items become `SupplierFeedItem`s and not maps.
When the target is itself a list (a bare `[...]`), the data format needs to be told the element type, with
`useList` and `unmarshalType`, because `List<SupplierFeedItem>.class` does not exist in Java.

### XML with `camel-jacksonxml`

The XML data format is the same library with an XML parser, and the same records, with a few annotations to say
what is an attribute and what is an element:

```xml
<warehouse code="blr-1">
  <bin label="A-01"/>
  <bin label="A-02"/>
</warehouse>
```

```java
@JacksonXmlRootElement(localName = "warehouse")
public record Warehouse(
        @JacksonXmlProperty(isAttribute = true) String code,
        @JacksonXmlElementWrapper(useWrapping = false) @JacksonXmlProperty(localName = "bin")
        List<Bin> bins) {

    public record Bin(@JacksonXmlProperty(isAttribute = true) String label) { }
}
```

| Annotation | Says |
|---|---|
| `@JacksonXmlRootElement(localName = …)` | the name of the root element |
| `@JacksonXmlProperty(isAttribute = true)` | this value is an attribute, `code="blr-1"`, not a child element |
| `@JacksonXmlProperty(localName = …)` | the element's name, when it differs from the component's (`bin` for `bins`) |
| `@JacksonXmlElementWrapper(useWrapping = false)` | the repeated elements follow each other directly; there is no `<bins>` around them. Jackson's default expects one |

The alternative is **JAXB** (`camel-jaxb`, `@XmlRootElement`, `@XmlAttribute`), the standard of the Java EE
era. It is the better choice when the format comes with an XML Schema to generate the classes from, or when
namespaces and validation against the schema matter. For a small format without a schema, Jackson XML is less
ceremony, and it is the same library as the JSON route.

### Two Jacksons in one service

Spring Boot 4 uses **Jackson 3**, whose packages start with `tools.jackson`: the REST API's `@RequestBody`, the
`JsonMapper` bean. Camel's data formats are built on **Jackson 2**, packages `com.fasterxml.jackson`. Both are
on the classpath of a service with Camel, and they do not meet:

| | Jackson 2 (`camel-jackson`, `camel-jacksonxml`) | Jackson 3 (Spring Boot 4) |
|---|---|---|
| Used by | `unmarshal()` and `marshal()` in a route | controllers, `RestClient`, the `JsonMapper` bean |
| Mapper | `com.fasterxml.jackson.databind.ObjectMapper` | `tools.jackson.databind.json.JsonMapper` |
| Core annotations `@JsonProperty`, `@JsonIgnoreProperties`, `@JsonCreator` | `com.fasterxml.jackson.annotation`: **one jar, shared by both** | the same |
| Databind annotations `@JsonDeserialize`, `@JsonNaming` | `com.fasterxml.jackson.databind.annotation` | `tools.jackson.databind.annotation` |
| XML annotations | `com.fasterxml.jackson.dataformat.xml.annotation` | `tools.jackson.dataformat.xml.annotation` |
| An unknown field in the input | fails, by default | ignored, by default |

The consequence for the beans a route unmarshals: the core annotations work for both, but a databind or XML
annotation has to be **Jackson 2's**, or the route's mapper does not see it, silently. Both packages compile,
and the IDE offers both in its import list. The last row matters as much: a supplier who adds a field breaks
the route, though the same JSON posted to the REST API would pass. Decide which you want, and say it on the
record with `@JsonIgnoreProperties(ignoreUnknown = true)` when unknown fields are to be ignored.

One more side effect, already handled in this project: Jackson 2's XML module on the classpath would make
Spring MVC register an XML converter, and every route of the API would suddenly answer
`Accept: application/xml` with XML. The project's own Spring Boot starter removes that converter again, so the
API stays JSON-only and a request for XML is still `406`. A library added for one purpose changed behaviour
somewhere else: that is worth a test, and the build has one.

### Transforming after unmarshalling: their shape into ours

The second supplier's XML is not our model. It has products with variants inside, its own names (`code`,
`title`, `label`), and attributes:

```
 their shape (one product, two variants)            our shape (one item per variant)
 Product code=cast-iron-pan title=Cast Iron Pan     SupplierFeedItem(cast-iron-pan, Cast Iron Pan, ..., PAN-24, 24 cm)
   Variant sku=PAN-24 label=24 cm           ──>     SupplierFeedItem(cast-iron-pan, Cast Iron Pan, ..., PAN-28, 28 cm)
   Variant sku=PAN-28 label=28 cm
```

The pattern is the **message translator**: unmarshal into beans that look exactly like the sender's format,
and nothing more, then translate those into the model the receiver understands. Several senders, each with a
translator, into one model is the **normalizer**, and the one model is the **canonical data model**. The
alternative, annotating our own `SupplierFeedItem` until it can read the supplier's XML, ties our model to one
supplier's choices and fails at the second supplier.

Three rules keep a translator honest:

- **It translates and decides nothing.** A product without a category is passed on as it is. Whether an item
  can be used is the importer's rule, and the importer reports what it rejects. Two places with rules drift
  apart.
- **It has no Camel in it.** It is a Spring bean with a method from their records to ours, called with
  `.bean(...)`, testable with `new`.
- **It is the supplier's adapter.** The supplier's records and the translator live together in
  `infrastructure`; the day the supplier changes its format, they change together and nothing else does.

## Interview questions

1. **What is an integration framework for, and what does it not do for you?**
   It supplies transports (components), a way to describe the path of a message (routes) and the recurring
   solutions (patterns), so that you write only the business method. It does not decide your rules: what a
   valid item is, what a duplicate is, what a failure means for the business.

2. **What is the Enterprise Integration Patterns book, and why does it matter to a Camel developer?**
   Hohpe and Woolf, 2003: 65 named patterns of messaging between systems. Camel's DSL uses the names
   (`split`, `aggregate`, `choice`, `enrich`, `routingSlip`), so the book is both the theory and the index of
   the API.

3. **When would you choose Camel over Spring Integration, Spring Batch or plain Spring code?**
   Camel when several transports, formats or systems meet and routing matters; Spring Integration for the same
   in Spring's own model; Spring Batch for large, restartable bulk jobs; plain code for one simple flow that
   will stay simple.

4. **What is the CamelContext, and how does it relate to Spring's ApplicationContext?**
   Camel's container: routes, components, endpoints, data formats, type converters. In Spring Boot the starter
   creates it beside Spring's; Camel finds Spring beans through its registry and properties through Spring's
   `Environment`, and starts and stops with the application.

5. **Route, endpoint, component: define each in one sentence.**
   A route is one path from a consumer through steps; an endpoint is a source or destination named by a URI;
   a component is the factory of endpoints for one technology, named by the URI's scheme.

6. **What is the difference between a consumer and a producer in Camel?**
   A consumer brings messages into a route (`from`); a producer sends to an endpoint (`to`). A Camel consumer is
   the start of a route, not necessarily the receiving system.

7. **What is in an exchange?**
   An id, the message (body and headers), properties of the exchange, the message exchange pattern, and an
   exception if a step failed.

8. **Header or exchange property: which travels to the next system?**
   Headers belong to the message and travel with it (as JMS properties, for example). Properties belong to the
   exchange inside one Camel application and go nowhere.

9. **When does `configure()` of a `RouteBuilder` run?**
   Once, at start-up, to build the route's description. Not per message; per-message code goes into beans and
   processors.

10. **A `{{placeholder}}` in a route's URI is changed in the config server and refreshed. Does the route see
    it?** No. Placeholders are resolved when the route is built; the route needs a restart (or to be rebuilt).

11. **Why does `${header.CamelTimerCounter}` print nothing in Camel 4?**
    The timer adds metadata only with `includeMetadata=true`, and then as an exchange property:
    `${exchangeProperty.CamelTimerCounter}`.

12. **`.bean(...)` or `.process(...)`: how do you choose?**
    A bean for business translation and decisions, free of Camel and testable with `new`; its return value is
    the new body. A processor for the mechanics of the message: headers, the logging context, stopping the
    exchange.

13. **How does Camel decide what to pass to a bean's method?**
    Bean binding: the body, converted to the parameter type; `Exchange` or `Message` parameters; `@Header` and
    similar annotations; or explicit arguments in the method string, `importFeed(${body.supplier}, ${body.items})`.

14. **A processor has a field. What must you think about?**
    One instance serves every exchange of the route, possibly on several threads: guard the field, or keep the
    processor stateless.

15. **What happens to a file whose route throws, with and without `moveFailed`?**
    With it, the file is moved there and not picked up again. Without it, the file stays and is retried at
    every poll, for ever.

16. **How do you stop a file consumer from reading a half-written file?**
    `readLock=changed` on the receiving side; a done-file (`doneFileName`) or write-then-rename on the sending
    side. Write-then-rename is the most reliable.

17. **What does `noop=true` do, and what does it imply?**
    It leaves the file in place, and switches on `idempotent` so the file is not read at every poll. The
    memory is in-process unless an `idempotentRepository` says otherwise.

18. **Two instances of a service watch one folder. What keeps a file from being imported twice, and what makes
    it harmless if it is?** The read lock's marker file (or `preMove`, or a shared idempotent repository)
    keeps the second consumer away; an idempotent importer makes a second import change nothing.

19. **What is a data format? Name two.**
    It turns bytes into objects (`unmarshal`) and back (`marshal`): `jackson` for JSON, `jacksonXml` or `jaxb`
    for XML, also CSV, Bindy, Avro.

20. **Why unmarshal the supplier's XML into its own records and translate, instead of annotating our model?**
    The message translator keeps our model independent of each supplier's format; a second supplier gets its
    own records and translator, and the model does not change.

21. **Spring Boot 4 and Camel's Jackson data format: what can go wrong with annotations?**
    Spring uses Jackson 3 (`tools.jackson`), Camel's data formats Jackson 2 (`com.fasterxml.jackson`). Core
    annotations are shared; databind and XML annotations must be Jackson 2's for a route, or they are ignored
    without an error. Jackson 2 also fails on unknown fields by default, Jackson 3 does not.

22. **How do you see from outside which routes a service runs?**
    `GET /actuator/camelroutes` (exposed in the Actuator list); the start-up log's `Routes startup` block; the
    health groups `camelHealth` and `camelReadinessState`.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

catalog-service with Apache Camel inside it, and the supplier feed taken from a folder instead of from a file
named in a setting.

- A first route, `feed-inbox-status`: a timer that looks at the feed folders every thirty seconds and says what
  is in them, when that has changed. It is the route the vocabulary is learnt on.
- A Spring bean and a processor as steps of that route: the bean counts the files, the processor stops an
  exchange that brings nothing new.
- A file route, `supplier-feed-json`, that watches `feeds/inbox`: a supplier's JSON feed dropped there is
  imported within two seconds, every log line of the import carries a request id made for that file, and the
  file ends in `feeds/done`, or in `feeds/error` when it cannot be read.
- A second file route, `supplier-feed-xml`, for the second supplier, who sends XML in a shape of its own. The
  route unmarshals it into beans in the supplier's shape, translates them into ours, and calls the same
  importer.
- The start-up import of one file, a stand-in since Day 1, is gone.

## Feature brief

**As** the catalogue team, **we want** suppliers' feed files, JSON or XML, to be imported when they are dropped
into a folder, with broken files put aside and explained, **so that** nobody has to restart the catalogue or post
a feed by hand, and a bad file at three in the morning does not stop the next one.

Acceptance criteria:

1. `./mvnw verify` is green with **385 tests, none skipped**: 17 in the starter, 19 in config-server, 8 in
   discovery-server, 127 in catalog-service, 27 in pricing-service, 22 in inventory-service, 8 in
   notification-service, 94 in order-service, 63 in api-gateway.
2. catalog-service's log shows Camel starting with three routes, `feed-inbox-status`, `supplier-feed-json` and
   `supplier-feed-xml`, and `GET /actuator/camelroutes` lists all three as `Started`.
3. The status route logs the three folders when their content changes, and is silent otherwise.
4. `northfield.json` copied into `feeds/inbox` is imported within two seconds: three log lines under one id
   `feed-northfield-<time>`, the file in `feeds/done`, and the product `wool-jumper` exists as a `DRAFT`.
5. `harbourline.xml` copied into `feeds/inbox` is imported the same way: `reading-lamp` is created, the seed's
   `cast-iron-pan` has four variants, and the item in the category `garden` is rejected in the report.
6. `broken.json` copied into `feeds/inbox` ends in `feeds/error`, the log says why, and the next file is
   imported as usual.
7. The same feed copied in a second time changes nothing: its report counts every accepted item `unchanged`.
8. The REST API is still JSON-only: `GET /api/products/reading-lamp` with `Accept: application/xml` is `406`.

How you work: a copy of the starter (or a branch), a green build after every lab, a commit after every lab if
you use Git.

## Before the session

**Stop the previous session's system first.** Run `./stop.sh` (Windows: `.\stop.cmd`) in the folder of the
session you worked in last. Its processes keep their ports otherwise, and the run script would report today's
services as up because the old ones answer its health check, while today's have failed with `Port … was
already in use`.

**You need** JDK 17 or newer, your IDE, Git on the command line, `curl`, and a running Docker engine with the
images `mysql:8.4`, `redis:7.4-alpine` and `testcontainers/ryuk:0.14.0`, as installed with the course's
[set-up guide](../../SETUP.md). There is **no new image today**: Camel is a library inside catalog-service.
Tomorrow afternoon's session needs `apache/activemq-classic:6.2.0` and `apache/kafka:4.4.0`; pull them now if
the network at the venue is slow.

**Open the starter.** Copy this session's `starter/` folder to a place of your own **inside your home
directory** (Colima and Rancher Desktop share only that with containers), and open the copy in your IDE as a
Maven project. The starter is yesterday's last session, finished, plus some code that is not today's lesson.

**Today needs only part of the system: the light start is the default.** All of today's code is in
catalog-service, and nothing it does today calls another service. Three JVMs and one container are enough:
MySQL, the config server, the registry and catalog-service. Measured on the authors' machine: about 0.9 GB for
the three JVMs and 0.45 GB for MySQL, **about 1.3 GB in all**, against 3 GB for the whole system. Set the two
variables once in the terminal you run the system from, and keep that terminal for the whole session:

```
macOS, Linux:    export INFRA=mysql START="config-server discovery-server catalog-service"
PowerShell:      $env:INFRA="mysql"; $env:START="config-server discovery-server catalog-service"
cmd:             set INFRA=mysql
                 set START=config-server discovery-server catalog-service
```

`INFRA` names the containers the run script starts (default: `mysql redis`; Redis is only needed by the
gateway), `START` the processes. Without them the script starts all eight JVMs, which works too and costs
memory for nothing today.

**Start the system**, before the session begins, and leave it running:

```
./run.sh                                                    (Windows: .\run.cmd)
```

```
Starting the containers: mysql (MySQL 3306, Redis 6379) ...
 Container sbmc-mysql-1 Healthy
Made the configuration repository: …/local-config-repo
Starting config-server on port 8888 ...
config-server is up: http://localhost:8888/actuator/health
Starting discovery-server on port 8761 ...
discovery-server is up: http://localhost:8761/actuator/health
Starting catalog-service on port 8081 ...
catalog-service is up: http://localhost:8081/actuator/health
The shop: http://localhost:8080/api/products  (the gateway; give it ten seconds to learn where the services are)
The registry: http://localhost:8761/
The configuration: http://localhost:8888/order-service/default  from file://…/local-config-repo
```

About fifteen seconds once the JARs are built (the first run builds them). The line about the shop names the
gateway, which is not running today; ask catalog-service on 8081 directly. The starter as shipped runs: Camel is
already in catalog-service, with no route yet.

**Run the first build.** The tests start containers of their own, so they need Docker but not the Compose
containers. Expected, after about two minutes:

```
./mvnw verify                                               (Windows: .\mvnw.cmd verify)
```

```
[INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 127, Failures: 0, Errors: 0, Skipped: 19
[INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 94, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 63, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

The 19 skipped tests are today's work, all in catalog-service: four test classes in the package
`com.shopcentral.catalog.camel` carry `@Disabled("enable in Lab N")`, and each lab's Verify removes one. As on
the earlier days, run `./mvnw verify` in a terminal where `CONFIG_PORT` is not set.

**The commands of the session.**

| | macOS, Linux | Windows (PowerShell) |
|---|---|---|
| Build and test everything | `./mvnw verify` | `.\mvnw.cmd verify` |
| Run one test class | `./mvnw test -pl catalog-service -am -Dtest=FirstRouteTest -Dsurefire.failIfNoSpecifiedTests=false` | `.\mvnw.cmd test -pl catalog-service -am "-Dtest=FirstRouteTest" "-Dsurefire.failIfNoSpecifiedTests=false"` |
| Build only catalog-service's JAR | `./mvnw -q package -DskipTests -pl catalog-service -am` | `.\mvnw.cmd -q package -DskipTests -pl catalog-service -am` |
| Start what `START` names | `./run.sh` | `.\run.cmd` |
| Stop everything except MySQL | `./stop.sh` | `.\stop.cmd` |
| Copy a feed into the watched folder | `cp feeds/northfield.json feeds/inbox/` | `copy feeds\northfield.json feeds\inbox\` |
| List a folder | `ls feeds/inbox feeds/done feeds/error` | `dir feeds\inbox`, `dir feeds\done`, `dir feeds\error` |
| The feed's log lines | `grep -F "[feed-" logs/catalog-service.log` | `findstr /L /C:"[feed-" logs\catalog-service.log` |
| The last lines of the log | `tail -n 30 logs/catalog-service.log` | `Get-Content logs\catalog-service.log -Tail 30` |
| A MySQL prompt | `docker compose exec mysql mysql -ushopcentral -pshopcentral catalog` | the same |

`copy` works in `cmd` and in PowerShell alike. Running a test class from your IDE is equivalent to the Maven
line and quicker; in PowerShell, put every `-D…` argument that contains a dot in double quotes.

**Restarting catalog-service after a lab.** Labs 1 to 4 each end with "restart catalog-service": stop the one
process, build its JAR, start it again. The config server and the registry keep running.

- **macOS, Linux**, in the terminal where `INFRA` and `START` are set:

  ```
  kill $(cat .run/catalog-service.pid)
  ./mvnw -q package -DskipTests -pl catalog-service -am
  ./run.sh
  ```

  The script starts only what is not running.
- **Windows, the simple way.** `.\stop.cmd`, then `.\run.cmd --build`, with `INFRA` and `START` set: about a
  minute. A JAR that is running cannot be replaced on Windows, so the stop comes first.
- **Any platform, catalog-service in a terminal of its own.** Stop the script's catalog-service once
  (macOS, Linux: the `kill` line; Windows: close the minimised window `sbmc-catalog-service`). Then, in a
  second terminal, **in the project folder**:

  ```
  java -Xmx256m -jar catalog-service/target/catalog-service.jar    (Windows: catalog-service\target\catalog-service.jar)
  ```

  After a lab: Ctrl+C, build the JAR, start it again. Its log is then on your screen and not in
  `logs/catalog-service.log`; where the guide searches that file, read the terminal.

**Start it from the project folder.** The watched folder is `feeds/inbox`, relative to the folder the service is
started in. The scripts start everything there. A service started from inside `catalog-service/` (an IDE run
configuration does that by default) watches `catalog-service/feeds/inbox`, which nobody copies into.

**By hand**, without any script: build the JARs once, make the configuration repository, then one terminal per
application, all in the project folder, in this order, waiting for `Started …Application` before the next:

```
./mvnw -q package -DskipTests                               (Windows: .\mvnw.cmd -q package -DskipTests)
./config-repo.sh                                            (Windows: .\config-repo.cmd)
docker compose up -d --wait mysql

terminal 1:   java -Xmx256m -jar config-server/target/config-server.jar
terminal 2:   java -Xmx256m -jar discovery-server/target/discovery-server.jar
terminal 3:   java -Xmx256m -jar catalog-service/target/catalog-service.jar
```

Terminal 1 needs the key before the `java` line (`export ENCRYPT_KEY=shopcentral-classroom-key-not-a-secret`,
PowerShell `$env:ENCRYPT_KEY="shopcentral-classroom-key-not-a-secret"`). The services are started from JARs,
not with `spring-boot:run`, which fails in the parent and library modules of this build.

**The Windows scripts have not been run on a Windows machine by the authors**: `run.cmd`, `stop.cmd`,
`config-repo.cmd`. If one misbehaves on yours, use the by-hand way, and tell the trainer what it printed.

**Ports and other settings.** Every port can be set from the environment, in every terminal you run the system
from:

| Variable | Default | Read by |
|---|---|---|
| `CATALOG_PORT` | 8081 | catalog-service |
| `CONFIG_PORT` | 8888 | config-server, and every other process to find it |
| `DISCOVERY_PORT` | 8761 | discovery-server, and every other process to find it |
| `MYSQL_PORT` | 3306 | `compose.yaml` (the port published on your machine) and the services |
| `REDIS_PORT`, `GATEWAY_PORT`, `PRICING_PORT`, `ORDER_PORT`, `INVENTORY_PORT`, `NOTIFICATION_PORT`, `CATALOG2_PORT` | 6379, 8080, 8082, 8083, 8084, 8087, 8091 | the processes not used today |
| `INFRA` | `mysql redis` | the scripts: the containers to start |
| `START` | empty: everything | the scripts: the processes to start |
| `JVM_ARGS` | `-Xmx256m` | the scripts: options for every JVM they start |
| `RUN_ARGS` | empty | the scripts: arguments for every process they start |

```
macOS, Linux:    export CATALOG_PORT=18081 MYSQL_PORT=13306
                 ./run.sh

PowerShell:      $env:CATALOG_PORT=18081; $env:MYSQL_PORT=13306
                 .\run.cmd
```

With a moved port, change the `@host` line at the top of `catalog-service/http/camel.http` and the
`catalogUrl` variable of the Postman environment to match.

**Requests.** Today's requests are in `catalog-service/http/camel.http`, in the order of the labs, and in the
folder *Camel (D7-S1)* of the Postman collection. Most of today's input is not a request at all: it is a file
copied into a folder. The guide shows the requests as `curl` lines; in PowerShell type `curl.exe`, not `curl`.
Log lines in this guide are shortened: the date, the process id and the thread are cut, and `…` marks what was
left out.

**What is already there.** So that the labs stay on Camel, the starter has:

- In catalog-service's POM, the three Camel starters: `camel-spring-boot-starter`, `camel-jackson-starter` and
  `camel-jacksonxml-starter`. The version comes from Camel's Spring Boot BOM, imported in the parent POM. You
  read the block in Lab 1; you do not type it.
- `FeedProperties` (`shopcentral.feed.inbox`, `status-period`, `poll-delay`), the settings in
  `config-repo/catalog-service.yml`, and `camelroutes` in the list of exposed Actuator endpoints. The tests
  watch a folder of their own, `target/feeds/inbox`, set in `src/test/resources/without-a-config-server.yml`.
- `feeds/` with the three sample files (`northfield.json`, `harbourline.xml`, `broken.json`), the empty
  `feeds/inbox/`, and `feeds/README.md`. `.gitignore` keeps what lands in the three folders out of Git.
- For Lab 2: `FeedInbox`, the Spring bean that counts the files in the three folders. It has no Camel type.
- For Lab 3: `FeedFileRequestId`, the processor that makes a request id per file and puts it into the logging
  context; and `SupplierFeedFile`, yesterday's start-up importer without its start-up part: one method,
  `importFile(File)`, that reads a feed with Spring's own JSON mapper and calls the importer. Lab 3's route
  calls it; Lab 4 replaces it and deletes it.
- For Lab 4: `SupplierFeed` (the importer's input as one record, and the JSON file's shape),
  `HarbourlineCatalogue` (the second supplier's XML as records, with Jackson's XML annotations: you read them,
  you do not type them), and the shells of `FeedTranslator` and `SupplierFeedFileRoutes`.
- In `shopcentral-starter`, a guard that keeps the REST API JSON-only now that Jackson's XML module is on the
  classpath ([Study notes §4 · Two Jacksons in one service](#two-jacksons-in-one-service)).
- `docs/camel.md`: the words, the table of routes, and where each topic of today is in the code.

**Finding your way.** The starter has `TODO(lab-x.y)` comments, x the lab and y the step. IntelliJ IDEA lists
them under *View → Tool Windows → TODO*; in VS Code search for `TODO(lab-`.

**For the trainer: the clock.** Lab minutes include the few minutes of teaching from the study notes that open
each lab.

| Time | Block |
|---|---|
| 09:10 | Opening: what integration is, the patterns as a vocabulary, Camel beside the alternatives; the feature brief (10) |
| 09:20 | Lab 1 (25) |
| 09:45 | Lab 2 (25) |
| 10:10 | **Break.** Labs 1 and 2 are done: the build is green and the status route runs |
| 10:25 | Lab 3 (20) |
| 10:45 | Lab 4 (30) |
| 11:15 | Ship it and wrap-up (10) |
| 11:25 | End of the session; the next one starts at 11:40 |

The break comes 60 minutes into the session, after Lab 2. Lab 1 is mostly teaching: the terminology of
[Study notes §1](#1--camel-and-enterprise-integration-the-first-route-and-the-words) is the longest topic of
the day, and the lab types three lines. Lab 4 is the tight one: if the room is behind at 11:05, do its Watch
out on the trainer's screen and keep the Challenge for later.

## Lab 1 · Camel and enterprise integration: the first route in a Spring Boot service; terminology and architecture (context, routes, endpoints, exchanges, components) (25 min)

### Problem

catalog-service has had Camel on its classpath since this morning's starter, and nothing happens: the log says
`Routes startup (total:0)`. Before Camel can carry a supplier's file, you need one route that runs, and you need
to be able to name every part of it: what made it, what starts it, what travels along it, and where to see it
from outside.

### Concept

The CamelContext is Camel's container; Spring Boot's Camel starter creates it and starts every `RouteBuilder`
bean. A route starts at a consumer endpoint, named by a URI whose scheme names the component; each time the
consumer fires, an exchange travels along the steps. `configure()` describes the route once, at start-up.
Recap in [Study notes §1 · Camel and enterprise integration](#1--camel-and-enterprise-integration-the-first-route-and-the-words).

### Steps

Before typing, read what is already there (five minutes):

- `catalog-service/pom.xml`, the block "Apache Camel inside this Spring Boot service": three starters and no
  version. Which one creates the CamelContext? Which two are data formats?
- `config-repo/catalog-service.yml`: the settings `shopcentral.feed.*`, and `camelroutes` at the end of the
  Actuator list.
- `catalog-service/src/main/java/com/shopcentral/catalog/feed/infrastructure/FeedInboxStatusRoute.java`: the
  Javadoc is the glossary of this lab.

1. **The first route.** In `FeedInboxStatusRoute.configure()`, replace the comment `TODO(lab-1.1)` with:

   ```java
           from("timer:feed-inbox?period={{shopcentral.feed.status-period}}&includeMetadata=true")
                   .routeId(ROUTE_ID)
                   .log("Feed inbox check ${exchangeProperty.CamelTimerCounter}, exchange ${exchangeId}");
   ```

   Read it as a sentence. `from(...)` is the consumer: the component `timer`, an endpoint named `feed-inbox`,
   with two options. `{{shopcentral.feed.status-period}}` is a placeholder that Camel resolves from Spring's
   configuration, here 30 seconds from the config server. `includeMetadata=true` makes the timer note on each
   exchange how often it has fired. `.routeId(...)` names the route; without it Camel calls it `route1`.
   `.log(...)` is a step that writes one line, in the Simple language. Leave the comment `TODO(lab-2.3)` below
   your lines; it is for Lab 2.

### Verify

1. **The test.** Open `catalog-service/src/test/java/com/shopcentral/catalog/camel/FirstRouteTest.java`, delete
   the line `@Disabled("enable in Lab 1")` and its import, read the five test methods, and run the class:

   ```
   ./mvnw test -pl catalog-service -am -Dtest=FirstRouteTest -Dsurefire.failIfNoSpecifiedTests=false
   ```

   ```
   [INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 14.39 s -- in com.shopcentral.catalog.camel.FirstRouteTest
   [INFO] BUILD SUCCESS
   ```

   Each method checks one word: Spring Boot made a CamelContext and started your route; the route starts at an
   endpoint that belongs to the component `timer`; a timer makes a new exchange each period, with its counter as
   an exchange property and no body; a `ProducerTemplate` can send to any endpoint (here `bean:feedInbox`) and
   get the answer; Actuator lists the routes.

2. **The running service.** Restart catalog-service as in [Before the session](#before-the-session), then read
   the start of its log:

   ```
   grep -E "Camel|Routes startup|Started feed|feed-inbox-status " logs/catalog-service.log
   (Windows: findstr /C:"Camel" /C:"Routes startup" /C:"Started feed" /C:"feed-inbox-status " logs\catalog-service.log)
   ```

   ```
   10:01:28.639 INFO … o.a.c.impl.engine.AbstractCamelContext   : Apache Camel 4.23.0 (camel-1) is starting
   10:01:28.643 INFO … o.a.c.impl.engine.AbstractCamelContext   : Routes startup (total:1)
   10:01:28.643 INFO … o.a.c.impl.engine.AbstractCamelContext   :     Started feed-inbox-status (timer://feed-inbox)
   10:01:28.643 INFO … o.a.c.impl.engine.AbstractCamelContext   : Apache Camel 4.23.0 (camel-1) started in 4ms (build:0ms init:0ms start:4ms boot:714ms)
   10:01:28.645 INFO … c.s.catalog.CatalogServiceApplication    : Started CatalogServiceApplication in 3.682 seconds (process running for 3.919)
   10:01:29.650 INFO … [er://feed-inbox] [] feed-inbox-status   : Feed inbox check 1, exchange 3EBA3DB66FD9032-0000000000000000
   10:01:59.644 INFO … [er://feed-inbox] [] feed-inbox-status   : Feed inbox check 2, exchange 3EBA3DB66FD9032-0000000000000001
   ```

   Find each word in these lines: the context (`camel-1`), the route (`feed-inbox-status`), the endpoint
   (`timer://feed-inbox`, normalised by Camel with `//`), the exchange (a new id every thirty seconds, the counter
   one higher). The logger's name is the route's id, and the thread is the timer's own (`…er://feed-inbox`). The
   empty `[]` is the request id: a timer has none.

3. **From outside.** Ask Actuator:

   ```
   curl http://localhost:8081/actuator/camelroutes
   ```

   ```json
   [{"id":"feed-inbox-status","uptime":"5s","uptimeMillis":5062,"properties":{"template":"false","parent":"5be3bb4b","note":null,"rest":"false","description":null,"id":"feed-inbox-status","customId":"true","kamelet":"false"},"status":"Started"}]
   ```

   And `curl http://localhost:8081/actuator/health`: among the components, `"camelHealth":{…"context.status":"Started"…,"status":"UP"}`,
   `"camelLivenessState":{"status":"UP"}` and `"camelReadinessState":{"status":"UP"}`.

### Watch out

- **`configure()` runs once.** A breakpoint or a `System.out.println` inside it stops or prints at start-up, not
  every thirty seconds. To see each exchange, put the breakpoint in a processor or a bean (Lab 2).
- **`{{…}}` placeholders are resolved when the route is built.** Change `status-period` in the configuration
  repository and call `POST /actuator/refresh`: the refresh reports the property as changed, and the timer
  goes on firing every thirty seconds (we tried it). The route sees a new value after a restart. Where a value
  must change at run time, it has to be read per message, in a bean.
- **`${header.CamelTimerCounter}` is empty** in Camel 4. Without `includeMetadata=true` the timer adds nothing;
  with it, the counter is an exchange *property*. Much older material on the web shows the header.
- **`.log(level, logName, message)` needs three arguments.** `.log(LoggingLevel.WARN, "supplier-feed")` logs the
  words `supplier-feed` as the message, under the route's name. `.log("supplier-feed", "Feed ${body}")` does not
  even start: two strings mean *language* and message, and the route fails with
  `No language could be found for: supplier-feed`. To name the logger: `.log(LoggingLevel.INFO, "supplier-feed", "Feed ${body}")`.
- **A misspelt option fails the start, which is good.** `period` written `perid` makes the route fail with
  `There are 1 parameters that couldn't be set on the endpoint … Unknown parameters=[{perid=…}]`, and the
  service does not start. Read the message; it names the option.
- **The log component and the log step are two things.** `.to("log:feed")` sends the exchange to the `log`
  *component* and prints its own summary (`Exchange[ExchangePattern: InOnly, BodyType: null, Body: [Body is null]]`);
  `.log("…")` is a DSL step with your text. Today uses the second.

### Challenge

Add a second `RouteBuilder` of your own, `HeartbeatRoute`, as a `@Component` in the same package: a timer every
ten seconds with `repeatCount=3`, a `.setBody(constant("still here"))`, and `.to("log:heartbeat")`. Restart and
predict before you look: how many lines does it write, what does `Routes startup` say, and what does
`/actuator/camelroutes` say about the route after the third line? Delete the class afterwards: it is not part
of the feature.

### In the real world

Every Camel application starts like this one: a context, a handful of routes with ids someone chose on purpose,
and a way to see them from outside. The ids matter more than they seem: they are the names in the log, in the
metrics (`camel.exchanges.total{routeId=…}`), in the Actuator list and in an operator's alert. Teams that run
Camel in production name routes after what they do (`supplier-feed-json`), never leave them as `route7`, and
check `/actuator/camelroutes` in their deployment's smoke test. A timer route is also a common real thing,
not only a teaching device: housekeeping, polling a system that cannot push, a heartbeat to a monitoring system.

## Lab 2 · Spring beans for transformation, and processors (25 min)

### Problem

The first route says only that it is alive. It should say something useful: how many feed files are waiting,
done and failed. And a status written every thirty seconds whether anything changed or not fills the log with
noise that hides what matters; it should be written when the status changes, and only then.

### Concept

`.bean(object, "method")` calls a Spring bean, and the method's return value becomes the body; the bean needs
no Camel type. A processor gets the whole exchange: it can read and set headers, and stop the exchange so the
steps behind it do not run. One processor instance serves every exchange of its route. Recap in
[Study notes §2 · Spring beans for transformation, and processors](#2--spring-beans-for-transformation-and-processors).

### Steps

Read `FeedInbox` first, in the same package: a `@Component` whose `status()` counts the `.json` and `.xml` files
in `feeds/inbox`, `feeds/done` and `feeds/error` and returns a `FeedInbox.Status`, whose `toString()` is
`feeds/inbox: 0 waiting, 0 done, 0 failed`. There is not a single Camel import in it.

1. **The processor.** In `OnlyWhenChanged.java`, replace the two `TODO(lab-2.1)` comments, the first with the
   field and the second with the method's body, so that the class ends like this (and add `import java.util.Objects;`):

   ```java
       private Object last;

       @Override
       public synchronized void process(Exchange exchange) {
           Object body = exchange.getMessage().getBody();
           if (Objects.equals(body, last)) {
               exchange.setRouteStop(true);
               return;
           }
           if (last != null) {
               exchange.getMessage().setHeader(PREVIOUS, last);
           }
           last = body;
       }
   ```

   `FeedInbox.Status` is a record, so `equals` compares the four values. `setRouteStop(true)` ends the routing of
   this one exchange: the log step behind it does not run. `synchronized`, because the one instance is shared by
   every exchange of the route.

2. **The bean, handed to the route.** In `FeedInboxStatusRoute`, replace `TODO(lab-2.2)` with a field and a
   constructor:

   ```java
       private final FeedInbox inbox;

       public FeedInboxStatusRoute(FeedInbox inbox) {
           this.inbox = inbox;
       }
   ```

   A `RouteBuilder` is a Spring bean like any other, so it gets its collaborators through the constructor.

3. **Two steps in the route.** Replace the route you wrote in Lab 1, and the comment `TODO(lab-2.3)`, with:

   ```java
           from("timer:feed-inbox?period={{shopcentral.feed.status-period}}&includeMetadata=true")
                   .routeId(ROUTE_ID)
                   .bean(inbox, "status")
                   .process(new OnlyWhenChanged())
                   .log("Feed inbox ${body} (check ${exchangeProperty.CamelTimerCounter}, exchange ${exchangeId})");
   ```

   The exchange arrives with no body, leaves the bean with a `FeedInbox.Status` as its body, and reaches the log
   only if the processor lets it. `${body}` in the log prints the status's `toString()`.

### Verify

1. **The test.** In `BeansAndProcessorsTest`, delete `@Disabled("enable in Lab 2")` and its import, and run it:

   ```
   ./mvnw test -pl catalog-service -am -Dtest=BeansAndProcessorsTest -Dsurefire.failIfNoSpecifiedTests=false
   ```

   ```
   [INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.253 s -- in com.shopcentral.catalog.camel.BeansAndProcessorsTest
   [INFO] BUILD SUCCESS
   ```

   A quarter of a second: this test starts no Spring application. Read its `@BeforeEach`: a
   `DefaultCamelContext` of its own, with your two steps between `direct:check` (the test sends) and `mock:log`
   (the test looks). A CamelContext is an object like any other.

2. **The running service.** Restart catalog-service. One status line arrives a second after the start, then
   nothing, however long you wait:

   ```
   10:02:31.499 INFO … [er://feed-inbox] [] feed-inbox-status : Feed inbox feeds/inbox: 0 waiting, 0 done, 0 failed (check 1, exchange 574D6FA7A37A1F2-0000000000000000)
   ```

3. **A change.** Copy the second supplier's feed into the watched folder:

   ```
   cp feeds/harbourline.xml feeds/inbox/                      (Windows: copy feeds\harbourline.xml feeds\inbox\)
   ```

   Within thirty seconds:

   ```
   10:03:01.492 INFO … [er://feed-inbox] [] feed-inbox-status : Feed inbox feeds/inbox: 1 waiting, 0 done, 0 failed (check 2, exchange 574D6FA7A37A1F2-0000000000000001)
   ```

   `check 2`: the timer fired every thirty seconds, and the processor let only the change through. Leave the file
   where it is. Nothing reads XML yet; it waits for its route in Lab 4.

The build is green and the first route does something useful: **this is the break**.

### Watch out

- **A bean method returning `void` does not clear the body**; it leaves it as it was. Here `status()` returns a
  value, which is the point.
- **Name the method.** `.bean(inbox)` without a method name makes Camel guess from the body. For a bean with
  several methods and an empty body it cannot, and the first exchange fails with
  `No method invocation could be created, no matching method could be found on: … (the bean has the methods …: name the one to call …)`.
  Worse is the bean where the guess succeeds today and picks another method after someone adds one.
- **`new OnlyWhenChanged()` in `configure()` is one instance for the life of the route.** That is why it can
  remember. It is also why a processor with state must be thread-safe, and why a second route that wants the same
  behaviour needs its own instance.
- **The first exchange is always logged**: `last` starts as `null`, and a status is never `null`. That is wanted,
  a status line at start-up, and it is why the header `previousBody` is set only from the second change on.
- **Thirty seconds is long to wait in a lab.** `RUN_ARGS=--shopcentral.feed.status-period=5s ./run.sh` (PowerShell:
  `$env:RUN_ARGS="--shopcentral.feed.status-period=5s"` before `.\run.cmd`) gives the route five seconds: a
  command-line argument is above what the config server says. Remove it again afterwards.

### Challenge

Use the header the processor sets. Change the log line so that it says what changed:
`Feed inbox was ${header.previousBody}, now ${body}` when the header is there. You have two ways: a second log
step after a test in a processor of your own, or Simple's `${header.previousBody} != null` in a `.choice()`, which
is Day 8's first topic. Try the processor way, and keep the change out of the tests' way: `BeansAndProcessorsTest`
does not look at the log text, `FirstRouteTest` does not either.

### In the real world

The split you just made, the bean knows the business (what is in the folders) and the processor knows the message
(whether this exchange should go on), is the one that keeps integration code maintainable. Beans like `FeedInbox`
are reused by an HTTP endpoint, a scheduled job or a test without any change; processors are small, technical and
few. Teams that put business logic into processors end up with rules that can only be tested by running a route,
and with `exchange.getMessage().getBody(Map.class).get("…")` all over the code. The filtering itself is common in
production too: a status or a heartbeat that is written only on change is what makes a log worth reading at
night.

## Lab 3 · A file route for the supplier feed (20 min)

### Problem

Until yesterday a supplier's feed reached the catalogue in two ways: posted by hand to
`POST /api/supplier-feeds/{supplier}`, or read once at start-up from a file named in a setting. Neither is how a
supplier works. Its system writes a file whenever it likes, into a folder agreed with us, and expects the file to
be taken, imported and acknowledged, without anybody restarting a service. A file that cannot be read must not
block the ones behind it.

### Concept

The file component's consumer polls a folder and makes one exchange per file. `include` chooses the files,
`readLock=changed` waits until a file has stopped growing, `move` and `moveFailed` say where it goes after
success and after failure, relative to the watched folder. A processor gives each file a request id for the
logs. The route ends at the importer, which existed before Camel. Recap in
[Study notes §3 · A route to play with files](#3--a-route-to-play-with-files).

### Steps

Read two classes first, in `feed/infrastructure/`: `FeedFileRequestId` (a processor: it makes
`feed-<file name>-<HHmmss>`, puts it into the header `requestId` and into the logging context; its static
`clear` takes it out again), and `SupplierFeedFile` (one method, `importFile(File)`: Spring's JSON mapper reads
the file into a `SupplierFeed`, and the importer is called). Today's route calls the second by its bean name,
`supplierFeedFile`; Lab 4 replaces it.

1. **The inbox as an endpoint.** In `SupplierFeedFileRoutes.configure()`, replace `TODO(lab-3.1)` and the line
   under it with the URI that both routes of today share:

   ```java
           String inbox = "file:{{shopcentral.feed.inbox}}?delay={{shopcentral.feed.poll-delay}}&readLock=changed"
                   + "&move=../done/${file:name}&moveFailed=../error/${file:name}";
   ```

   `shopcentral.feed.inbox` is `feeds/inbox` and `poll-delay` one second, both from the config server. The two
   folders `../done` and `../error` are beside the inbox; Camel creates all three.

2. **The JSON route.** Replace `TODO(lab-3.2)` and the line under it with:

   ```java
           from(inbox + "&include=.*\\.json")
                   .routeId(JSON_ROUTE_ID)
                   .onCompletion().process(FeedFileRequestId::clear).end()
                   .process(new FeedFileRequestId())
                   .log("Feed file ${file:name} taken from the inbox (${file:size} bytes)")
                   .to("bean:supplierFeedFile?method=importFile")
                   .log("Feed file ${file:name} imported: ${body.received} received, ${body.created} created, "
                           + "${body.updated} updated, ${body.unchanged} unchanged, ${body.rejected.size} rejected");
   ```

   `include=.*\\.json` is a regular expression in a Java string: the file name ends in `.json`. `onCompletion()`
   is a small route of its own that runs when the exchange is finished, successfully or not; here it clears the
   request id from the thread. `.to("bean:…")` sends the exchange to the bean component, which finds the Spring
   bean by its name and calls `importFile`: the body, a `GenericFile`, is converted to the `java.io.File` the
   method takes. What the method returns, a `FeedReport`, is the new body, which the last log line reads. Leave
   the comments `TODO(lab-4.1)` and `TODO(lab-4.4)` where they are.

3. **The components the context now has.** In `FirstRouteTest`, at `TODO(lab-3.3)`, the list of component names
   only says `"timer"`: Camel makes a component the first time a route uses it, and until now only the timer was
   used. Delete the two comment lines and complete the assertion:

   ```java
           assertThat(camel.getComponentNames()).contains("timer", "bean", "file");
   ```

### Verify

1. **The tests.** In `FeedFileRouteTest`, delete the `@Disabled("enable in Lab 3")` above the class (leave the one
   on the method `aFileThatCannotBeReadGoesToTheErrorFolder`: its turn is Lab 4), and run both classes:

   ```
   ./mvnw test -pl catalog-service -am "-Dtest=FeedFileRouteTest,FirstRouteTest" -Dsurefire.failIfNoSpecifiedTests=false
   ```

   ```
   [WARNING] Tests run: 5, Failures: 0, Errors: 0, Skipped: 1, Time elapsed: 16.61 s -- in com.shopcentral.catalog.camel.FeedFileRouteTest
   [INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 1.362 s -- in com.shopcentral.catalog.camel.FirstRouteTest
   [INFO] Tests run: 10, Failures: 0, Errors: 0, Skipped: 1
   [INFO] BUILD SUCCESS
   ```

   The tests drop files into `catalog-service/target/feeds/inbox` and wait for them to arrive in `done`. Read
   `FeedFolders.drop`: the test writes `name.part` and renames it, the careful sender's way.

2. **The running service.** Restart catalog-service. Two routes start now, and the XML file of Lab 2 is still
   waiting, because the route takes only `.json`:

   ```
   10:03:48.595 INFO … AbstractCamelContext : Routes startup (total:2)
   10:03:48.595 INFO … AbstractCamelContext :     Started feed-inbox-status (timer://feed-inbox)
   10:03:48.595 INFO … AbstractCamelContext :     Started supplier-feed-json (file://feeds/inbox)
   10:03:49.608 INFO … feed-inbox-status    : Feed inbox feeds/inbox: 1 waiting, 0 done, 0 failed (check 1, exchange FFEAD727F331B53-0000000000000000)
   ```

3. **A JSON feed, by hand.** Copy the first supplier's feed into the folder, wait two seconds, and look:

   ```
   cp feeds/northfield.json feeds/inbox/                      (Windows: copy feeds\northfield.json feeds\inbox\)
   grep -F "[feed-" logs/catalog-service.log                  (Windows: findstr /L /C:"[feed-" logs\catalog-service.log)
   ```

   ```
   10:03:55.625 INFO … [e://feeds/inbox] [feed-northfield-100355] supplier-feed-json             : Feed file northfield.json taken from the inbox (784 bytes)
   10:03:55.784 INFO … [e://feeds/inbox] [feed-northfield-100355] c.s.c.f.a.SupplierFeedImporter : Supplier feed from northfield: 5 received, 1 created, 2 updated, 1 unchanged, 1 rejected
   10:03:55.795 INFO … [e://feeds/inbox] [feed-northfield-100355] supplier-feed-json             : Feed file northfield.json imported: 5 received, 1 created, 2 updated, 1 unchanged, 1 rejected
   ```

   One second after the copy (the read lock watched the size once), three lines under one request id, the
   importer's own line among them. The rejected item is the garden chair: the category `garden` does not exist.
   If your database has seen this feed before (your database imported this feed on an earlier day (for example with the `dev` profile)), the numbers are
   `0 created, 0 updated, 4 unchanged, 1 rejected`, which is just as right. The folders:

   ```
   ls feeds/inbox feeds/done                                  (Windows: dir feeds\inbox, then dir feeds\done)
   ```

   ```
   feeds/done:
   northfield.json

   feeds/inbox:
   harbourline.xml
   ```

   And the catalogue, over HTTP:

   ```
   curl http://localhost:8081/api/products/wool-jumper
   curl "http://localhost:8081/api/products?status=DRAFT"
   ```

   ```json
   {"key":"wool-jumper","name":"Wool Jumper","description":null,"brand":"Northfield","categoryKey":"men","status":"DRAFT","variants":[{"sku":"JUMPER-M","name":"Size M"},{"sku":"JUMPER-L","name":"Size L"}],"categoryKeys":["men"]}
   ```

   The second request lists `rain-jacket` from the seed and `wool-jumper`: a product a feed creates is a draft
   until somebody publishes it.

4. **A broken file.** `feeds/broken.json` was cut off while it was written. Drop it in:

   ```
   cp feeds/broken.json feeds/inbox/                          (Windows: copy feeds\broken.json feeds\inbox\)
   ```

   ```
   10:04:02.823 INFO  … [feed-broken-100402] supplier-feed-json : Feed file broken.json taken from the inbox (191 bytes)
   10:04:02.826 ERROR … [feed-broken-100402] o.a.c.p.e.DefaultErrorHandler : Failed delivery for (MessageId: FFEAD727F331B53-0000000000000002 on ExchangeId: FFEAD727F331B53-0000000000000002) at supplier-feed-json. Exhausted after delivery attempt: 1 caught: tools.jackson.core.exc.UnexpectedEndOfInputException: Unexpected end-of-input: expected close marker for Object (…)

   Message History (source location and message history is disabled)
   ---------------------------------------------------------------------------------------------------
   Source    ID                             Processor                                          Elapsed (ms)
             supplier-feed-json/supplier-fe from[file://feeds/inbox?delay=1s&include=.*%5C.jso         1003
       ...
             supplier-feed-json/to1         to[bean:supplierFeedFile?method=importFile]                   0

   Stacktrace
   ---------------------------------------------------------------------------------------------------
   tools.jackson.core.exc.UnexpectedEndOfInputException: Unexpected end-of-input: …
           at tools.jackson.core.base.ParserMinimalBase._reportInvalidEOF(ParserMinimalBase.java:1023) …
           …
           at com.shopcentral.catalog.feed.infrastructure.SupplierFeedFile.importFile(SupplierFeedFile.java:30) …
   …
   10:04:02.8xx WARN  … [feed-broken-100402] o.a.c.c.file.GenericFileOnCompletion : Rollback file strategy: org.apache.camel.component.file.strategy.GenericFileRenameProcessStrategy@… for file: GenericFile[broken.json]
   ```

   The file is in `feeds/error/` (`ls feeds/error`, Windows `dir feeds\error`), the error line names the step that
   failed (`to1`, the bean call) and the reason, and the exception's package says who read the file: `tools.jackson`
   is Spring's Jackson 3, inside `SupplierFeedFile`. Within thirty seconds the status route says
   `Feed inbox feeds/inbox: 1 waiting, 1 done, 1 failed`. Copy `northfield.json` in once more: it is imported as
   before, so a broken file does not block the next one.

### Watch out

- **An editor that saves into the watched folder can be read half-way.** Some editors write a file in two steps
  (empty it, then write it, or write it in pieces), and a fast poll can take it in between. `readLock=changed`
  waits until the size stops changing, which covers most cases, not all. Do not edit feeds in `feeds/inbox`:
  edit them elsewhere and copy them in, as the labs do. A sender you control should write `name.part` and rename
  it, as the tests do.
- **Windows: a file that a program holds open cannot be moved.** Excel and some viewers lock the files they
  show; Camel's move to `done` then fails with a message about the file being used by another process. Close it;
  the next poll succeeds. One more reason to look at feeds elsewhere and only copy them into the inbox.
- **`move` and `moveFailed` are relative to the inbox**, not to the project. `move=done` would make
  `feeds/inbox/done/`; hence `../done`.
- **Without `moveFailed`, a broken file is retried at every poll, for ever.** We tried it: ten failures in three
  seconds with a 200 ms delay, and the file still in place. Every file route needs it.
- **The inbox is relative to the working directory.** A catalog-service started from its module folder or from an
  IDE with the module as working directory watches `catalog-service/feeds/inbox`. Nothing happens when you copy
  into `feeds/inbox`, and no error says so. Look at the `Started supplier-feed-json (file://…)` line and at
  `feeds/` inside the module.
- **The `include` filter is a regular expression, case-insensitive.** `include=*.json` is not one (that is the
  Ant style, `antInclude`): the route does not start, with `Error binding property (include=*.json) … Dangling
  meta character`. And `NORTHFIELD.JSON` is taken like `northfield.json`.
- **A file of another kind stays in the inbox for ever**, counted by nobody: `notes.txt` is not a feed, and no
  route claims it. That is what the test `aFileThatIsNotAFeedIsLeftWhereItIs` asserts.
- **`feeds/done` keeps one file per name.** The same name again replaces the earlier one there.

### Challenge

Make the route read without moving: change the JSON route's URI to `noop=true` instead of `move`, restart, and copy
`northfield.json` in twice. What does the log say the second time, and why? (The study notes' table has the
answer: `noop` switches `idempotent` on, and its memory is the absolute path.) Restart catalog-service once more:
what happens to the file that is still in the inbox? Put `move` back afterwards, or `FeedFileRouteTest` fails.

### In the real world

File transfer is the oldest integration there is, and it is still everywhere: banks' statements, suppliers'
price lists, a warehouse's stock export, often over SFTP, for which Camel's `sftp` component has the same options
as `file`. The rules you applied are the ones that make it reliable: a folder per state (inbox, done, error), a
read lock or a done-file agreed with the sender, every failed file kept with its reason, and the import itself
idempotent. A team that skips the error folder learns about it from a full disk of stack traces; a team that skips
the read lock learns about it from a feed that imported half its lines on the one day the network was slow.

## Lab 4 · Unmarshalling JSON and XML into Java beans, and transforming after unmarshalling (30 min)

### Problem

Two things are not right yet. The JSON route hands a file to a class that parses it itself, so the route cannot
see what it carries, and the format is hidden in a bean. And the second supplier, Harbourline, sends XML in a
shape of its own: products with variants inside, attributes instead of fields, other names. Its file has been
waiting in the inbox since Lab 2.

### Concept

A data format turns bytes into Java beans: `unmarshal().json(...)` with Jackson for JSON, `unmarshal().jacksonXml(...)`
for XML. Unmarshal into beans in the sender's own shape, then translate them into ours with a Spring bean: the
message translator. Camel's data formats are Jackson 2, beside Spring's Jackson 3. Recap in
[Study notes §4 · Unmarshalling JSON and XML into Java beans](#4--unmarshalling-json-and-xml-into-java-beans-and-transforming-after-unmarshalling).

### Steps

Read first: `feed/domain/SupplierFeed` (two components, `supplier` and `items`: exactly the JSON file's shape), and
`feed/infrastructure/HarbourlineCatalogue` with `feeds/harbourline.xml` side by side. Match each annotation to a
piece of the XML.

1. **JSON, unmarshalled by the route.** In the JSON route of `SupplierFeedFileRoutes`, replace the line
   `.to("bean:supplierFeedFile?method=importFile")` with two steps, and delete the comment `TODO(lab-4.1)` with the
   line under it:

   ```java
                   .unmarshal().json(JsonLibrary.Jackson, SupplierFeed.class)
                   .bean(importer, "importFeed(${body.supplier}, ${body.items})")
   ```

   with the imports `com.shopcentral.catalog.feed.domain.SupplierFeed` and
   `org.apache.camel.model.dataformat.JsonLibrary`. After `unmarshal` the body is a `SupplierFeed`; the bean call
   names the two arguments of `importFeed` in Simple. The field `importer` was already injected; delete the comment
   above it that says it is used from Lab 4 on.

2. **The old reader goes.** Delete `SupplierFeedFile.java` (its `TODO(lab-4.2)` is in its Javadoc). Nothing else
   uses it: the route was its only caller.

3. **The translator.** In `FeedTranslator.fromHarbourline`, replace `TODO(lab-4.3)` with the loop that turns each
   variant into one line:

   ```java
           for (HarbourlineCatalogue.Product product : orEmpty(catalogue.products())) {
               for (HarbourlineCatalogue.Variant variant : orEmpty(product.variants())) {
                   items.add(new SupplierFeedItem(product.code(), product.title(), product.brand(),
                           product.category(), variant.sku(), variant.label()));
               }
           }
   ```

   It decides nothing: a product in a category we do not have is passed on, and the importer rejects it.

4. **The XML route.** Replace `TODO(lab-4.4)` and the line under it with the second route, on the same folder:

   ```java
           from(inbox + "&include=.*\\.xml")
                   .routeId(XML_ROUTE_ID)
                   .onCompletion().process(FeedFileRequestId::clear).end()
                   .process(new FeedFileRequestId())
                   .log("Feed file ${file:name} taken from the inbox (${file:size} bytes)")
                   .unmarshal().jacksonXml(HarbourlineCatalogue.class)
                   .bean(translator, "fromHarbourline")
                   .bean(importer, "importFeed(${body.supplier}, ${body.items})")
                   .log("Feed file ${file:name} imported: ${body.received} received, ${body.created} created, "
                           + "${body.updated} updated, ${body.unchanged} unchanged, ${body.rejected.size} rejected");
   ```

   The body changes three times: the file, a `HarbourlineCatalogue`, a `SupplierFeed`, a `FeedReport`. Two routes,
   one per format, each with its own `include` on the same folder; on Day 8 they become one route that chooses.

### Verify

1. **The tests.** Delete `@Disabled("enable in Lab 4")` from `UnmarshallingTest`, and the last `@Disabled` in
   `FeedFileRouteTest` (on `aFileThatCannotBeReadGoesToTheErrorFolder`) with its import. Run both:

   ```
   ./mvnw test -pl catalog-service -am "-Dtest=UnmarshallingTest,FeedFileRouteTest" -Dsurefire.failIfNoSpecifiedTests=false
   ```

   ```
   [INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 19.67 s -- in com.shopcentral.catalog.camel.FeedFileRouteTest
   [INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 2.746 s -- in com.shopcentral.catalog.camel.UnmarshallingTest
   [INFO] Tests run: 11, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

   `UnmarshallingTest` adds two routes of its own to the running context, `direct:` in and nothing out, to look
   at what `unmarshal` makes of each sample file, before any importer is involved.

2. **The XML feed.** Restart catalog-service. Three routes start, and the XML file that has waited since Lab 2 is
   taken at the XML route's first poll:

   ```
   10:05:44.228 INFO … AbstractCamelContext : Routes startup (total:3)
   10:05:44.228 INFO … AbstractCamelContext :     Started feed-inbox-status (timer://feed-inbox)
   10:05:44.228 INFO … AbstractCamelContext :     Started supplier-feed-json (file://feeds/inbox)
   10:05:44.228 INFO … AbstractCamelContext :     Started supplier-feed-xml (file://feeds/inbox)
   10:05:44.228 INFO … AbstractCamelContext : Apache Camel 4.23.0 (camel-1) started in 11ms (build:0ms init:0ms start:11ms boot:1s106ms)
   10:05:44.783 WARN … CamelReadinessStateHealthIndicator : Probe in group 'camel', with id 'consumer:supplier-feed-json' failed with message 'Consumer has not yet polled route: supplier-feed-json (file://feeds/inbox)'
   10:05:45.239 INFO … feed-inbox-status : Feed inbox feeds/inbox: 1 waiting, 1 done, 1 failed (check 1, exchange AFD12391751FEBC-0000000000000000)
   10:05:46.236 INFO … [feed-harbourline-100546] supplier-feed-xml              : Feed file harbourline.xml taken from the inbox (947 bytes)
   10:05:46.425 INFO … [feed-harbourline-100546] c.s.c.f.a.SupplierFeedImporter : Supplier feed from harbourline: 5 received, 2 created, 2 updated, 0 unchanged, 1 rejected
   10:05:46.434 INFO … [feed-harbourline-100546] supplier-feed-xml              : Feed file harbourline.xml imported: 5 received, 2 created, 2 updated, 0 unchanged, 1 rejected
   ```

   The `WARN` lines are Camel's readiness check, asked by the run script before the file routes had polled once
   ([Study notes §1](#camel-inside-spring-boot-the-starter-placeholders-actuator)); they appear once or twice
   and not again. Four products with five variants became five items: two created (`reading-lamp`,
   `coastal-walks`), two updated (the seed's pan got `PAN-24` and `PAN-28`), one rejected (`patio-heater`, category
   `garden`). In the catalogue:

   ```
   curl http://localhost:8081/api/products/reading-lamp
   curl http://localhost:8081/api/products/cast-iron-pan
   ```

   ```json
   {"key":"reading-lamp","name":"Reading Lamp","description":null,"brand":"Harbourline","categoryKey":"home","status":"DRAFT","variants":[{"sku":"LAMP-BRASS","name":"Brass"}],"categoryKeys":["home"]}
   {"key":"cast-iron-pan","name":"Cast Iron Pan","description":"A pre-seasoned cast iron frying pan that goes from hob to oven.","brand":"Hearth","categoryKey":"kitchen","status":"PUBLISHED","variants":[{"sku":"PAN-26","name":"26 cm"},{"sku":"PAN-30","name":"30 cm"},{"sku":"PAN-24","name":"24 cm"},{"sku":"PAN-28","name":"28 cm"}],"categoryKeys":["kitchen"]}
   ```

   `curl "http://localhost:8081/api/products?status=DRAFT"` now has four items: `rain-jacket`, `wool-jumper`,
   `reading-lamp`, `coastal-walks`. `curl http://localhost:8081/api/products/patio-heater` is a `404` problem
   document: the rejected item created nothing.

3. **Both formats again, by hand.** Copy both feeds in once more:

   ```
   cp feeds/harbourline.xml feeds/inbox/                      (Windows: copy feeds\harbourline.xml feeds\inbox\)
   cp feeds/northfield.json feeds/inbox/                      (Windows: copy feeds\northfield.json feeds\inbox\)
   ```

   ```
   10:05:59.557 INFO … [feed-harbourline-100559] supplier-feed-xml  : Feed file harbourline.xml imported: 5 received, 0 created, 0 updated, 4 unchanged, 1 rejected
   10:06:00.352 INFO … [feed-northfield-100600]  supplier-feed-json : Feed file northfield.json imported: 5 received, 0 created, 0 updated, 4 unchanged, 1 rejected
   ```

   Each route took its own format; the JSON now goes through `unmarshal`, and the second delivery changed nothing.

4. **The broken file, read by the data format.** Copy `broken.json` in again:

   ```
   cp feeds/broken.json feeds/inbox/                          (Windows: copy feeds\broken.json feeds\inbox\)
   ```

   ```
   10:06:04.366 ERROR … [feed-broken-100604] o.a.c.p.e.DefaultErrorHandler : Failed delivery for (MessageId: AFD12391751FEBC-0000000000000004 on ExchangeId: AFD12391751FEBC-0000000000000004) at supplier-feed-json. Exhausted after delivery attempt: 1 caught: com.fasterxml.jackson.databind.JsonMappingException: Unexpected end-of-input: expected close marker for Object (start marker at [Source: REDACTED (`StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION` disabled); line: 4, column: 5])
    at [Source: REDACTED (…); line: 5, column: 1] (through reference chain: com.shopcentral.catalog.feed.domain.SupplierFeed["items"]->java.util.ArrayList[0])
   …
             supplier-feed-json/unmarshal1  unmarshal[org.apache.camel.model.dataformat.JsonDa            0
   …
   ```

   The failing step is now `unmarshal1`, the library is Jackson 2 (`com.fasterxml.jackson`), and the message says
   where the file stopped: line 5, inside the first item. The file is in `feeds/error/` again (it replaced the one
   from Lab 3). The folders:

   ```
   feeds/done:
   harbourline.xml
   northfield.json

   feeds/error:
   broken.json

   feeds/inbox:
   ```

5. **The API is still JSON.** `curl -i -H "Accept: application/xml" http://localhost:8081/api/products/reading-lamp`
   answers `HTTP/1.1 406`. Jackson's XML module is on the classpath now; without the guard in the project's starter
   that request would have answered XML.

### Watch out

- **Two Jacksons: the annotations on a bean that a route unmarshals must be Jackson 2's.** The core annotations,
  `@JsonProperty`, `@JsonIgnoreProperties`, `@JsonCreator`, live in one shared jar
  (`com.fasterxml.jackson.annotation`) and work for both. The others do not: `@JsonNaming` or `@JsonDeserialize`
  from `tools.jackson.databind.annotation` (Jackson 3, which your IDE may offer first) compiles, and the route's
  mapper ignores it. We tried it: a record with Jackson 3's `@JsonNaming(SnakeCaseStrategy.class)` failed to read
  `{"product_key": "k"}` with `Unrecognized field "product_key"`; with Jackson 2's
  `com.fasterxml.jackson.databind.annotation.JsonNaming` it worked. The XML annotations of `HarbourlineCatalogue`
  are `com.fasterxml.jackson.dataformat.xml.annotation`, for the same reason.
- **Jackson 2 fails on a field it does not know; Spring's Jackson 3 ignores it.** A supplier who adds
  `"colour": "grey"` to an item breaks the route: we dropped such a file and it went to `feeds/error` with
  `UnrecognizedPropertyException: Unrecognized field "colour"`. The same JSON posted to the REST API passes.
  Decide which you want; to be tolerant, put `@JsonIgnoreProperties(ignoreUnknown = true)` on `SupplierFeedItem`.
- **`unmarshal().json()` without a class makes a `Map`**, and `${body.supplier}` still finds the supplier, so the
  mistake gets as far as the importer, which fails with
  `ClassCastException: class java.util.LinkedHashMap cannot be cast to class …SupplierFeedItem`: the items are
  maps. Always give the target class.
- **Jackson XML expects a wrapper around a list** unless told otherwise. Without
  `@JacksonXmlElementWrapper(useWrapping = false)`, `<product>` elements directly under `<catalogue>` do not
  unmarshal into the list; on a record the error is `Should never call 'set()' on setterless property ('product')`.
  The annotations are the lesson of `HarbourlineCatalogue`: read them against the XML.
- **`${body.rejected.size}`** in the log calls `size()` on the list. Simple calls methods by name, and a typo is an
  error only when the step runs, not at start-up.
- **The importer still logs its own line**, so each file has two "imported" lines, one from the route and one from
  the importer. That duplication goes away on Day 8, when the feed is split item by item.

### Challenge

A third supplier sends a CSV file, `sku;name;category`. Without writing it: which Camel module would you add, which
records would you write in that supplier's shape, and which existing class would you copy for the translation?
Then the other way round: marshal a `FeedReport` to JSON and write it next to the imported file, as
`feeds/done/northfield.json.report`. Two steps at the end of the JSON route: `.marshal().json(JsonLibrary.Jackson)`
and `.to("file:feeds/done?fileName=${file:name}.report")`. Run it and open the file. What does it contain, and which
Jackson wrote it? Take the two steps out again afterwards: the path is not a setting, and the tests would write
reports into `catalog-service/feeds/done`.

### In the real world

Every integration project meets the second supplier. The first one's format is copied into the model ("it is only
JSON"), and the second one's breaks it. Unmarshalling into the sender's own records and translating, one translator
per sender into one canonical model, is what keeps the catalogue's model the catalogue's: a sender who changes its
format changes one record and one translator. The two-Jackson situation is a real and current one: libraries move
from Jackson 2 to 3 at their own pace, and for a while many Spring Boot 4 services will have both. Teams that know
which code uses which mapper, and test the beans a route reads with the route's own data format, as
`UnmarshallingTest` does, are not surprised by it.

## Ship it

1. **Everything as it should be left.** `feeds/inbox` is empty or holds only files you put there on purpose;
   `feeds/done` and `feeds/error` may stay, Git ignores them. Any Challenge code is taken out again: no
   `HeartbeatRoute`, no `noop`, no `.report` step.

2. **The whole build from scratch**, with nothing skipped, in a terminal where `CONFIG_PORT` is not set. Stop the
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
   [INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 94, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 63, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

   About two minutes and ten seconds on the authors' machine.

3. **No leftovers.** Search the project for `TODO(lab-` and for `@Disabled`: none should be found.
   `SupplierFeedFile.java` no longer exists.

4. **The acceptance criteria.** Walk the eight of the [feature brief](#feature-brief) with your neighbour as reviewer,
   with the light start running: criteria 4 to 7 are a file copied into `feeds/inbox` each, criterion 8 one `curl`.
   On a database that has seen the feeds before, criteria 4 and 5 show `unchanged` instead of `created`; the
   products and the moved files are what to check.

5. **The documents.** `docs/camel.md` has the words of today (section 1), the three routes (section 2), and where
   each topic is in the code (section 3). Correct what does not match what you built.

6. **Commit**, if you work in Git: one commit per lab is ideal.

## Wrap-up: what you can now do

- Say what an integration framework is for, name the groups of patterns of the Enterprise Integration Patterns
  book, and argue for Camel, Spring Integration, Spring Batch or plain Spring code in a given case.
- Explain the CamelContext and how it lives beside Spring's, and use the words route, endpoint, URI, component,
  consumer, producer, exchange, message, header, property and processor correctly.
- Write a route in the Java DSL as a Spring bean, and say why `configure()` runs once and what that means for
  placeholders and breakpoints.
- Call a Spring bean from a route for a transformation, write a processor for the mechanics of a message, and
  choose between them.
- Build a file route with the options that matter: `include`, `delay`, `readLock`, `move`, `moveFailed`, and know
  `noop`, `idempotent` and done-files and when each is needed.
- Give every file a request id that reaches every log line of its import.
- Unmarshal JSON and XML into records with Camel's data formats, map XML with Jackson's annotations, and translate
  a sender's shape into your own model in a bean.
- Explain the two Jacksons in a Spring Boot 4 service with Camel, and avoid the annotation and unknown-field traps.
- Read Camel's start-up lines, `/actuator/camelroutes` and an error with its message history.

Three questions to take home: Where in your systems does data arrive as files, and what happens there today to a
file that is half-written, broken or delivered twice? How many formats of the same thing ("a product", "an order")
does your system accept, and is there one model behind them or one per sender? And which of your integrations is a
loop someone wrote by hand that a route of ten lines would replace?

## Next session

**D7-S2 · Messaging with Camel: ActiveMQ, Kafka and HTTP.** Order events move between two services. After the
break the integration leaves catalog-service: ActiveMQ arrives as a container, order-service gets a sender route in
the place of yesterday's HTTP call to notification-service, and notification-service a receiver route that
unmarshals the JSON message into a bean and processes it, then the same with XML on the same queue. The same pair
then runs over Kafka, and a route calls the catalogue's REST API. The request id crosses the broker in a message
header. Its starter is this session, finished; pull `apache/activemq-classic:6.2.0` and `apache/kafka:4.4.0` in the
break if you have not.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `Routes startup (total:0)` after Lab 1, and no status line | The running JAR is the old one: restart catalog-service as in [Before the session](#before-the-session). Or `FeedInboxStatusRoute` lost its `@Component`. |
| catalog-service does not start: `There are 1 parameters that couldn't be set on the endpoint … Unknown parameters=[{…}]` | An option in a URI is misspelt (`perid`, `moveFaild`, `readlock`); the message names it. Options are case-sensitive. |
| catalog-service does not start: `No language could be found for: …` | A `.log("name", "message")` with two strings: the first is read as a language. Use `.log(LoggingLevel.INFO, "name", "message")` or one string. |
| catalog-service does not start: `Could not resolve placeholder 'shopcentral.feed.status-period'` (or `inbox`, `poll-delay`) | The configuration did not arrive: the config server is not running, or `local-config-repo/` is older than `config-repo/`. `./config-repo.sh --reset` (Windows `.\config-repo.cmd --reset`), then restart catalog-service. |
| The status line says `check 1` and then nothing for minutes | That is Lab 2's processor working: nothing changed. Copy a file into `feeds/inbox` and wait up to thirty seconds. |
| The log shows `Feed inbox check …` but `${exchangeProperty.CamelTimerCounter}` prints nothing | `includeMetadata=true` is missing from the timer's URI. |
| A file copied into `feeds/inbox` is never taken, and the status route counts it `waiting` | The service watches another folder: it was started outside the project folder (look at `Started supplier-feed-json (file://…)` and at `catalog-service/feeds/`). Or the file's extension matches no route: before Lab 4, `.xml` waits on purpose. |
| A file is taken, and the status route never counts it at all | It is not `.json` or `.xml`; `FeedInbox` counts only those. |
| Every JSON file goes to `feeds/error`, and the error names the bean `supplierFeedFile` | Lab 3: the name in the URI is misspelt, or `SupplierFeedFile` lost its `@Component`. Lab 4: the route still calls `bean:supplierFeedFile` after the class was deleted; step 1 replaces that line. |
| Lab 4: the XML file goes to `feeds/error` with a `JsonMappingException` about `product` or `variant` | `HarbourlineCatalogue`'s annotations were changed, or imported from `tools.jackson…` instead of `com.fasterxml.jackson…`. Compare with the starter's. |
| Lab 4: a JSON feed fails with `UnrecognizedPropertyException` | The file has a field `SupplierFeedItem` does not have. Correct the file, or see Lab 4, Watch out. |
| Lab 4: the importer fails with `ClassCastException: class java.util.LinkedHashMap cannot be cast to …` | The `unmarshal` step has no target class: `json(JsonLibrary.Jackson, SupplierFeed.class)`. |
| `GET /api/…` with `Accept: application/xml` answers XML | The guard in `shopcentral-starter` is switched off (`shopcentral.json-only-api.enabled=false`) or the module was not rebuilt. `MvcMachineryTest` in catalog-service fails in that case too. |
| `/actuator/camelroutes` answers `404` | `camelroutes` is missing from `management.endpoints.web.exposure.include` in `config-repo/catalog-service.yml`, or `local-config-repo/` is old: `--reset`, restart. |
| `WARN … CamelReadinessStateHealthIndicator : … Consumer has not yet polled route` at start-up | Expected, once or twice: a health request came before the file routes' first poll. It goes away by itself. |
| Windows: the file stays in `feeds/inbox`, and the log says it could not be renamed or moved | The file is open in an editor or a viewer. Close it; the next poll takes it. |
| `FeedFileRouteTest` times out waiting for a file in `target/feeds/done` | Another catalog-service, or a test from the IDE, watched the same `target/feeds/inbox`. Run one build at a time; `./mvnw clean` and run again. |
| Tests: `Could not find a valid Docker environment` | The Docker engine is not running, or Testcontainers cannot find it. With Colima, the build from a terminal finds it by itself (a Maven profile in the parent POM); for tests run from the IDE, set `DOCKER_HOST` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` as the comment in that profile says. |
| `./mvnw verify` fails while the system is running, on Windows: `Failed to delete …\target\….jar` | A running JAR cannot be replaced. `.\stop.cmd` first. |
| `RefreshFromGitTest` fails after about thirteen seconds per test | `CONFIG_PORT` is set in the terminal. Unset it for the tests, or use a second terminal. |
| `./run.sh` starts all eight processes | `START` is not set in this terminal (each terminal has its own variables). Stop with `./stop.sh`, set `INFRA` and `START`, start again. |
| PowerShell: Maven reports an unknown lifecycle phase such as `.failIfNoSpecifiedTests=false` | The `-D` argument was split at the dot. Put it in double quotes. |
| PowerShell: `curl` prints an object, or fails on `-H` | `curl` is an alias there. Use `curl.exe`, the `http/` file or Postman. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the session is in the `solution` folder on the `solution` branch, but parts of it only work once every lab is done. The next session starts from its own starter, so nothing is lost. |

<!-- /portal:hands-on-lab -->
