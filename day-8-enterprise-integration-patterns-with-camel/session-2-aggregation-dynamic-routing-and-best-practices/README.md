# D8-S2 · Aggregation, dynamic routing and best practices

**The patterns are applied to the checkout, and the routes are made fit for production.** Day 8 · Session 2 ·
110 minutes · about 95 minutes of labs · runs: catalog-service, pricing-service, inventory-service,
notification-service and order-service with the config server and the registry, MySQL and ActiveMQ in
containers; the stand-alone feed-agent in a terminal of its own

<!-- portal:study-notes -->

## 1 · Aggregation: the split feed reassembled, with completion rules

### The Aggregator in the book

*Enterprise Integration Patterns* describes the **Aggregator** as "a special filter that receives a stream of
messages and identifies messages that are correlated. Once a complete set of messages has been received, the
Aggregator collects information from each correlated message and publishes a single, aggregated message."
It is the Splitter's partner: what was taken apart to be handled element by element is put together again,
or messages that were never one (the replies of three suppliers to one request for a quote) are combined.

```mermaid
flowchart LR
    S((split)) --> A1[item 1: CREATED] --> AG
    S --> A2[item 2: REVIEW] --> AG
    S --> A3[item 3: REJECTED] --> AG
    AG{{"aggregate by feedId<br/>until complete"}} --> SUM["one FeedSummary:<br/>3 of 3, 1 imported, 1 review, 1 rejected"]
```

The book's symbol is a funnel; its paragraph asks three questions, and every aggregator in every product has
to answer them:

| Question | The book's word | Camel's answer |
|---|---|---|
| Which messages belong together? | correlation | an expression, evaluated per message: `aggregate(header("feedId"), …)` |
| How do two of them become one? | aggregation algorithm | an `AggregationStrategy`: `aggregate(oldExchange, newExchange)` |
| When is a group finished? | completeness condition | one or more `completion…` rules |

### Correlation: which messages belong together

The **correlation expression** is evaluated for every message that arrives; its value is the key of the group
the message joins. Messages of the same key are collected together, messages of other keys in groups of
their own, and the aggregator keeps any number of groups open at once. That is what lets the outcomes of two
feeds that arrive interleaved end in two summaries.

```java
from("direct:quote-replies")
        .aggregate(header("requestId"), new CheapestQuote())   // one group per request
        ...
```

A good key is something every message of the group carries and no other group shares: a header set before
the split (the feed's id), a business key (an order number), a correlation id of the transport (JMS's
`JMSCorrelationID`). A message whose key is `null` cannot be placed; Camel throws
`CamelExchangeException: Invalid correlation key`, unless `.ignoreInvalidCorrelationKeys()` tells it to
drop such a message quietly.

### The aggregation strategy: the old exchange and the new

```java
public interface AggregationStrategy {
    Exchange aggregate(Exchange oldExchange, Exchange newExchange);
}
```

Camel calls it once per arriving message. `oldExchange` is what the group has collected so far, and it is
**`null` for the first message of a group**; `newExchange` is the newcomer. What the method returns is kept
as the group's state until the next message arrives or the group completes. Two common shapes:

```java
// Keep a running total in the body of the first exchange.
(total, next) -> {
    if (total == null) {
        return next;                                   // the first message starts the group
    }
    int sum = total.getMessage().getBody(Integer.class) + next.getMessage().getBody(Integer.class);
    total.getMessage().setBody(sum);
    return total;
}

// Collect every body into a list: Camel ships this one.
.aggregate(header("orderNumber"), new GroupedBodyAggregationStrategy())
```

Rules that keep a strategy correct: never forget the `null` case; build the state in a type of your own (a
record with a `plus` method, as the feed's `FeedSummary` has) rather than in loose headers; keep it free of
side effects, because Camel may call it from several threads for different groups; and take what you need
from the first message's headers (which feed, whose, how many expected) when the group starts.

### Completion: when a group is finished

| Rule | DSL | Completes the group when … | `CamelAggregatedCompletedBy` |
|---|---|---|---|
| By size | `completionSize(3)` or `completionSize(header("feedSize"))` | it holds that many messages; the expression is read from the first message, so each group can have its own size | `size` |
| By timeout | `completionTimeout(10000)`, `completionTimeout("{{…}}")` | no new message has arrived for that group for so long (an *inactivity* timeout, per group) | `timeout` |
| By interval | `completionInterval(60000)` | the clock says so: every open group is completed every interval, whatever it holds | `interval` |
| By predicate | `completionPredicate(simple("${body.last}"))` | the predicate is true for the aggregated exchange (or, with `eagerCheckCompletion()`, for the arriving one) | `predicate` |
| On a new group | `completionOnNewCorrelationGroup()` | a message with another key arrives: for input that is sorted by key | (the previous group) |
| From a batch consumer | `completionFromBatchConsumer()` | a polling consumer (files, a database poll) says its batch is over | `consumer` |
| On stop | `forceCompletionOnStop()` | the route or the application stops: open groups are completed instead of dropped | `force` |

Several rules can be combined; **the first that is met completes the group**, and the exchange property
`CamelAggregatedCompletedBy` (`Exchange.AGGREGATED_COMPLETED_BY`) says which one it was. The usual pair is
the one the feed uses: **size for the normal case, timeout for the case where something went missing.** A
size alone waits for ever for a message that will never come; a timeout alone makes every group wait the
full time, and closes a group early if one message is merely slow.

The steps inside `aggregate(…)…end()` run **once per completed group**, on the aggregated exchange, not once
per message. Steps after `end()` run for every message that entered, which is rarely what you want: put the
work inside.

### What happens to an incomplete group

An incomplete group is the interesting case, and the one a design must answer on purpose.

- **Closed by the timeout, and sent on as it is.** The default: the partial result goes through the steps
  inside the aggregator like a complete one, with `CamelAggregatedCompletedBy` = `timeout`. The receiver must
  tell the two apart; the feed's summary records `completedBy` and compares `received` with `expected`, and
  its log line says `INCOMPLETE`.
- **Thrown away.** `discardOnCompletionTimeout()` drops a group that timed out: right when only a complete
  set means anything (all parts of a multi-part document), wrong when someone must learn that a part is
  missing.
- **A late message starts a new group** with the same key, which will complete by timeout with one message.
  `closeCorrelationKeyOnCompletion(1000)` remembers the last thousand completed keys and refuses latecomers
  with a `ClosedCorrelationKeyException` instead.
- **Lost on a restart.** The open groups live in memory (`MemoryAggregationRepository`). A JVM that stops
  loses them; `forceCompletionOnStop()` completes them on a clean stop, and an `AggregationRepository` that
  persists (JDBC, a cache, Kafka-backed) keeps them across a crash. The feed does neither: a restart in the
  middle of a feed loses that feed's summary, not its items.

### The aggregator's own thread

The aggregator hands a completed group to a thread of its own: in this project's logs the summaries,
whether completed by size or by timeout, are written on `Camel (camel-1) thread #4 - Aggregator`. Two consequences: the message that completed a group by size returns to its sender before
the summary is written (a test must wait for it), and whatever lives on the sender's thread, a transaction,
a security context, the logging context, is not there. Topic 4 brings the request id back to those lines.

### Aggregation strategies elsewhere

The same interface appears wherever several messages become one: `split(expr, strategy)` (the Composed
Message Processor), `multicast(strategy)` (Scatter-Gather), `enrich(uri, strategy)` (the Content Enricher of
Day 7, which merges the store's name into the notice), `pollEnrich`, and `recipientList(…).aggregationStrategy(…)`.
The difference to the aggregator: those know exactly which messages to wait for, because they made them;
the aggregator learns it from correlation and completion, because its messages arrive from anywhere.

## 2 · The routing slip on the checkout flow

### The Routing Slip in the book

The **Routing Slip** answers "how do we route a message consecutively through a series of processing steps
when the sequence of steps is not known at design time and may vary for each message?" The answer: attach a
list of steps to the message *when it starts*, and let each step pass it to the next one on the list. The
name is from offices, where a folder travelled with a slip of paper that listed who had to read it, in order.

```mermaid
flowchart LR
    IN[preview request] --> SLIP["attach the slip:<br/>store, catalog, pricing"]
    SLIP --> S1[store] --> S2[catalog] --> S3[pricing] --> OUT[answer]
```

The order is decided once, by whoever writes the slip, typically from configuration or from the kind of
message (here: from the store). The steps do not know each other and do not know the order.

### Camel's `routingSlip`

```java
from("direct:quote")
        .setHeader("slip", method(itinerary, "stepsFor"))   // "direct:validate,direct:price,direct:tax"
        .routingSlip(header("slip"));
```

- The expression is **evaluated once**, when the message reaches the routing slip, and gives the endpoints as
  a list or as one string split at the **delimiter**, a comma by default (`.uriDelimiter(";")` to change it).
- The message visits them **in order, as a pipeline**: each endpoint receives what the one before returned,
  and the slip's result is the last endpoint's result.
- An endpoint URI that cannot be resolved (an unknown component, a malformed URI) fails the exchange,
  unless `.ignoreInvalidEndpoints()` skips it.
- The exchange property `CamelSlipEndpoint` holds the endpoint being visited, for a log line or a step that
  wants to know where it is.
- Changing the header inside a step changes nothing: the list was read before the first step.

### Why the slip suits the preview and not the checkout

A routing slip is a list of endpoints and nothing else: it has no word for "the third step failed, undo the
first", no decision about what to do when a service cannot be asked, no transaction around the whole. The
checkout of this course has all three (it releases the reservation when a later step fails, it decides
between accepting the order without stock and refusing it, and it stores the order in one local
transaction), and its tests from Day 5 prove them. Rebuilding that on top of a slip would mean an error
handler and a compensation route around each step: more code than the class it replaces, with the same
tests testing something else. So the slip is applied where it fits: a **checkout preview**, "what would this
order cost and would it be taken?", which runs the read-only steps of the checkout through the same ports,
reserves nothing and stores nothing. Having no side effect, it has nothing to undo. The real checkout and
its tests are unchanged. That judgement, "which flows are a list of independent steps, and which are a
transaction with compensations?", is the point of the lab as much as the DSL.

### Steps that answer instead of throwing

So that the slip and the router of topic 3 can be compared on the same input, a preview step that finds the
order would not be taken does not throw: it marks the preview as not orderable and adds its reason, and a
step after a refusal passes the preview on unchanged. A service that cannot be asked is still an exception,
and comes back to the caller as the error contract's problem document.

## 3 · Dynamic routing

### The Dynamic Router in the book

The **Dynamic Router** is "a router that can self-configure based on special configuration messages from
participating destinations". In Camel's sense, which is narrower and the one used every day: a router that
decides the next destination **after every step**, from the message as that step left it, until it decides
there is none.

```mermaid
flowchart LR
    IN[preview] --> D{"next(preview)?"}
    D -->|store| ST[store] --> D
    D -->|catalog| CA[catalog] --> D
    D -->|pricing| PR[pricing] --> D
    D -->|"limit, only if the total is large"| LI[limit] --> D
    D -->|"refused, once"| RE[refused] --> D
    D -->|null| OUT[answer]
```

### How Camel's `dynamicRouter` decides each step, and how it stops

```java
from("direct:adaptive")
        .dynamicRouter(method(navigator, "next"));

public String next(Preview preview) {          // called before the first step and after every step
    if (!preview.went("store")) {
        return "direct:step-store";
    }
    if (preview.total() > limit && !preview.went("limit")) {
        return "direct:step-limit";               // decided by what an earlier step found out
    }
    return null;                                  // finished
}
```

1. Camel evaluates the expression, usually a bean method, **with the message as it is now**.
2. A non-null answer is one endpoint (or several, comma-separated, visited in turn); the message is sent
   there, and the answer of that endpoint becomes the message.
3. Back to 1. **The router stops when the expression returns `null`** (or an empty value).

The method therefore needs a memory of where the message has been. Keep it **in the message** (the preview
lists the steps it went through), so the method is a plain function of its input and can be tested without
Camel; Camel's own `CamelSlipEndpoint` property holds only the last endpoint. A method that never answers
`null`, or that answers the same step again because the step did not record itself, **loops for ever** on
the caller's thread: write the stop condition first, and test it.

### Routing slip, dynamic router and their relatives

| | Routing slip | Dynamic router | `toD` | Recipient list |
|---|---|---|---|---|
| The way is decided | once, before the first step | after every step | once, per message | once, per message |
| Can react to what a step found | no | yes | no | no |
| Endpoints per message | a list, in order (pipeline) | one at a time, until `null` | one | a list, each gets a copy |
| Typical use | an itinerary from configuration | a workflow whose next step depends on the last answer | an address with a variable in it (Day 7's HTTP call) | send to whoever subscribed |

In the preview of today, the slip visits every step of its list even after the second has refused the
order; the router goes `store, catalog, refused` for the same request and stops, and asks the daily-limit
question only for an order whose total, known after pricing, is large enough to be worth it.

## 4 · Best practices: dynamic configuration, stand-alone Camel or inside Spring Boot, logging and error handling

### Dynamic configuration: placeholders, the config server, and when a value is read

Nothing about a route's surroundings belongs in the route: no folder, queue name, address, delay, timeout or
limit. In a Camel route inside Spring Boot:

| Written in the route | Resolved | From |
|---|---|---|
| `{{shopcentral.feed.inbox}}` in a URI or an option | **once, when the route is built** | Spring's `Environment`: the config server's repository, `application.yml`, environment variables, command-line arguments (the last win) |
| `${properties:shopcentral.feed.inbox}` in Simple | per message | the same `Environment`, as it is at that moment |
| a `@ConfigurationProperties` record passed to the builder | when the `RouteBuilder` runs | the same; needed where the DSL wants a number, not a string (`maximumRedeliveries(int)`) |
| `camel.component.activemq6.broker-url` | when the component starts | configured once per component; routes name only the queue |

A value from the configuration server is therefore picked up by a route **when the service starts**.
`POST /actuator/refresh` refreshes Spring's `Environment` and `@RefreshScope` beans; a route that was built
with `{{…}}` keeps its old value until it is rebuilt, which in practice means a restart. Design for that:
keep what must change at runtime in a bean read per message, and treat route options as start-up settings.

### Routes stopped and started at runtime

A route has a lifecycle of its own inside the running service: started, stopped, suspended. Camel's
Actuator endpoint `/actuator/camelroutes` lists the routes with their state and counters; with
`management.endpoint.camelroutes.read-only: false` it also accepts

```
POST /actuator/camelroutes/{routeId}/stop       (also start, suspend, resume)
Content-Type: application/json
```

Uses: hold the intake of a feed while the catalogue is being repaired, stop consuming a queue while the
database behind it is migrated, without stopping the service or its HTTP API. A stopped file route leaves
files in the folder; a stopped queue consumer leaves messages in the broker, where they wait. Two things to
know: Camel's health check counts a stopped route as unhealthy, so `/actuator/health` answers `503` while it
is stopped (a load balancer or Kubernetes would act on that); and such an endpoint changes production
behaviour, so it is never open to everybody.

### Camel inside Spring Boot, or stand-alone on Camel Main

The DSL is the same; what starts and hosts the `CamelContext` differs.

| | Inside Spring Boot (`camel-spring-boot-starter`) | Stand-alone (`camel-main`) |
|---|---|---|
| Who starts Camel | the starter, beside the `ApplicationContext` | `new Main(App.class).run(args)` in your `main` |
| Routes are found by | being Spring beans (`@Component`) | the package of the main class (or configured classes) |
| Configuration | Spring's `Environment`: config server, `application.yml`, environment | `application.properties`, system properties, environment variables |
| What a route can call | every bean of the service, in its transactions | what is in the JAR; other systems only through their APIs |
| Components | arrive with starters, auto-configured | each one a dependency of its own (`camel-file`, `camel-http`, even `camel-bean` for Simple's `${body.x}`) |
| Operations | Actuator: health, routes, loggers, metrics | a log and the process; add what you need |
| Size and start-up | a Spring Boot service: seconds, a few hundred MB | a few dozen MB, well under a second |

Camel inside Spring Boot fits when the integration is part of a service: it calls the service's beans, shares
its configuration and its operations. Stand-alone fits a small agent that runs where the data is (at a
supplier's, beside a legacy system), a command-line job, or a process that must start fast and stay small.
(Camel also runs on Quarkus and as Camel K or JBang scripts; the trade-offs are the same in other clothes.)

### Logging: names, levels, the MDC, and masking

- **Every route has an id**, and the `log` steps of a route log under that id as the logger's name. A route
  can therefore be made louder or quieter by itself, `logging.level.supplier-feed-file: DEBUG`, or at runtime
  through `/actuator/loggers/supplier-feed-file`. Lines that belong to a business audience get a logger of
  their own: `.log(LoggingLevel.INFO, "feed-audit", "…")`.
- **The logging context (MDC) is per thread.** Day 7 put the request id into the MDC by hand at the start of
  a route and took it out at the end; that only covers the consumer's thread. The aggregator, a parallel
  multicast, a `seda` consumer and a redelivery run elsewhere. `camel-mdc` (with `camel.mdc.enabled: true`
  and `camel.mdc.custom-exchange-headers: requestId`) makes Camel put the header into the MDC **around every
  step, on whichever thread runs it**, so the request id travels with the message, where it belongs. The
  older `camel.main.use-mdc-logging` is deprecated in this Camel version in its favour.
- **Masking.** `camel.main.log-mask: true` makes Camel replace the values of things that look like secrets
  (`password=…`, `passphrase=…`, `secretKey=…`) with `xxxxx` in what Camel itself logs: log steps, the
  tracer, the message history. It knows passwords, not personal data: an e-mail address is not masked, and
  what is not Camel's to log (your own `log.info`) is not touched.
- **Levels.** Audit lines at `INFO`, a rejected or put-aside message at `WARN`, a message that needs a person
  (a dead letter) at `ERROR`. A known, expected failure is one line with its reason; a stack trace is for the
  unexpected.

### Error handling: what a route does with an exception

An exception that no step catches goes to the route's **error handler**.

| Error handler | What it does | When |
|---|---|---|
| `defaultErrorHandler()` (Camel's default) | no redelivery unless configured; logs the failure with the message history and a stack trace; the exception goes back to the consumer, which fails the exchange (a file to `moveFailed`, a JMS message rolled back or lost) | until you decide something better |
| `deadLetterChannel("uri")` | redelivers as configured, then sends the message to the dead-letter endpoint and marks the exchange as handled: the consumer sees success | messages that must not be lost and must not block the rest |
| `noErrorHandler()` | none: the exception goes straight back to whoever called | routes called from Java (`ProducerTemplate`), where the caller decides |

**Redelivery** repeats the failed *step*, not the whole route, with the message as it was before that step:
`maximumRedeliveries(2)`, `redeliveryDelay(500)`, and `useExponentialBackOff().backOffMultiplier(2)` for
500 ms, then 1 s, then 2 s (`maximumRedeliveryDelay` caps it, `useCollisionAvoidance` adds jitter). It is
for failures that may go away: a busy database, a broker that restarts, a 503. It needs the step to be safe
to repeat.

The **Dead Letter Channel** is a pattern of the book in its own right: a channel where messages go that
could not be delivered, so that one bad message neither blocks the others nor disappears. In Camel,
`useOriginalMessage()` sends the message **as it entered the route** (not as the failing step left it, half
transformed) to the dead letters, which is what a person who looks at it later, or a replay, needs; note
that it also restores the original headers. A dead letter needs a reason beside it (a header, a log line)
and an owner who looks.

### `onException`: handled, continued, and not at all

`onException(SomeException.class)` treats chosen exceptions differently from the error handler's rule. It
is matched by type (the closest in the class hierarchy wins), can have its own redelivery, and its own steps.

| | The exchange afterwards | The consumer sees | Use for |
|---|---|---|---|
| `handled(true)` | the exception is removed; the `onException` steps' result is the answer; **the rest of the route does not run** | success | a known failure that has been dealt with (sent to a dead-letter queue, answered with an error message) |
| `continued(true)` | the exception is removed and **the route goes on with the next step** after the one that failed | success | a step that is optional (an enrichment that may fail) |
| `handled(false)` (the default) | the exception stays on the exchange after the `onException` steps | failure | a failure the consumer must see: the file consumer moves the file to its error folder |

```java
onException(JsonProcessingException.class)         // cannot be read: trying again will not help
        .maximumRedeliveries(0)
        .handled(false)                              // the file consumer must see the failure
        .log(LoggingLevel.WARN, "Unreadable: ${exception.message}");

onException(ConnectException.class)                 // the partner is down: try again, patiently
        .maximumRedeliveries(5).redeliveryDelay(2000).useExponentialBackOff();
```

`onWhen(predicate)` narrows an `onException` further (only this exception with that message), and
`retryWhile(predicate)` replaces the count by a condition. The rule of thumb: **retry what may get better,
dead-letter what will not, and never let the default decide.**

## 5 · Testing a route

### Four ways to test a Camel route

| Style | What runs | Fast? | Proves | In this project |
|---|---|---|---|---|
| A rule as a plain method | no Camel at all | milliseconds | the decision | `FeedItemRules`, `PreviewNavigator.next` |
| A `DefaultCamelContext` with a route of the test's own | Camel, no Spring | well under a second | a DSL feature, a processor | `BeansAndProcessorsTest` |
| Camel's test support for Spring Boot, mocks and advice | the real routes, a slice of Spring, fakes | about a second | where messages go, what happens on failure, without the surroundings | today's `FeedRoutesWithMocksTest` |
| The whole application with containers | everything, files, MySQL, a broker | tens of seconds | that it works for real | `FeedFileRouteTest`, `ErrorHandlingTest` |

A healthy suite has a few of the last kind and many of the others.

### Camel's test support for Spring Boot

`camel-test-spring-junit6` brings a JUnit extension and annotations for a `@SpringBootTest`:

| Annotation | Effect |
|---|---|
| `@CamelSpringBootTest` | Camel's extension for the test: it reads the annotations below |
| `@MockEndpoints("direct:feed-*")` | puts a mock endpoint in front of every matching endpoint: `mock:direct:feed-audit` records what passes and lets it through to the real one |
| `@MockEndpointsAndSkip("http:*")` | the same, but the real endpoint is not called: for things a test must not reach |
| `@UseAdviceWith` | the context is not started by Spring; the test changes routes first and calls `camel.start()` itself |
| `@ExcludeRoutes(SomeRoutes.class)` | leaves route classes out of the context |
| `@DisableJmx`, `@ShutdownTimeout`, `@EnableRouteCoverage` | smaller knobs: no JMX, a short shutdown, a coverage report of which steps were used |

### Mock endpoints

A `MockEndpoint` holds **expectations**, set before the message is sent, and is asked afterwards whether
they were met:

```java
@EndpointInject("mock:direct:shipping")
MockEndpoint shipping;

shipping.expectedMessageCount(1);
shipping.expectedHeaderReceived("country", "IN");
template.sendBody("direct:orders", order);
MockEndpoint.assertIsSatisfied(camel);             // waits up to ten seconds, then fails with what it saw
```

`expectedBodiesReceived(…)` compares bodies with `equals` (records make that easy),
`whenAnyExchangeReceived(processor)` makes a mock answer something, and `getExchanges()` gives what arrived
for assertions of your own.

### Advice: changing a route for one test

`AdviceWith.adviceWith(camel, "routeId", route -> …)` changes a route before the context starts, without
touching its code:

| Method | Does |
|---|---|
| `replaceFromWith("direct:in")` | the route's consumer becomes an endpoint the test sends to: a file route without a folder, a queue route without a broker |
| `weaveById("call-importer").replace().…` | finds the step with that id (`.id("call-importer")` in the route) and puts other steps in its place: a failure on demand |
| `weaveByToUri("http:*").replace().to("mock:http")` | the same, found by the endpoint a step sends to |
| `weaveAddLast().to("mock:end")` | adds a step at the end |
| `mockEndpointsAndSkip("http:*")` | the annotation's effect, for one route |

Ids on steps are what makes `weaveById` stable; a test that weaves by position breaks when someone adds a
log line.

### `NotifyBuilder`: waiting for a route without changing it

For a test that runs the real thing (a file dropped, a message on a queue) and must wait until Camel has
finished, `NotifyBuilder` (in `camel-core-model`, no extra dependency) watches exchanges complete:

```java
NotifyBuilder done = new NotifyBuilder(camel).fromRoute("supplier-feed-file").whenDone(1).create();

Files.copy(sample, inbox.resolve("northfield.json"));

assertThat(done.matches(10, TimeUnit.SECONDS)).isTrue();   // true once one exchange of that route is done
```

`whenCompleted(n)` counts only successes, `whenFailed(n)` failures, `wereSentTo("direct:feed-audit")` narrows
to exchanges that passed an endpoint. It replaces `Thread.sleep` and polling loops: the test waits exactly
as long as the route needs, and fails with a clear `false` when it never finishes.

## Interview questions

1. **What are the three questions every aggregator must answer?**
   Which messages belong together (the correlation expression), how two of them become one (the aggregation
   strategy), and when a group is finished (the completion rules).

2. **What is `oldExchange` in an `AggregationStrategy` the first time it is called for a group?**
   `null`. The first message starts the group; the strategy must handle that case.

3. **Name four completion rules of Camel's aggregator.**
   Size, timeout (inactivity per group), interval (by the clock, for every group), predicate; also on a new
   correlation group, from a batch consumer, and forced on stop.

4. **Why combine completion by size with completion by timeout?**
   Size completes the normal case as soon as everything has arrived; the timeout closes a group whose last
   message will never come, so that it is not kept for ever. Size alone waits for ever; timeout alone makes
   every group wait.

5. **What happens to an incomplete group when the timeout fires, and what are the alternatives?**
   By default it is completed as it is and sent on, marked `timeout` in `CamelAggregatedCompletedBy`; the
   receiver must tell it from a complete one. `discardOnCompletionTimeout()` drops it instead. A late message
   starts a new group unless `closeCorrelationKeyOnCompletion` refuses it.

6. **Where do an aggregator's open groups live, and what does a restart do to them?**
   In memory by default; a restart loses them. `forceCompletionOnStop()` completes them on a clean stop, and
   a persistent `AggregationRepository` survives a crash.

7. **Why does a test that sends the last message of a group not see the aggregated result at once?**
   The completed group is processed on the aggregator's own thread, after the sender's call has returned.
   The test must wait for it (Awaitility, `NotifyBuilder`, a mock endpoint).

8. **What is a routing slip?**
   A list of steps attached to the message before it starts; the message visits them in order, each getting
   the previous one's result. In Camel: `routingSlip(expression)`, a comma-separated list of endpoints,
   evaluated once.

9. **Why was the routing slip used for a checkout preview and not for the checkout itself?**
   The checkout needs a compensation when a later step fails, a decision when a service cannot be asked, and
   one transaction; a slip is a list of endpoints with none of that. The preview has no side effect, so
   there is nothing to undo.

10. **How does a dynamic router decide its steps, and how does it stop?**
    It evaluates its expression (usually a bean method) before the first step and again after every step,
    with the message as the last step left it; the answer is the next endpoint. It stops when the answer is
    `null`.

11. **What is the classic bug of a dynamic router?**
    A method that never returns `null`, typically because it does not know where the message has already
    been: the route loops for ever. Record the steps in the message and test the stop condition.

12. **Routing slip, dynamic router, `toD`, recipient list: which can react to what a step found out?**
    Only the dynamic router.

13. **A route option is `{{shopcentral.feed.summary-timeout}}`. You change it in the configuration
    repository and call `/actuator/refresh`. What happens?**
    Nothing for the running route: the placeholder was resolved when the route was built. A restart picks it
    up. `${properties:…}` in Simple would be read per message.

14. **How do you stop one route of a running Spring Boot service, and what are the side effects?**
    `POST /actuator/camelroutes/{id}/stop` with `Content-Type: application/json`, once
    `management.endpoint.camelroutes.read-only` is `false`. The consumer stops (files wait in the folder,
    messages in the queue) and Camel's health check reports the service as DOWN until the route is started.

15. **When would you run Camel stand-alone rather than inside Spring Boot?**
    For a small agent or job that runs where the data is, must start fast and stay small, and needs nothing
    of a service's beans: Camel Main. Inside Spring Boot when the routes call the service's beans and share
    its configuration, transactions and Actuator.

16. **Why does the request id disappear from log lines written by an aggregator or a parallel multicast,
    and how is it brought back?**
    The MDC is per thread, and those steps run on Camel's pool threads. `camel-mdc` with
    `custom-exchange-headers: requestId` puts the header into the MDC around every step, on any thread.

17. **What does `camel.main.log-mask` mask, and what not?**
    Values that look like secrets (`password=`, `secretKey=`, …) in what Camel logs. Not personal data such
    as e-mail addresses, and not what your own code logs.

18. **What does Camel's default error handler do with an exception?**
    No redelivery unless configured; it logs the failure with the message history and a stack trace and
    returns the exception to the consumer, which fails the exchange.

19. **What is a dead-letter channel, and why `useOriginalMessage()`?**
    An endpoint where messages go that could not be delivered after the redeliveries, so they are neither
    lost nor blocking. `useOriginalMessage()` sends the message as it entered the route, not half
    transformed, so it can be read and replayed.

20. **What does redelivery repeat?**
    The failed step, with the message as it was before that step; not the whole route. The step must be safe
    to repeat.

21. **`handled(true)`, `continued(true)`, `handled(false)` on `onException`: what does each do?**
    Handled: the exception is removed, the route stops there, the consumer sees success. Continued: the
    exception is removed and the route goes on after the failing step. Handled false (the default): the
    exception stays, the consumer sees a failure (a file goes to its error folder).

22. **Which failures should be redelivered and which not?**
    Redeliver what may get better (a busy database, a broker restart, a 503). Do not redeliver what will
    not (a file that cannot be parsed, a message that fails validation): send it aside at once.

23. **What do `@MockEndpoints` and `@MockEndpointsAndSkip` do?**
    Put a mock endpoint in front of every matching endpoint that records what passes; the first lets the
    message go on to the real endpoint, the second does not.

24. **How do you make a file route testable without a folder, and a step fail on demand?**
    `AdviceWith.adviceWith(camel, routeId, r -> r.replaceFromWith("direct:in"))`, and
    `r.weaveById("step-id").replace()…` for a step that has an id. With `@UseAdviceWith` the test starts the
    context itself after advising.

25. **What is `NotifyBuilder` for?**
    To wait in a test until a route has completed, failed or done a number of exchanges, without changing the
    route: `new NotifyBuilder(camel).fromRoute("x").whenDone(1).create()`, then `matches(10, SECONDS)`.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

The last session of the course. The supplier feed gets its missing half, the checkout gets a preview built
twice, and the routes of the two days are made fit for production.

- **Every feed ends in one summary.** The items a splitter sent their different ways are put together again
  by an aggregator, per feed: complete by size when every item reported back, closed by a timeout and marked
  incomplete when one never did. One log line per feed, and `GET /api/supplier-feeds/summaries`.
- **A checkout preview, as a routing slip**: `POST /api/checkout/preview` answers "what would this order
  cost, and would it be taken?" through a list of steps fixed per store in configuration, reserving and
  storing nothing.
- **The same preview, as a dynamic router**: `POST /api/checkout/preview/adaptive` decides each next step
  from what the last one found, stops at a refusal, and asks about the daily order limit only for a large
  order.
- **Production habits**: an item that cannot be stored is retried with back-off and then put into a
  dead-letter folder while the feed goes on; an unreadable file costs one line, not a stack trace; a route is
  stopped and started while the service runs; the same kind of route runs stand-alone on Camel Main in a
  program of its own; the request id is on every log line, whatever thread wrote it; secrets are masked.
- **A route tested without its surroundings**, with mock endpoints and advice, in about a second.

## Feature brief

**As** the catalogue team, **we want** one summary per supplier feed that says what became of every item,
and a feed that is not stopped by one bad item, **so that** we can answer a supplier's "did you take my file?"
with numbers, and find the item that failed without reading stack traces. **As** the shop, **we want** to
tell a shopper what an order would cost and whether it would be taken, before anything is reserved.

Acceptance criteria:

1. `./mvnw verify` is green with **458 tests, none skipped**: 17 in the starter, 19 in config-server, 8 in
   discovery-server, 159 in catalog-service, 27 in pricing-service, 22 in inventory-service, 27 in
   notification-service, 113 in order-service, 63 in api-gateway, 3 in feed-agent.
2. `feeds/harbourline-autumn.xml` dropped into the inbox ends in the log line
   `Feed … of harbourline is complete (by size): 5 of 5 item(s): …` and in the first entry of
   `GET /api/supplier-feeds/summaries`, with `"completedBy":"size"`.
3. `feeds/too-long-sku.json`: the item with the long SKU is tried three times and ends as a file in
   `feeds/dead-letter/`; the other two are imported; the file is in `feeds/done/`; the summary says
   `"received":2`, `"expected":3`, `"completedBy":"timeout"`. `feeds/broken.json` costs one `WARN` line and
   ends in `feeds/error/`.
4. `POST /api/checkout/preview` for store `in` goes `["store","catalog","pricing"]`, for store `uk`
   `["store","catalog","limit","pricing"]`; the adaptive preview of the same large order goes
   `["store","catalog","pricing","limit"]`, of an article not on sale `["store","catalog","refused"]`.
   `CheckoutAcrossFourServicesTest`, `GracefulDegradationTest` and `RetryTest` are unchanged and green.
5. The file route is stopped and started through Actuator; a file copied in meanwhile waits and is taken
   after the start. A message that is not a usable order lands on `shopcentral.orders.placed.dead` with its
   reason.
6. `./feed-agent.sh` delivers `feeds/northfield.json` from `feeds/agent/outbox/` to the catalogue's API.
7. `FeedRoutesWithMocksTest` proves where every item of a feed goes, and that a step that fails twice is
   redelivered, without a database or a folder.

How you work: a copy of the starter (or a branch), a green build after every lab, a commit after every lab if
you use Git.

## Before the session

**Stop the previous session's system first.** Run `./stop.sh` (Windows: `.\stop.cmd`) in the folder of the
session you worked in last. Its processes keep their ports otherwise, and the run script would report today's
services as up because the old ones answer its health check, while today's have failed with `Port … was
already in use`.

**You need** JDK 17 or newer, your IDE, Git on the command line, `curl`, and a running Docker engine with the
images `mysql:8.4`, `apache/activemq-classic:6.2.0` and `testcontainers/ryuk:0.14.0`, as installed with the
course's [set-up guide](../../SETUP.md) (Redis and Kafka only for the checkpoint's full start). No new image
today. New dependencies, downloaded by the first build: Camel's BOM in the parent POM, `camel-mdc-starter`,
`camel-test-spring-junit6` (tests only), and for the new module `feed-agent` `camel-main` with a few
components and Logback.

**Open the starter.** Copy this session's `starter/` folder to a place of your own **inside your home
directory** (Colima and Rancher Desktop share only that with containers), and open the copy in your IDE as a
Maven project. The starter is this morning's session, finished, plus some code that is not today's lesson.
**It also has two fixes in order-service that the Day 5 and Day 6 starters do not have:** the inventory
circuit breaker no longer counts a call that its bulkhead turned away (`BulkheadFullException`) as a failure,
and the database connection pool is 24 instead of 10, so a burst of checkouts no longer runs it dry
(`BulkheadAndPoolFixesTest` proves both).

**The light start of today.** Labs 1 and 4 need catalog-service; Labs 2 and 3 need order-service and the
services it asks (catalog, pricing, inventory); Lab 4 also needs notification-service and ActiveMQ. Seven
JVMs and two containers, no gateway, Redis or Kafka. In the folder that holds `compose.yaml`:

```
macOS, Linux:    INFRA="mysql activemq" START="config-server discovery-server catalog-service pricing-service inventory-service notification-service order-service" ./run.sh
PowerShell:      $env:INFRA="mysql activemq"; $env:START="config-server discovery-server catalog-service pricing-service inventory-service notification-service order-service"; .\run.cmd
cmd:             set INFRA=mysql activemq
                 set START=config-server discovery-server catalog-service pricing-service inventory-service notification-service order-service
                 run.cmd
```

```
 Container sbmc-mysql-1 Healthy
 Container sbmc-activemq-1 Healthy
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
pricing-service is up: http://localhost:8082/actuator/health
inventory-service is up: http://localhost:8084/actuator/health
notification-service is up: http://localhost:8087/actuator/health
order-service is up: http://localhost:8083/actuator/health
The shop: http://localhost:8080/api/products  (the gateway; give it ten seconds to learn where the services are)
…
```

The gateway's address does not answer with the light start, and does not need to: today's requests go to the
services' own ports. The first `./run.sh` builds the JARs (a minute or two). The data of the earlier days is
kept in MySQL's volume.

**Memory.** Measured with the light start (macOS, each JVM `-Xmx256m`, a few minutes after the start and
after feeds and previews): the seven JVMs had 0.54 GB resident, MySQL 477 MiB, ActiveMQ 239 MiB. macOS
compresses memory that is not used, so that under-reports; a JVM just started is about 280 MB. **Plan for
about 2.5 GB** for the light start, and about 3.5 GB for everything (eight JVMs, four containers: the
checkpoint's full start measured 1.3 GB for the JVMs and 1.0 GB for the containers on the same machine).

| | 16 GB laptop | 8 GB laptop |
|---|---|---|
| Lab 1 and the feed half of Lab 4 | the light start above | `INFRA="mysql" START="config-server discovery-server catalog-service" ./run.sh`: three JVMs and MySQL, about 1.2 GB |
| Labs 2 and 3 | the light start | the light start; `JVM_ARGS=-Xmx192m` in front if it is tight, and no build while it runs |
| Lab 4, receiver half | the light start | the light start (notification-service and ActiveMQ are in it) |
| Lab 4, stand-alone | `./feed-agent.sh` beside it | the same; the agent adds about 0.1 GB (`-Xmx64m`) |
| Lab 5 | nothing has to run: it is a test | the same; stop the system first if the build is slow |
| The checkpoint | `./run.sh` (everything) | the light start, and the order of the checkpoint sent to order-service directly |

On Windows, `$env:JVM_ARGS="-Xmx192m"` before `.\run.cmd`.

**The commands of the session.**

| | macOS, Linux | Windows (PowerShell) |
|---|---|---|
| Build and test everything | `./mvnw verify` | `.\mvnw.cmd verify` |
| Run some test classes | `./mvnw test -pl catalog-service -am -Dtest='AggregationTest' -Dsurefire.failIfNoSpecifiedTests=false` | `.\mvnw.cmd test -pl catalog-service -am "-Dtest=AggregationTest" "-Dsurefire.failIfNoSpecifiedTests=false"` |
| Build one service's JAR | `./mvnw -q package -DskipTests -pl catalog-service -am` | `.\mvnw.cmd -q package -DskipTests -pl catalog-service -am` |
| Drop a feed file into the inbox | `cp feeds/northfield.json feeds/inbox/` | `copy feeds\northfield.json feeds\inbox\` |
| Search a log | `grep -h "FeedSummaries" logs/catalog-service.log` | `findstr /L /C:"FeedSummaries" logs\catalog-service.log` |
| Follow a log | `tail -f logs/catalog-service.log` | `Get-Content logs\catalog-service.log -Wait -Tail 20` |
| The stand-alone agent | `./feed-agent.sh` | `.\feed-agent.cmd` |
| Stop everything except the containers | `./stop.sh` | `.\stop.cmd` |
| Make the configuration repository again from `config-repo/` | `./config-repo.sh --reset` | `.\config-repo.cmd --reset` |

In PowerShell type `curl.exe`, not `curl`, and put every `-D…` argument that contains a dot in double quotes.
The requests of today are also in `catalog-service/http/camel.http` (Labs 1 and 4),
`order-service/http/checkout-preview.http` (Labs 2 and 3), `notification-service/http/notifications.http`
(Lab 4), and in the Postman folders *Camel (D8-S2)*, *Checkout preview (D8-S2)* and *Order events with Camel
(D8-S2)*. The requests with a JSON body are easiest from the `.http` files or Postman on Windows.

**Restarting one service after a lab.** Labs 1 and 4 change catalog-service, Labs 2 and 3 order-service.

- **macOS, Linux.** Stop the one process, wait until it has gone, build its JAR, and let the script start
  what is missing (it leaves the others alone). For order-service, the same with `order-service`:

  ```
  kill $(cat .run/catalog-service.pid)
  while kill -0 $(cat .run/catalog-service.pid) 2>/dev/null; do sleep 1; done
  ./mvnw -q package -DskipTests -pl catalog-service -am
  INFRA="mysql activemq" START="config-server discovery-server catalog-service pricing-service inventory-service notification-service order-service" ./run.sh
  ```

- **Windows.** A JAR that is running cannot be replaced: close the minimised window named
  `sbmc-catalog-service` (or `sbmc-order-service`), build the JAR, and start again with the same `INFRA` and
  `START`. Closing the window is a clean stop.
- **Any platform, by hand.** In the project folder: `java -Xmx256m -jar catalog-service/target/catalog-service.jar`
  (Windows: `catalog-service\target\catalog-service.jar`). Start it from the project folder: the inbox
  `feeds/inbox` is relative to the folder the service is started in. Its log is then on your screen.

**By hand, without any script:** `./mvnw -q package -DskipTests`, `./config-repo.sh`,
`docker compose up -d --wait mysql activemq`, then one terminal per process, each started from the project
folder after the one before has logged `Started …`: config-server (with `ENCRYPT_KEY=shopcentral-classroom-key-not-a-secret`
in its environment), discovery-server, then catalog-, pricing-, inventory-, notification- and order-service,
each as `java -Xmx256m -jar <module>/target/<module>.jar`.

**The configuration repository: two folders, as on Day 5.** `config-repo/` is part of the project and is what
the tests read; `local-config-repo/` is what the config server serves. Today's settings are already in both
(the preview's steps, the summary's timeout, the redeliveries, Actuator's `read-only: false`, the MDC and the
masking). **After a change in `config-repo/`, run the `config-repo` script with `--reset`**, then restart the
service.

**The Windows scripts have not been run on a Windows machine by the authors**, today's `feed-agent.cmd`
included. If one misbehaves on yours, use the by-hand way.

**Ports.** Every port can be set from the environment, once per terminal window, before the scripts:
`CATALOG_PORT` (8081), `PRICING_PORT` (8082), `ORDER_PORT` (8083), `INVENTORY_PORT` (8084),
`NOTIFICATION_PORT` (8087), `CONFIG_PORT` (8888), `DISCOVERY_PORT` (8761), `MYSQL_PORT` (3306),
`ACTIVEMQ_PORT` (61616), `ACTIVEMQ_CONSOLE_PORT` (8161), and for the full start `GATEWAY_PORT`, `REDIS_PORT`,
`KAFKA_PORT`. `feed-agent.sh` and `feed-agent.cmd` read `CATALOG_PORT` too.

```
macOS, Linux:    export CATALOG_PORT=18081 ORDER_PORT=18083 MYSQL_PORT=13306 ACTIVEMQ_CONSOLE_PORT=18161
PowerShell:      $env:CATALOG_PORT=18081; $env:ORDER_PORT=18083; $env:MYSQL_PORT=13306; $env:ACTIVEMQ_CONSOLE_PORT=18161
```

Change the `@host` lines of the `.http` files and the `…Url` variables of the Postman environment to match.

**Run the first build.** The tests start MySQL and ActiveMQ in containers of their own. Expected, after about
two and a half minutes:

```
[INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 159, Failures: 0, Errors: 0, Skipped: 18
[INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 3
[INFO] Tests run: 113, Failures: 0, Errors: 0, Skipped: 12
[INFO] Tests run: 63, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 3
[INFO] BUILD SUCCESS
```

The 36 skipped tests are today's work: `AggregationTest` (Lab 1), `CheckoutPreviewRoutingSlipTest` (Lab 2),
`CheckoutPreviewDynamicRouterTest` (Lab 3), `ErrorHandlingTest`, `BestPracticesTest`, `DeadLettersTest`,
`FeedAgentTest` and three methods of this morning's `ChoiceAndSimpleTest` and `FeedFileRouteTest` whose
expected log line changes (Lab 4), `FeedRoutesWithMocksTest` (Lab 5). Each lab's Verify removes the
`@Disabled("enable in Lab N")` of that lab. On Windows, stop the system before a full build.

**What is already there.** So that the labs stay on today's subject, the starter has:

- For Lab 1: `FeedItemOutcome` and `FeedSummary` (domain), `FeedSummaries` (the last twenty summaries and the
  log line), `FeedOutcomes` (turns the end of each way through the routes into a `FeedItemOutcome`), the
  header `feedId` set in `supplier-feed`, the call of `FeedOutcomes` at the end of the rejected, review and
  accepted routes, a strategy on this morning's multicast that keeps the importer's report, the endpoint
  `GET /api/supplier-feeds/summaries`, and `shopcentral.feed.summary-timeout: 10s`.
- For Labs 2 and 3, in order-service: `CheckoutPreview` (the message), `CheckoutPreviewer` (the port),
  `CheckoutPreviewSteps` (the five steps on the checkout's own ports, no Camel type), `CheckoutPreviewProperties`
  and its settings in `config-repo/order-service.yml`, `CamelCheckoutPreviewer`, the controller, and the five
  step routes `direct:preview-*`.
- For Lab 4: the module `feed-agent` and its scripts, complete (you read and run it); `UnreadableFeedException`;
  the route `supplier-feed-dead-letter`; `FeedProperties.redeliveries` and `redeliveryDelay`;
  notification-service's receiver routes with their error handling and `OrderPlacedDeadLetters`, complete
  (you read and run them); `camel-mdc` in catalog- and notification-service, which replaces Day 7's
  hand-written `MDC.put` and `remove`; `log-mask`; Actuator's `read-only: false`.
- For Lab 5: `camel-test-spring-junit6` in catalog-service's POM, and `FeedRoutesWithMocksTest` with its
  annotations, its small Spring configuration and its third test.
- `docs/camel.md`: the words, every route, the practices, and where each topic of the two days is covered.

**Finding your way.** The `TODO(lab-x.y)` comments, x the lab and y the step, are in
`catalog-service/…/feed/infrastructure/SupplierFeedRoutes.java` and `FeedSummaryStrategy.java`,
`order-service/…/checkout/infrastructure/PreviewItinerary.java`, `PreviewNavigator.java` and
`CheckoutPreviewRoutes.java`, and `catalog-service/src/test/…/camel/FeedRoutesWithMocksTest.java`. IntelliJ
IDEA lists them under *View → Tool Windows → TODO*; in VS Code search for `TODO(lab-`.

**For the trainer: the clock.** Lab minutes include the few minutes of teaching that open each lab; the
feature brief is read at the start of Lab 1.

| Time | Block |
|---|---|
| 11:40 | Lab 1 (25), with the feature brief |
| 12:05 | Lab 2 (15) |
| 12:20 | Lab 3 (20) |
| 12:40 | **Break.** Labs 1 to 3 are done: the build is green, catalog- and order-service run with the new routes |
| 12:55 | Lab 4 (20) |
| 13:15 | Lab 5 (15) |
| 13:30 | Ship it, wrap-up and where to go from here (15) |
| 13:45 | The course's closing checkpoint |

The break comes 60 minutes into the session, after Lab 3. Labs 2 and 3 are short on typing and long on
comparing: send the same four requests to both endpoints and put the answers side by side. **Lab 4 holds four
things in 20 minutes**: build the error handler and stop and start a route (about ten minutes), then read and
run the rest (the stand-alone agent, the receiver's dead-letter queue, the logging) together; the trainer may
run the receiver part on the projector while the room runs the agent.

## Lab 1 · Aggregation: the split feed reassembled, with completion rules (25 min)

### Problem

This morning's feed is split and every item finds its way, but nobody can say what became of a *feed*.
`harbourline-autumn.xml` leaves five `feed-audit` lines among a dozen others and `5 item(s) routed`; whether three or four were
imported, and whether every item arrived somewhere at all, has to be counted by hand. And
`feeds/too-long-sku.json` shows the worse case: drop it into the inbox now,

```
cp feeds/too-long-sku.json feeds/inbox/            (Windows: copy feeds\too-long-sku.json feeds\inbox\)
```

and the log has an `ERROR` with a stack trace for the second item, `ACCEPTED` lines for all three, and
`3 item(s) routed`; the file is in `feeds/done/`. One item is not in the catalogue, and nothing that sums up
the feed says so.

### Concept

An aggregator collects the messages that share a correlation key into one, with an aggregation strategy,
until a completion rule says the group is finished: by size when every item reported back, by timeout when
one never will. The steps inside `aggregate(…)…end()` run once per finished group. Recap in
[Study notes §1 · Aggregation: the split feed reassembled, with completion rules](#1--aggregation-the-split-feed-reassembled-with-completion-rules).

### Steps

1. **`TODO(lab-1.1)` The strategy.** In
   `catalog-service/src/main/java/com/shopcentral/catalog/feed/infrastructure/FeedSummaryStrategy.java`,
   replace the TODO comment and `return outcome;` with:

   ```java
        FeedItemOutcome item = outcome.getMessage().getBody(FeedItemOutcome.class);
        if (summary == null) {
            // The first outcome of a feed: its headers say which feed, whose, and how many items to expect.
            outcome.getMessage().setBody(FeedSummary.of(
                    outcome.getMessage().getHeader(SupplierFeedRoutes.FEED_ID, String.class),
                    outcome.getMessage().getHeader(SupplierFeedRoutes.SUPPLIER, String.class),
                    outcome.getMessage().getHeader(SupplierFeedRoutes.FEED_SIZE, Integer.class)).plus(item));
            return outcome;
        }
        summary.getMessage().setBody(summary.getMessage().getBody(FeedSummary.class).plus(item));
        return summary;
   ```

   The parameters are named for what they hold here: `summary` is the group so far (`null` for the first
   outcome), `outcome` the newcomer. `FeedSummary.plus` is ready-made; it counts one outcome and keeps the
   sentence of a rejected item.

2. **`TODO(lab-1.2)` The aggregator.** In `SupplierFeedRoutes.java`, section "D8-S2 Lab 1: aggregation",
   replace the TODO comment with the route behind `direct:feed-outcome` (`OUTCOME`):

   ```java
        from(OUTCOME)
                .routeId("supplier-feed-summary")
                .aggregate(header(FEED_ID), new FeedSummaryStrategy())
                    // An outcome without a feedId belongs to no feed (an item sent to a route by hand): dropped.
                    .ignoreInvalidCorrelationKeys()
                    .completionSize(header(FEED_SIZE))
                    .completionTimeout("{{shopcentral.feed.summary-timeout}}")
                    // Camel notes on the exchange which rule closed the group: size or timeout.
                    .process(exchange -> exchange.getMessage().setBody(exchange.getMessage()
                            .getBody(FeedSummary.class)
                            .completedBy(exchange.getProperty(Exchange.AGGREGATED_COMPLETED_BY, String.class))))
                    .bean(summaries, "record")
                .end();
   ```

   The correlation key is the header `feedId` (the file's request id), the size is each feed's own
   `feedSize`, read from the first outcome; the timeout is ten seconds from the configuration repository.

3. **`TODO(lab-1.3)` Every way ends at the aggregator.** Three places in the same file, each a bean call that
   is already there and needs its message sent on. In `supplier-feed-rejected` the end becomes

   ```java
                .bean(outcomes, "rejected")
                .to(OUTCOME);
   ```

   in `supplier-feed-review`

   ```java
                .bean(outcomes, "review")
                .to(OUTCOME);
   ```

   and in `supplier-feed-accepted`, inside the `filter` after the multicast,

   ```java
                    .bean(outcomes, "imported")
                    .to(OUTCOME)
                .end();
   ```

   Delete the three TODO comments. Completion by size needs **every** way to report: a way that forgets turns
   every feed into a timeout.

4. **Enable the test.** Delete `@Disabled("enable in Lab 1")` and its import in
   `catalog-service/src/test/java/com/shopcentral/catalog/camel/AggregationTest.java`.

   ```
   ./mvnw test -pl catalog-service -am -Dtest='AggregationTest' -Dsurefire.failIfNoSpecifiedTests=false
   ```

5. **Restart catalog-service** as in [Before the session](#before-the-session).

### Verify

**The test:**

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 13.81 s -- in com.shopcentral.catalog.camel.AggregationTest
[INFO] BUILD SUCCESS
```

Its lines in the build's output show both rules, and the aggregator's own thread:

```
INFO  [#4 - Aggregator] … FeedSummaries : Feed one-55d6615b of northfield is complete (by size): 2 of 2 item(s): 2 imported (2 created, 0 updated, 0 unchanged), 0 for review, 0 rejected
WARN  [#4 - Aggregator] … FeedSummaries : Feed feed-3ca202c7 of northfield is INCOMPLETE (closed by timeout): 2 of 3 item(s): 2 imported (1 created, 1 updated, 0 unchanged), 0 for review, 0 rejected; 1 item(s) never reported back
```

`outcomesOfTwoFeedsThatArriveMixedEndInTwoSummaries` sends the outcomes of two feeds interleaved: the
correlation key keeps them apart. `aFeedWithAMissingOutcomeIsClosedByTheTimeoutAndSaysSo` sends two of three
(the tests' timeout is 1.5 seconds).

**Complete by size, with a file.** `cp feeds/harbourline-autumn.xml feeds/inbox/` (Windows:
`copy feeds\harbourline-autumn.xml feeds\inbox\`). After this morning's lines, one more (shortened as
this morning: time, process and logger's package left out; the thread is shown where it matters):

```
INFO  [feed-harbourline-autumn-122226] supplier-feed-file : Feed file harbourline-autumn.xml from harbourline: 5 item(s) routed
INFO  [#4 - Aggregator] [feed-harbourline-autumn-122226] FeedSummaries : Feed feed-harbourline-autumn-122226 of harbourline is complete (by size): 5 of 5 item(s): 3 imported (2 created, 1 updated, 0 unchanged), 1 for review, 1 rejected
```

(On a database that has seen the file before: `0 created, 0 updated, 3 unchanged`.) The summary is written on
the aggregator's thread and still carries the file's request id: that is `camel-mdc`, ready in the starter,
which Lab 4 explains. Then:

```
curl http://localhost:8081/api/supplier-feeds/summaries
```

```
[{"feedId":"feed-harbourline-autumn-122226","supplier":"harbourline","expected":5,"received":5,"created":2,"updated":1,"unchanged":0,"review":1,"rejected":1,"rejections":["PARASOL-2M: harbourline has no agreement for category 'garden'"],"completedBy":"size"}]
```

**Closed by the timeout.** `cp feeds/too-long-sku.json feeds/inbox/` once more, and wait ten seconds:

```
ERROR [feed-too-long-sku-122539] o.a.c.p.e.DefaultErrorHandler : Failed delivery for (MessageId: …) at supplier-feed-import. Exhausted after delivery attempt: 1 caught: org.springframework.dao.DataIntegrityViolationException: …
…
INFO  [feed-too-long-sku-122539] supplier-feed-file : Feed file too-long-sku.json from northfield: 3 item(s) routed
WARN  [#4 - Aggregator] [feed-too-long-sku-122539] FeedSummaries : Feed feed-too-long-sku-122539 of northfield is INCOMPLETE (closed by timeout): 2 of 3 item(s): 2 imported (1 created, 1 updated, 0 unchanged), 0 for review, 0 rejected; 1 item(s) never reported back
```

The failed item sent no outcome, so the group could not complete by size; ten seconds after the last outcome
the timeout closed it, and the summary says what nothing else did: one item short. (The numbers are those of
a database that has not seen the file; otherwise `1 updated, 1 unchanged` or similar.) Lab 4 decides what
happens to that item.

### Watch out

- **`summary == null` for the first outcome.** Forget it and the first outcome of every feed is a
  `NullPointerException` in the aggregator.
- **Steps after `.end()` of the aggregate run for every outcome**, not once per feed. The summary's steps
  belong inside.
- **The summary arrives a moment later**, on the aggregator's thread. A test or a script that asks for it
  right after the file was taken may find nothing yet: wait.
- **`completionSize(header(FEED_SIZE))` reads the size from the first outcome of a group.** The header is set
  in `supplier-feed` before the split, so every item's message carries it.
- **The groups are in memory.** Restart catalog-service in the middle of a feed and that feed has no summary.
- **`ignoreInvalidCorrelationKeys()`**: without it, an outcome without `feedId` (a test that sends one item
  straight to `direct:feed-item`) makes the aggregator throw `Invalid correlation key`.

### Challenge

Make a summary complete as soon as an item is rejected by the route, with a third rule,
`completionPredicate(…)`, and predict what the summary of `harbourline-autumn.xml` says then and which rule
`completedBy` names. Is that a sensible rule for this feed? Undo it. Then: what would
`discardOnCompletionTimeout()` do to the summary of `too-long-sku.json`, and who would want that?

### In the real world

Split and aggregate is how batch integrations give an answer about the batch: the bank statement whose lines
are booked one by one and then reconciled, the price file whose rows are applied and then reported, the
scatter-gather of quotes from several suppliers. The completion rules are where production differs from the
demo: which key is reliable, how long "too long" is for a missing part, what an incomplete batch triggers
(an alert, a retry, a person), and whether the open groups must survive a restart, which needs a persistent
aggregation repository and its clean-up.

## Lab 2 · The routing slip on the checkout flow (15 min)

### Problem

A shopper wants to know what an order would cost and whether it would be taken, before anything is
reserved. `POST /api/orders` is no answer: it reserves stock, writes an order and sends a message. The
preview needs the read-only steps of the checkout, and the UK store wants its daily order limit checked as
part of every preview, the other stores not. The starter has the steps as routes and the endpoint; asking it
now,

```
curl -s -H "Content-Type: application/json" -d '{"storeKey": "in", "lines": [{"sku": "KURTA-M", "quantity": 1}]}' http://localhost:8083/api/checkout/preview
```

answers with an error: `direct:checkout-preview` has no route yet, and order-service's log says
`No consumers available on endpoint: direct://checkout-preview`.

### Concept

A routing slip is a list of steps written onto the message before it starts; the message visits them in
order, each getting what the previous one returned. Camel's `routingSlip(expression)` evaluates the
expression once, a comma-separated list of endpoints. It fits the preview because the preview has no side
effect to undo; the real checkout, with its compensation and its transaction, stays as it is. Recap in
[Study notes §2 · The routing slip on the checkout flow](#2--the-routing-slip-on-the-checkout-flow).

### Steps

1. **`TODO(lab-2.1)` The itinerary.** In
   `order-service/src/main/java/com/shopcentral/order/checkout/infrastructure/PreviewItinerary.java`, replace
   the TODO comment and `return "";` with

   ```java
        return properties.stepsFor(preview.storeKey()).stream()
                .map(step -> CheckoutPreviewRoutes.STEP + step).collect(Collectors.joining(","));
   ```

   and add `import java.util.stream.Collectors;`. The steps come from `config-repo/order-service.yml`:

   ```yaml
       preview:
         steps: store,catalog,pricing
         store-steps:
           uk: store,catalog,limit,pricing
   ```

2. **`TODO(lab-2.2)` The slip.** In `CheckoutPreviewRoutes.java` beside it, section "Lab 2", replace the TODO
   comment with

   ```java
        from(SLIP)
                .routeId("checkout-preview")
                .setHeader("previewSlip", method(itinerary, "slipFor"))
                .log("Preview for store ${body.storeKey}: the slip is ${header.previewSlip}")
                .routingSlip(header("previewSlip"));
   ```

   Read the rest of the class: the five step routes below are one bean call each, and the Javadoc at the top
   says why the preview stands beside `CheckoutFlow` and not instead of it.

3. **Enable the test.** Delete `@Disabled("enable in Lab 2")` and its import in
   `order-service/src/test/java/com/shopcentral/order/checkout/CheckoutPreviewRoutingSlipTest.java`, and run
   it with the three tests of the real checkout, which must not have noticed anything:

   ```
   ./mvnw test -pl order-service -am -Dtest='CheckoutPreviewRoutingSlipTest,CheckoutAcrossFourServicesTest,GracefulDegradationTest,RetryTest' -Dsurefire.failIfNoSpecifiedTests=false
   ```

4. **Restart order-service** (the restart of [Before the session](#before-the-session), with `order-service`).

### Verify

**The tests:**

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 11.45 s -- in com.shopcentral.order.checkout.CheckoutPreviewRoutingSlipTest
[INFO] Tests run: 9, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.666 s -- in com.shopcentral.order.checkout.CheckoutAcrossFourServicesTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 2.464 s -- in com.shopcentral.order.resilience.RetryTest
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.523 s -- in com.shopcentral.order.resilience.GracefulDegradationTest
[INFO] BUILD SUCCESS
```

`aPreviewReservesNothingAndStoresNothing` checks that inventory-service was not called and no order row was
written; `whenAStepsServiceFailsTheAnswerIsAProblemDocument` that a failing pricing-service is a `502`, as in
the checkout.

**Three previews**, the first three requests of `order-service/http/checkout-preview.http`, or:

```
curl -s -H "Content-Type: application/json" -d '{"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}' http://localhost:8083/api/checkout/preview
```

```
{"storeKey":"in","email":"asha@example.com","items":[…],"currencyCode":"INR","lines":[{"sku":"KURTA-M","quantity":3,…},{"sku":"SPEAKER-BLK","quantity":1,…}],"total":{"currencyCode":"INR","centAmount":789412},"orderable":true,"steps":["store","catalog","pricing"],"notes":["Discounts of 160188 INR are in the total"]}
```

The UK store (`{"storeKey": "uk", "email": "meera@example.com", "lines": [{"sku": "BOOK-JAVA-PB", "quantity": 1}]}`):

```
{…,"currencyCode":"GBP",…,"total":{"currencyCode":"GBP","centAmount":999},"orderable":true,"steps":["store","catalog","limit","pricing"],"notes":["25 more order(s) today for meera@example.com"]}
```

An article that is not on sale (`{"storeKey": "in", "lines": [{"sku": "RAINCOAT-M", "quantity": 1}]}`):

```
{…,"lines":[],"total":null,"orderable":false,"steps":["store","catalog","pricing"],"notes":["'Rain Jacket, Size M' is not on sale"]}
```

The catalogue step already knew the answer; the slip went to pricing all the same, which had nothing left to
do. In `logs/order-service.log`, under each request's id:

```
INFO  [34d67362-…] checkout-preview : Preview for store in: the slip is direct:preview-store,direct:preview-catalog,direct:preview-pricing
INFO  [b9d6ea77-…] checkout-preview : Preview for store uk: the slip is direct:preview-store,direct:preview-catalog,direct:preview-limit,direct:preview-pricing
```

On Windows, send the bodies from the `.http` file or Postman, or in PowerShell:
`Invoke-RestMethod -Method Post -ContentType "application/json" -Uri http://localhost:8083/api/checkout/preview -Body '{"storeKey": "uk", "lines": [{"sku": "BOOK-JAVA-PB", "quantity": 1}]}'`.

### Watch out

- **The slip is read once.** A step that changes the header `previewSlip` changes nothing.
- **The separator is a comma.** A list with another separator needs `.uriDelimiter(…)`; join with `","`.
- **The steps do not throw for a business refusal**, so an unknown store is a `200` with
  `"orderable": false`, where `POST /api/orders` answers `404`. That is a decision of the preview, made so
  that the two routers can be compared; a real service would choose one contract.
- **`pricing` before `store`** in a slip answers `No price without a store`: the steps depend on their order,
  and the configuration can get it wrong. The step says so instead of failing.

### Challenge

Give the store `in` a slip of its own that checks the daily limit after pricing, by configuration only. What
must you run before order-service sees it, and why does `/actuator/refresh` not do? (Hint: the preview's
settings are a record, which a refresh cannot rebind; a restart reads them again.) Undo it before Ship it.

### In the real world

Routing slips are found where the steps of a process are chosen per customer, per product line or per
country, and the steps themselves are reusable services: document processing (scan, classify, extract,
archive), insurance claims, the checks of a payment. The slip is often written by a rules engine or read from
a table. Its limit is the one met here: it is a sequence, not a transaction, and anything that must be undone
needs a saga around it.

## Lab 3 · Dynamic routing (20 min)

### Problem

The slip of Lab 2 visits every step of its list, even after the catalogue has said "not on sale", and it
asks the daily order limit either always (UK) or never. The shop wants a preview that stops as soon as the
answer is known, and that checks the limit only for an order large enough to be worth the question, which is
known only after pricing.

### Concept

A dynamic router asks a bean for the next endpoint before the first step and again after every step, with the
message as the last step left it; it stops when the bean answers `null`. The decision can therefore depend
on what the trip found so far. The bean is a plain method, tested without Camel. Recap in
[Study notes §3 · Dynamic routing](#3--dynamic-routing).

### Steps

1. **`TODO(lab-3.1)` The navigator.** In `PreviewNavigator.java`, replace the TODO comment and
   `return null;` with

   ```java
        if (!preview.orderable()) {
            // Refused: say so once, and stop. No step after this could change the answer.
            return preview.went("refused") ? null : CheckoutPreviewRoutes.STEP + "refused";
        }
        if (!preview.went("store")) {
            return CheckoutPreviewRoutes.STEP + "store";
        }
        if (!preview.went("catalog")) {
            return CheckoutPreviewRoutes.STEP + "catalog";
        }
        if (!preview.went("pricing")) {
            return CheckoutPreviewRoutes.STEP + "pricing";
        }
        // Decided by the result of a step: only now is the total known.
        if (!preview.went("limit") && preview.email() != null && preview.total() != null
                && preview.total().centAmount() > properties.limitAbove()) {
            return CheckoutPreviewRoutes.STEP + "limit";
        }
        return null;
   ```

   Its memory is the preview's own list of `steps`: every step adds itself (`preview.after("store")`), so
   `went("store")` is true once the store step has run. `limitAbove` is `500000` minor units (5,000.00) in
   the configuration repository.

2. **`TODO(lab-3.2)` The router.** In `CheckoutPreviewRoutes.java`, section "Lab 3", replace the TODO comment
   with

   ```java
        from(ADAPTIVE)
                .routeId("checkout-preview-adaptive")
                .dynamicRouter(method(navigator, "next"))
                .log("Adaptive preview for store ${body.storeKey} went ${body.steps}");
   ```

3. **Enable the test.** Delete `@Disabled("enable in Lab 3")` and its import in
   `CheckoutPreviewDynamicRouterTest.java`.

   ```
   ./mvnw test -pl order-service -am -Dtest='CheckoutPreviewDynamicRouterTest' -Dsurefire.failIfNoSpecifiedTests=false
   ```

4. **Restart order-service.** Then send the four requests of Lab 3 at the end of
   `order-service/http/checkout-preview.http`.

### Verify

**The test:**

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 12.88 s -- in com.shopcentral.order.checkout.CheckoutPreviewDynamicRouterTest
[INFO] BUILD SUCCESS
```

`theNavigatorAnswersWithTheNextEndpointUntilThereIsNone` calls `next` as a plain method, with no Camel at all;
`theLimitStepRefusesAShopperWhoHasNoOrderLeftToday` places orders until the limit is reached and gets
`store, catalog, pricing, limit, refused`.

**The same bodies on the other path**, `POST http://localhost:8083/api/checkout/preview/adaptive`, the end of
each answer:

| Body | `steps` and `notes` |
|---|---|
| store `in`, `asha@example.com`, 3 × `KURTA-M` and 1 × `SPEAKER-BLK` (7,894.12) | `"orderable":true,"steps":["store","catalog","pricing","limit"],"notes":["Discounts of 160188 INR are in the total","25 more order(s) today for asha@example.com"]` |
| store `in`, `asha@example.com`, 1 × `KURTA-M` | `"orderable":true,"steps":["store","catalog","pricing"],"notes":[]` |
| store `in`, 1 × `RAINCOAT-M` | `"orderable":false,"steps":["store","catalog","refused"],"notes":["'Rain Jacket, Size M' is not on sale"]` |
| store `atlantis` | `"orderable":false,"steps":["store","refused"],"notes":["Store 'atlantis' is not known"]` |

and in `logs/order-service.log`:

```
INFO  [37cc61e5-…] checkout-preview-adaptive : Adaptive preview for store in went store,catalog,pricing,limit
INFO  [22c879d1-…] checkout-preview-adaptive : Adaptive preview for store in went store,catalog,pricing
INFO  [7dcc42d3-…] checkout-preview-adaptive : Adaptive preview for store in went store,catalog,refused
INFO  [f8e07dc8-…] checkout-preview-adaptive : Adaptive preview for store atlantis went store,refused
```

Put the third line next to Lab 2's answer for the same body: the slip went `store, catalog, pricing`, the
router `store, catalog, refused`. The first: the limit was asked because of what pricing answered. (The
number of orders left depends on how many orders that address placed in the last 24 hours.)

### Watch out

- **`null` is the only way out.** A navigator whose step does not record itself (`after(...)`) answers the
  same endpoint again and again: the request hangs on a thread of order-service. Test the stop condition
  first; the test's plain-method case does.
- **`refused` is visited once**: the first branch returns it only if the preview has not been there.
- **The router's bean is called with the body**: `next(CheckoutPreview)` binds it by type. A second parameter
  would need an annotation, as this morning's `FeedItemRules`.
- **Restart order-service after both labs**: the running JAR is the starter's, without the two routes, until
  you do.

### Challenge

Make the adaptive preview skip pricing for an order that has no e-mail address and only one line, and
predict the answer for `{"storeKey": "in", "lines": [{"sku": "KURTA-M", "quantity": 1}]}` before you try. Then
answer: which of the two previews would you expose to shoppers, and which would you use in an operations tool
that must show every check? Undo the change.

### In the real world

Dynamic routing is the shape of workflows whose next step depends on the last result: an approval that goes
to a manager only above an amount, a document that is translated only if it is not in the target language, a
retry that goes to a second provider after the first refused. In production the decision function is the
thing that must be tested and versioned, and a guard against loops (a maximum number of steps) is cheap
insurance. When a workflow grows long-running, with waits of hours and human steps, it moves out of a router
into a workflow engine.

## Lab 4 · Best practices: dynamic configuration, stand-alone Camel or inside Spring Boot, logging and error handling (20 min)

### Problem

Four things a route needs before it meets production, all visible in what you have:

- `too-long-sku.json` produced an `ERROR` with a stack trace and lost an item silently (Lab 1): no second try,
  nowhere to find the item afterwards. `broken.json` costs a whole stack trace for a known problem.
- On Day 7 an order-placed message that the receiver could not use was logged and then gone: the consumer had
  taken it from the queue.
- Holding the feed while the catalogue is repaired means stopping catalog-service, and its API with it.
- A supplier that wants to deliver feeds from its own machine cannot run catalog-service there.

**This lab holds four things in 20 minutes. Build the feed's error handler and stop and start a route (steps
1 to 4, about ten minutes); then read and run the rest (steps 5 to 7).**

### Concept

A dead-letter channel redelivers a failed step with back-off and then puts the original message where a
person can find it; `onException` treats chosen exceptions differently (no retry, one line, `handled(false)`
so the file still fails). Routes take their settings from placeholders resolved at start-up and can be
stopped and started through Actuator. The same DSL runs stand-alone on Camel Main. `camel-mdc` puts the
request id on every thread's lines, and `log-mask` hides secrets. Recap in
[Study notes §4 · Best practices: dynamic configuration, stand-alone Camel or inside Spring Boot, logging and error handling](#4--best-practices-dynamic-configuration-stand-alone-camel-or-inside-spring-boot-logging-and-error-handling).

### Steps

1. **`TODO(lab-4.1)` The error handler of the feed's routes.** In `SupplierFeedRoutes.java`, at the top of
   `configure()`, replace the comment `TODO(lab-4.1)` with

   ```java
        errorHandler(deadLetterChannel("direct:feed-dead-letter")
                // How often and how patiently: from FeedProperties, so from the configuration repository.
                .maximumRedeliveries(properties.redeliveries())
                .redeliveryDelay(properties.redeliveryDelay().toMillis())
                .useExponentialBackOff().backOffMultiplier(2)
                .retryAttemptedLogLevel(LoggingLevel.WARN)
                // The dead-letter route gets the message as it came into the failing route (the item), not as
                // the failing step left it; and it writes the log line itself, without a stack trace.
                .useOriginalMessage()
                .logExhausted(false));
   ```

   It applies to every route of the class. The settings are `shopcentral.feed.redeliveries: 2` and
   `redelivery-delay: 500ms` in `config-repo/catalog-service.yml`; the builder wants numbers, which is why
   they come through `FeedProperties` and not as `{{…}}`. `direct:feed-dead-letter` is the ready-made route
   just below: one `DEAD LETTER` line in `feed-audit`, and the item as a JSON file in `feeds/dead-letter/`.

2. **`TODO(lab-4.2)` What is not worth a second try.** Directly below, replace the comment `TODO(lab-4.2)`:

   ```java
        onException(JsonProcessingException.class, UnreadableFeedException.class)
                .maximumRedeliveries(0)
                .handled(false)
                .logExhausted(false)
                .logRetryAttempted(false)
                // Jackson's messages go on for several lines; the first says what is wrong.
                .setHeader("reason", method(SupplierFeedRoutes.class, "firstLine"))
                .log(LoggingLevel.WARN, "Feed file ${file:name} cannot be used (${header.reason}): it is put "
                        + "aside in the error folder");
   ```

   `UnreadableFeedException` is what the file route's two choices throw since this session (no data format,
   no supplier). `handled(false)` leaves the exchange failed: that is what moves the file to `feeds/error/`.

3. **Enable the tests of the lab.** Delete every `@Disabled("enable in Lab 4")` (and the `Disabled` import
   where none is left): on the classes `ErrorHandlingTest` and `BestPracticesTest`, on two methods of
   `ChoiceAndSimpleTest` and one of `FeedFileRouteTest` in catalog-service, on `DeadLettersTest` in
   notification-service and on `FeedAgentTest` in feed-agent.

   ```
   ./mvnw test -pl catalog-service,notification-service,feed-agent -am -Dtest='ErrorHandlingTest,BestPracticesTest,ChoiceAndSimpleTest,FeedFileRouteTest,DeadLettersTest,FeedAgentTest' -Dsurefire.failIfNoSpecifiedTests=false
   ```

   Then restart catalog-service.

4. **Stop and start a route at runtime.** Stop the file route, copy a feed in, look, start it again:

   ```
   curl -i -X POST -H "Content-Type: application/json" http://localhost:8081/actuator/camelroutes/supplier-feed-file/stop
   curl http://localhost:8081/actuator/camelroutes
   cp feeds/northfield.json feeds/inbox/                  (Windows: copy feeds\northfield.json feeds\inbox\)
   curl -i http://localhost:8081/actuator/health
   curl -i -X POST -H "Content-Type: application/json" http://localhost:8081/actuator/camelroutes/supplier-feed-file/start
   ```

   (The same requests are in `catalog-service/http/camel.http`.) What makes this possible is two lines in
   `config-repo/catalog-service.yml`, `management.endpoint.camelroutes.read-only: false`; read their comment.

5. **Read and run: the receiver's dead letters.** Open
   `notification-service/…/confirmation/infrastructure/ActiveMqOrderPlacedRoute.java`: the same pair as yours,
   an error handler with a dead-letter **queue** and an `onException` for messages that cannot be used, which
   go there at once (`handled(true)`: the message is dealt with). `OrderPlacedDeadLetters.explain` puts the
   reason into the message property `deadLetterReason`. This is the fix for the message Day 7 lost. Send the
   unusable sample and read the dead-letter queue through the broker's REST API:

   ```
   curl -u admin:admin -H "Content-Type: text/plain" -d @messages/not-an-order.json "http://localhost:8161/api/message/shopcentral.orders.placed?type=queue"
   curl -i -u admin:admin "http://localhost:8161/api/message/shopcentral.orders.placed.dead?type=queue&oneShot=true&readTimeout=2000"
   ```

   (PowerShell: `curl.exe`, with `"@messages/not-an-order.json"` in quotes.) The second request *takes* the
   message from the queue; to look without taking, use the console, *Queues*, `shopcentral.orders.placed.dead`.
   Then stop the receiver route as you stopped the file route
   (`…:8087/actuator/camelroutes/order-placed-from-activemq/stop`), place an order (any order request of
   `order-service/http/checkout.http`; ours below was for `ravi@example.com` with the request id `d8s2-wait-1`,
   so your number, e-mail, total and request id differ), look for its confirmation (`GET :8087/api/notifications/confirmations/<order number>`,
   `404`), start the route, and look again.

6. **Read and run: Camel stand-alone.** Open `feed-agent/`: `FeedAgent.java` (the whole application is
   `new Main(FeedAgent.class).run(args)`; its Javadoc is the comparison with catalog-service as a table),
   `FeedDeliveryRoute.java` (a file route like Day 7's, ending in `toD` to the catalogue's API),
   `src/main/resources/application.properties`, and the POM (every component a dependency of its own, the
   libraries copied to `target/lib`). In a terminal of its own, in the project folder:

   ```
   ./feed-agent.sh                                     (Windows: .\feed-agent.cmd)
   ```

   and in another, `cp feeds/northfield.json feeds/agent/outbox/` (Windows:
   `copy feeds\northfield.json feeds\agent\outbox\`). Ctrl+C stops the agent. By hand:
   `java -Xmx64m -jar feed-agent/target/feed-agent.jar` from the project folder, after
   `./mvnw -q package -DskipTests -pl feed-agent`.

7. **Read: logging.** In `config-repo/application.yml`, the block `camel.mdc` and `camel.main.log-mask`, and in
   catalog-service's `FeedFileRequestId` what is left of Day 7's MDC code: it sets a header, and `camel-mdc`
   does the rest. `BestPracticesTest.camelMasksSecretsInWhatItLogs` and
   `theRequestIdIsOnTheLinesOfPooledThreadsToo` are the proof. order-service has no `camel-mdc` on purpose:
   its routes run on the request's own thread, where the request filter owns the logging context.

### Verify

**The tests:**

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 18.44 s -- in com.shopcentral.catalog.camel.FeedFileRouteTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 5.950 s -- in com.shopcentral.catalog.camel.ChoiceAndSimpleTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 5.038 s -- in com.shopcentral.catalog.camel.BestPracticesTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 5.811 s -- in com.shopcentral.catalog.camel.ErrorHandlingTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 10.96 s -- in com.shopcentral.notification.messaging.DeadLettersTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 4.707 s -- in com.shopcentral.feedagent.FeedAgentTest
[INFO] BUILD SUCCESS
```

**The item that cannot be stored**, after the restart: `cp feeds/too-long-sku.json feeds/inbox/`.

```
INFO  [feed-too-long-sku-122237] supplier-feed-import : Item CAPE-M of northfield imported: 1 created, 0 updated, 0 unchanged, 0 rejected
WARN  [feed-too-long-sku-122237] org.hibernate.orm.jdbc.error : Data truncation: Data too long for column 'sku' at row 1
WARN  [feed-too-long-sku-122237] o.a.c.p.errorhandler.DeadLetterChannel : Failed delivery for (MessageId: …) at supplier-feed-import. On delivery attempt: 0 caught: org.springframework.dao.DataIntegrityViolationException: could not execute statement …
WARN  [feed-too-long-sku-122237] o.a.c.p.errorhandler.DeadLetterChannel : Failed delivery for (MessageId: …) at supplier-feed-import. On delivery attempt: 1 caught: …
WARN  [feed-too-long-sku-122237] o.a.c.p.errorhandler.DeadLetterChannel : Failed delivery for (MessageId: …) at supplier-feed-import. On delivery attempt: 2 caught: …
ERROR [feed-too-long-sku-122237] feed-audit : DEAD LETTER northfield CAPE-L-THIS-SKU-IS-LONGER-THAN-THE-SIXTY-FOUR-CHARACTERS-THE-CATALOGUE-HAS-ROOM-FOR: every attempt failed (could not execute statement [Data truncation: Data too long for column 'sku' at row 1] …); the item is in the dead-letter folder
INFO  [feed-too-long-sku-122237] feed-audit : ACCEPTED northfield CAPE-L-THIS-SKU-IS-…: product 'rain-cape', category 'men'
INFO  [feed-too-long-sku-122237] supplier-feed-import : Item CAPE-XL of northfield imported: 0 created, 1 updated, 0 unchanged, 0 rejected
INFO  [feed-too-long-sku-122237] supplier-feed-file : Feed file too-long-sku.json from northfield: 3 item(s) routed
WARN  [#4 - Aggregator] [feed-too-long-sku-122237] FeedSummaries : Feed feed-too-long-sku-122237 of northfield is INCOMPLETE (closed by timeout): 2 of 3 item(s): 2 imported (1 created, 1 updated, 0 unchanged), 0 for review, 0 rejected; 1 item(s) never reported back
```

The first attempt and two redeliveries, half a second and one second apart; then the item, as it entered the
route, in `feeds/dead-letter/northfield-CAPE-L-THIS-SKU-IS-LONGER-THAN-THE-SIXTY-FOUR-CHARACTERS-THE-CATALOGUE-HAS-ROOM-FOR.json`;
the feed went on, the file is in `feeds/done/`, `GET /api/products/rain-cape` has `CAPE-M` and `CAPE-XL`, and
the summary is the one from Lab 1, now with a place where the missing item can be found. No stack trace.

**The unreadable file**, `cp feeds/broken.json feeds/inbox/`: one line, and the file in `feeds/error/`.

```
WARN  [feed-broken-122258] supplier-feed-file : Feed file broken.json cannot be used (Unexpected end-of-input: expected close marker for Object (start marker at [Source: REDACTED (`StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION` disabled); line: 4, column: 5])): it is put aside in the error folder
```

**A route stopped and started**, step 4's requests in order:

```
HTTP/1.1 204
[…{"id":"supplier-feed-file",…,"status":"Stopped"},…]          the other routes "Started"
                                                                northfield.json stays in feeds/inbox/
HTTP/1.1 503
{"components":{"camelHealth":{"details":{…,"route:supplier-feed-file":"DOWN",…
HTTP/1.1 204
```

Within a second of the start the file is taken, under its own request id:

```
INFO  [feed-northfield-122316] supplier-feed-file : Feed file northfield.json from northfield: 5 item(s) routed
INFO  [#4 - Aggregator] [feed-northfield-122316] FeedSummaries : Feed feed-northfield-122316 of northfield is complete (by size): 5 of 5 item(s): 4 imported (1 created, 2 updated, 1 unchanged), 0 for review, 1 rejected
```

and `/actuator/health` is `200` again. The same `stop` without the `Content-Type` header answers `415`.

**The dead-letter queue.** The first request answers `200`; notification-service logs one line:

```
WARN  [] order-confirmations : An order-placed message could not be handled and goes to the dead letters: Not a usable order-placed message: orderNumber, storeKey, an e-mail address, total and placedAt are required
```

and the broker's REST API hands the message back from `shopcentral.orders.placed.dead`, as it was sent, with
its reason:

```
HTTP/1.1 200 OK
Content-Type: text/plain;charset=iso-8859-1
destination: queue://shopcentral.orders.placed.dead
id: ID:…
deadLetterReason: Not a usable order-placed message: orderNumber, storeKey, an e-mail address, total and placedAt are required

{"orderNumber": "", "storeKey": "in", "email": "nobody", "total": {"currencyCode": "INR", "centAmount": 1}, "placedAt": "2026-12-09T09:30:00Z"}
```

**The receiver stopped with an order waiting:** stop `204`; the order `SC-1001` is placed (`201`); its
confirmation is `404` while the route is stopped, and the message waits in the queue (see the console,
*Queues*, `shopcentral.orders.placed`); start `204`, and a moment later

```
INFO  [d8s2-wait-1] order-placed-from-activemq : Message ID:… taken from the queue shopcentral.orders.placed
INFO  [d8s2-wait-1] order-confirmations : Confirmation of SC-1001 sent to ravi@example.com: 149900 INR to pay (ShopCentral India)
```

under the request id the order was placed with (`X-Request-Id: d8s2-wait-1` here), and
`GET :8087/api/notifications/confirmations/SC-1001` answers with `"requestId":"d8s2-wait-1"`.

**The stand-alone agent**, in its own terminal:

```
feed-agent: watching feeds/agent/outbox, delivering to http://localhost:8081. Ctrl+C stops it.
12:23:49.389 INFO  [feed-agent] o.a.c.i.e.AbstractCamelContext : Routes startup (total:1)
12:23:49.391 INFO  [feed-agent] o.a.c.i.e.AbstractCamelContext :     Started feed-delivery (file://feeds/agent/outbox)
12:23:49.392 INFO  [feed-agent] o.a.c.i.e.AbstractCamelContext : Apache Camel 4.23.0 (feed-agent) started in 70ms (build:0ms init:0ms start:70ms boot:188ms)
12:23:53.922 INFO  [feed-agent] feed-delivery                : Feed file northfield.json found (784 bytes)
12:23:54.245 INFO  [feed-agent] feed-delivery                : 5 item(s) of northfield delivered under agent-northfield-122353; the catalogue's report: {"supplier":"northfield","received":5,"created":0,"updated":0,"unchanged":4,"rejected":["Item 5: category 'garden' does not exist"]}
```

The file is in `feeds/agent/sent/`; in `logs/catalog-service.log`:

```
INFO  [agent-northfield-122353] c.s.c.f.a.SupplierFeedImporter : Supplier feed from northfield: 5 received, 0 created, 0 updated, 4 unchanged, 1 rejected
INFO  [agent-northfield-122353] http.requests : POST /api/supplier-feeds/northfield -> 200 (112 ms)
```

A feed delivered this way goes through the HTTP API, which calls the importer directly: no agreements, no
review, no summary (the garden chair is rejected by the importer's own rule). The agent's JVM had 92 MB
resident with `-Xmx64m`.

### Watch out

- **`POST /actuator/camelroutes/{id}/stop` needs `Content-Type: application/json`**, even with no body;
  without it the answer is `415`.
- **A stopped route turns `/actuator/health` to `503`**, in whichever service it lives (catalog-service for the
  feed, notification-service for the receiver). `./run.sh` waits on that endpoint: start the route
  again before you restart anything with the script, or the script reports the service as not up.
- **`{{…}}` is resolved when the route is built.** Change `summary-timeout` or `redeliveries` in the
  configuration repository and `POST /actuator/refresh`: the running route keeps the old value until a
  restart. **After changing `config-repo/`, run `./config-repo.sh --reset`** (Windows:
  `.\config-repo.cmd --reset`), or the config server still serves the old file.
- **`maximumRedeliveries` and `redeliveryDelay` take numbers**, not `"{{…}}"` strings: a compile error.
- **`useOriginalMessage()` also brings back the original headers**, so a header set inside the failing route
  (a counter, a reason) is not there in the dead-letter route.
- **`retryAttemptedLogLevel(WARN)` logs the first failure too** ("On delivery attempt: 0"); that is why the
  `onException` has `logRetryAttempted(false)`.
- **`handled(true)` on the file route's `onException`** would move an unreadable file to `feeds/done/`, as if
  it had been imported.
- **Redelivery repeats one step.** The importer's call is safe to repeat (it is idempotent per SKU); a step
  that charged a card would not be.
- **The agent and the service watch two different folders**: `feeds/agent/outbox` and `feeds/inbox`. The
  agent has no health endpoint and no pid file; `stop.sh` does not know it: Ctrl+C.
- **`log-mask` knows passwords, not personal data**: the e-mail addresses in the log lines above are not
  masked.

### Challenge

Make catalog-service's `feed-audit` lines quieter at runtime, without a restart, through
`/actuator/loggers/feed-audit` (`{"configuredLevel":"WARN"}`), and say which lines of `too-long-sku.json`
remain. Then: which exception in the receiver route would you add to its `onException` so that it is not
retried, and which would you deliberately leave to the redelivery? Put the logger back to `INFO`.

### In the real world

The order of this lab is the order of a production review: what happens when a message cannot be handled,
where it goes, who looks at it and how it is replayed; which settings live outside the code, and which of
them need a restart; how one flow is paused without stopping a service; what the log tells an on-call
engineer at three in the morning, with which id, and what it must not tell anybody. Dead-letter queues
without an owner become graveyards; give each one an alert on its size and a replay procedure.

## Lab 5 · Testing a route (15 min)

### Problem

Every route test of the two days so far started the whole service, MySQL in a container and real folders:
tens of seconds per class, and some things are hard to make happen at all. How do you test that a step
which fails twice is retried and the item is imported after all, without a database that fails on demand?

### Concept

Camel's test support for Spring Boot (`camel-test-spring-junit6`) runs the real routes in a small Spring
context: `@MockEndpoints` puts recording mocks in front of the endpoints, `@UseAdviceWith` and
`AdviceWith.adviceWith` change a route for one test, `replaceFromWith` feeds it without a file, and
`weaveById` replaces one step. Recap in [Study notes §5 · Testing a route](#5--testing-a-route).

### Steps

1. **`TODO(lab-5.1)` An id for the step.** In `SupplierFeedRoutes.java`, route `supplier-feed-import`,
   replace the comment and the line below it with

   ```java
                    .bean(importer, "importFeed(${body.supplier}, ${body.items})").id("call-importer")
   ```

2. **Read the test class.** Open
   `catalog-service/src/test/java/com/shopcentral/catalog/camel/FeedRoutesWithMocksTest.java`: the
   annotations at the top, the configuration `FeedRoutesOnly` (the feed's routes, the importer, in-memory
   repositories, nothing else of the application), the mocks injected with `@EndpointInject`, and the third
   test, which is complete. Delete `@Disabled("enable in Lab 5")` and its import.

3. **`TODO(lab-5.2)` The mocks say where every item went.** Fill the first test,
   `theFileRouteIsFedByTheTestAndTheMocksSayWhereEveryItemWent`:

   ```java
        AdviceWith.adviceWith(camel, SupplierFeedRoutes.FILE_ROUTE_ID,
                route -> route.replaceFromWith("direct:a-feed-file"));
        camel.start();
        accepted.expectedMessageCount(3);
        review.expectedMessageCount(1);
        rejected.expectedMessageCount(1);
        audit.expectedBodiesReceived(
                new SupplierFeedItem("enamel-kettle", "Enamel Kettle", "Harbourline", "kitchen", "KETTLE-RED", "Red"),
                new SupplierFeedItem("enamel-kettle", "Enamel Kettle", "Harbourline", "kitchen", "KETTLE-BLUE", "Blue"),
                new SupplierFeedItem("lighthouse-guide", "A Guide to Lighthouses", "Harbourline Press", "books",
                        "BOOK-LIGHT-HB", "Hardback"));
        deadLetter.expectedMessageCount(0);

        template.sendBodyAndHeader("direct:a-feed-file",
                java.nio.file.Files.readString(java.nio.file.Path.of("../feeds/harbourline-autumn.xml")),
                Exchange.FILE_NAME, "harbourline-autumn.xml");

        MockEndpoint.assertIsSatisfied(camel);
        assertThat(review.getExchanges().get(0).getMessage().getBody(SupplierFeedItem.class).sku())
                .isEqualTo("RADIO-DAB");
        assertThat(rejected.getExchanges().get(0).getMessage().getHeader("supplier")).isEqualTo("harbourline");
   ```

   The header `CamelFileName` is all the file route reads of a file (`${file:ext}` comes from it).

4. **`TODO(lab-5.3)` A step that fails twice.** Fill the second test,
   `aStepThatFailsTwiceIsRedeliveredAndTheItemIsImportedAfterAll`:

   ```java
        AtomicInteger attempts = new AtomicInteger();
        AdviceWith.adviceWith(camel, "supplier-feed-import", route -> route.weaveById("call-importer").replace()
                .process(exchange -> {
                    if (attempts.incrementAndGet() <= 2) {
                        throw new IllegalStateException("The database is busy (attempt " + attempts.get() + ")");
                    }
                    exchange.getMessage().setBody(new FeedReport("northfield", 1, 1, 0, 0, List.of()));
                }));
        camel.start();
        deadLetter.expectedMessageCount(0);

        template.sendBodyAndHeader(SupplierFeedRoutes.FEED, new SupplierFeed("northfield", List.of(
                new SupplierFeedItem("wool-jumper", "Wool Jumper", "Northfield", "men", "JUMPER-M", "Size M"))),
                "requestId", "flaky-1");

        MockEndpoint.assertIsSatisfied(camel);
        assertThat(attempts).hasValue(3);
        org.awaitility.Awaitility.await().untilAsserted(() -> assertThat(summaries.latest())
                .anyMatch(summary -> summary.feedId().equals("flaky-1") && summary.created() == 1
                        && "size".equals(summary.completedBy())));
   ```

   The error handler of Lab 4 does the work: the first attempt and two redeliveries (the test sets them to
   10 ms). The summary completes by size, because the third attempt reported back.

5. **Run it**, without Docker running for it:

   ```
   ./mvnw verify -pl shopcentral-starter,shopcentral-testing,catalog-service -Dtest=FeedRoutesWithMocksTest -Dsurefire.failIfNoSpecifiedTests=false
   ```

   PowerShell: `.\mvnw.cmd verify -pl shopcentral-starter,shopcentral-testing,catalog-service "-Dtest=FeedRoutesWithMocksTest" "-Dsurefire.failIfNoSpecifiedTests=false"`.

### Verify

```
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.358 s -- in com.shopcentral.catalog.camel.FeedRoutesWithMocksTest
[INFO] BUILD SUCCESS
```

and, in the output, a Spring context that starts in half a second, with the routes of the feed only:

```
INFO … c.s.c.camel.FeedRoutesWithMocksTest : Started FeedRoutesWithMocksTest in 0.482 seconds …
INFO … o.a.c.impl.engine.AbstractCamelContext : Routes startup (total:10)
```

Three tests in three seconds, against the eighteen of `FeedFileRouteTest`. Make the first one fail once on
purpose (`review.expectedMessageCount(2)`) and read the message: the mock says what it expected and what it
received. Put it back.

### Watch out

- **`camel.start()` after the advice.** With `@UseAdviceWith` Spring does not start the context; a test that
  forgets waits for messages that are never consumed and fails after the mocks' ten seconds.
- **`weaveById` finds nothing without the id** of step 1, and the advice fails with a message that says no
  output matches `call-importer`.
- **The relative path `../feeds/…`**: Maven runs the tests in the module's folder, so the sample is one folder
  up. From an IDE whose working directory is the project folder, the path differs.
- **`@DirtiesContext` after every method**: each test advises the routes differently, so each gets a fresh
  context. Without it the second test advises an already started context.
- **`camel.mdc.enabled=false`** in the test's properties: the small context has no MDC set-up of the
  application's; the request id is not what this test is about.

### Challenge

Write a fourth test with `NotifyBuilder` instead of mocks: send `northfield.json`'s feed to
`SupplierFeedRoutes.FEED`, wait until the route `supplier-feed-summary` has done one exchange
(`fromRoute(…).whenDone(1)`), and assert the summary. Which is clearer to read when it fails, the mock's
message or `NotifyBuilder`'s `false`?

### In the real world

Teams that test routes only end to end stop testing their error paths, because the failures are too hard to
produce. Advice and mocks make them cheap: a timeout, a duplicate, a poison message, a redelivery, each a
test of a second. The end-to-end tests stay, fewer of them, for what only the real infrastructure can prove.
Ids on the steps that matter are part of writing a testable route, like names on the routes.

## Ship it

1. **Everything as it should be left.** Nothing of a Challenge is left in the code or in `config-repo/`; the
   file route and the receiver route are `Started`; no feed-audit logger level changed. If in doubt:
   `./config-repo.sh --reset` (Windows: `.\config-repo.cmd --reset`) and a restart.

2. **The whole build from scratch**, with nothing skipped. On Windows stop the system first:

   ```
   ./mvnw clean verify                              (Windows: .\mvnw.cmd clean verify)
   ```

   ```
   [INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 159, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 113, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 63, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   [INFO] Total time:  02:53 min
   ```

3. **No leftovers.** Search the project for `TODO(lab-` and for `@Disabled`: none should be found.

4. **The system, as the checkpoint wants it.** On a 16 GB machine everything:

   ```
   ./stop.sh                                                   (Windows: .\stop.cmd)
   ./run.sh --build                                            (Windows: .\run.cmd --build)
   ```

   On 8 GB, the light start of [Before the session](#before-the-session) with `--build`.

5. **The acceptance criteria.** Walk the seven of the [feature brief](#feature-brief) with your neighbour as
   reviewer. For criterion 4, the neighbour picks a body and you predict both answers before sending them.

6. **The documents.** `docs/camel.md` describes every route of the two days, the practices they follow and
   where each topic is covered; correct what does not match what you built. `feeds/README.md` and
   `messages/README.md` say what each sample does.

7. **Commit**, if you work in Git: one commit per lab.

## Wrap-up: what you can now do

- Reassemble split messages with an aggregator: choose the correlation key, write an aggregation strategy
  that handles the first message, and combine completion rules so that a group is closed whether or not
  every part arrives, and say what happens to an incomplete group and to open groups on a restart.
- Route a message through a list of steps fixed before it starts (a routing slip), or decided after every
  step (a dynamic router), and say which fits a flow and why a transaction with compensations fits neither.
- Keep a route's settings outside the code, know when a placeholder is read, and stop and start a route in a
  running service.
- Decide between Camel inside Spring Boot and Camel stand-alone on Camel Main, and run both.
- Give a route an error handler that retries what may get better, puts aside what will not, keeps the
  original message for a person, and logs one line instead of a stack trace; choose `handled`, `continued`
  or neither.
- Keep the request id on every log line whatever thread writes it, and keep secrets out of the log.
- Test a route in a second with mock endpoints and advice, and wait for a real one with `NotifyBuilder`.

Three questions to take home: Which of your batch integrations can say, per batch, what became of every
element? Where do the messages go today that one of your consumers cannot handle, and who looks at them? And
which of your integration tests would you dare to make fail on purpose?

**The course's closing checkpoint, 13:45.** The whole system, built over eight days, on every machine:

| Check | Expected |
|---|---|
| `./mvnw verify` (already run in Ship it) | 458 tests, `Skipped: 0` in every module, `BUILD SUCCESS` |
| `docker compose ps` | `sbmc-mysql-1` and `sbmc-activemq-1` `(healthy)`; with the full start also Redis and Kafka |
| `http://localhost:8761/` | the services registered: five with the light start, six with the gateway |
| A feed with its summary: `cp feeds/harbourline-autumn.xml feeds/inbox/`, then `curl http://localhost:8081/api/supplier-feeds/summaries` | the newest entry `"supplier":"harbourline","expected":5,"received":5,…,"completedBy":"size"` |
| An order across the broker: `./trace.sh` (Windows: `.\trace.cmd`) with the full start; with the light start the first request of `order-service/http/checkout.http` | `201`; nineteen lines in six logs; the last result set a row of `notification.order_confirmations` with the request id of the first line (light start: `GET :8087/api/notifications/confirmations/<order number>` with that request id) |
| One route stopped and started: `POST …:8081/actuator/camelroutes/supplier-feed-file/stop`, a feed copied in, `…/start` | `204`, the file waits, `204`, the file is taken and summarised |
| `./feed-agent.sh` (Windows: `.\feed-agent.cmd`) and a file in `feeds/agent/outbox/` | `… item(s) of northfield delivered under agent-northfield-…` |

The trace of the checkpoint, measured with the full start: `api-gateway: 2 line(s)`, `order-service: 7`,
`catalog-service: 4`, `inventory-service: 2`, `pricing-service: 1`, `notification-service: 3`, and the
confirmation's row:

```
| order_number | email            | total  | store_name        | sent_at                    | request_id   |
| SC-1002      | asha@example.com | 789412 | ShopCentral India | 2026-11-30 12:24:28.498559 | trace-122428 |
```

**A short retrospective, ten minutes, in the room.** Each person writes three lines and reads one out:
*one thing from these eight days I will use next week*; *one thing I would do differently in my own system
now*; *one question I still have*. The trainer collects the questions; the ones without an answer today are
the reading list below.

Then stop the system with `./stop.sh` or `.\stop.cmd`, and the containers with `docker compose down` (add
`-v` only if you want the data gone).

## Next session: where to go from here

There is no next session: this was the last. The system you built is a complete, small, honest microservice
system with an integration layer, and it leaves out on purpose what a production system adds next. Where to
go from here, roughly in the order a team meets them:

- **Security.** Nothing here authenticates anybody. Spring Security with OAuth 2.0 and OpenID Connect at the
  gateway (a token checked once at the edge, relayed to the services), service-to-service credentials, and
  the Actuator endpoints that stop routes closed to everybody else.
- **Observability with Micrometer and OpenTelemetry.** The request id of Day 6 is the poor man's trace.
  Micrometer Tracing with an OpenTelemetry exporter gives spans across HTTP, ActiveMQ and Kafka (Camel has
  `camel-observation` and `camel-opentelemetry`), and Micrometer's metrics (route throughput, dead-letter
  counts, the aggregator's open groups) feed dashboards and alerts.
- **Containers and Kubernetes.** Every service as an image (Spring Boot's `build-image`, Jib), the
  configuration server and the registry partly replaced by Kubernetes' ConfigMaps and Services, readiness
  probes that already understand a stopped Camel route, and the Camel K or Camel Quarkus way of running
  routes.
- **The outbox pattern and sagas.** Day 6 left a gap between an order's commit and its event; a
  transactional outbox (an events table written in the same transaction, relayed to the broker, for example
  with Debezium) closes it. Flows that span services and must be undone, the checkout among them, become
  sagas: orchestrated or choreographed, with compensations as first-class steps.
- **Spring Integration.** Spring's own implementation of the same patterns, closer to Spring's programming
  model (message channels as beans, the Java DSL `IntegrationFlow`). Reading one of today's routes rewritten
  in it is a good exercise in what is the pattern and what is the framework.

The reference for the patterns stays the book, *Enterprise Integration Patterns* (Hohpe and Woolf), and its
site; for Camel, its documentation of each EIP, which has the options this course did not need.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `RefreshFromGitTest` fails in `clean verify` with an empty list of keys | `CONFIG_PORT` is set in that terminal. Unset it for the build (`unset CONFIG_PORT`; PowerShell `Remove-Item Env:CONFIG_PORT`); set port variables only in the terminal that runs the system. |
| No summary line for a feed, ever | The route `supplier-feed-summary` is missing (Lab 1, step 2), or the running JAR is older: restart catalog-service. |
| Every summary is `INCOMPLETE (closed by timeout)` with `0 of N` or fewer outcomes than items | A way does not send to `OUTCOME`: Lab 1, step 3 has three places. |
| `NullPointerException` in `FeedSummaryStrategy` | The first outcome of a group has `summary == null`: Lab 1, step 1's `if`. |
| `Invalid correlation key` | An outcome without the header `feedId`: `.ignoreInvalidCorrelationKeys()` is missing, or something sends to `direct:feed-item` without going through `direct:feed`. |
| `AggregationTest` finds no summary | It is written on the aggregator's thread a moment later; the test waits up to ten seconds. If it never comes, see the first two rows. |
| `POST /api/checkout/preview` answers with an error; the log has `No consumers available on endpoint: direct://checkout-preview` | Lab 2, step 2 is missing, or order-service was not restarted. The same for `/adaptive` and Lab 3. |
| Every preview answers `"steps":[]` | `slipFor` still returns `""` (Lab 2, step 1). |
| The adaptive preview never answers | The navigator never returns `null`: a step that does not record itself, or a condition that is always true. Stop order-service, fix `next`, run `CheckoutPreviewDynamicRouterTest`. |
| `415 Unsupported Media Type` on `/actuator/camelroutes/…/stop` | The `Content-Type: application/json` header is missing. |
| `/actuator/health` is `503` and `run.sh` says a service is not up | A route is stopped. Start it: `POST …/actuator/camelroutes/<id>/start`. |
| A change of `redeliveries` or `summary-timeout` has no effect | `./config-repo.sh --reset` and a restart: placeholders and `FeedProperties` are read at start-up. |
| `incompatible types: String cannot be converted to int` at `maximumRedeliveries` | It takes a number: `properties.redeliveries()`, not `"{{…}}"`. |
| `broken.json` still prints a stack trace | Lab 4, step 2 is missing or the JAR is old. |
| An unreadable file ends in `feeds/done/` | `handled(true)` in the file route's `onException`: it must be `false`. |
| `./feed-agent.sh`: `Connection refused` warnings, then the file in `feeds/agent/unsent/` | catalog-service is not running, or on another port: the same `CATALOG_PORT` in the agent's terminal. |
| The agent takes nothing | It watches `feeds/agent/outbox/` relative to the folder it was started in; start it from the project folder. A file copied into `feeds/inbox/` is the service's, not the agent's. |
| `No language could be found for: bean` in a stand-alone Camel program | `camel-bean` is missing from its dependencies: Simple's `${body.x}` needs it. |
| `FeedRoutesWithMocksTest` waits ten seconds and fails with every mock at 0 | `camel.start()` is missing after the advice. |
| The advice fails: no output matches `call-importer` | Lab 5, step 1: the id on the importer's step. |
| `NoSuchFileException: ../feeds/harbourline-autumn.xml` from the IDE | The IDE runs the test from the project folder; run it with Maven, or set the working directory to the module. |
| The dead-letter request answers `204` with no body | The queue is empty: the message was taken by an earlier read, or notification-service is not running and the message is still on `shopcentral.orders.placed`. |
| A test fails with `Could not find a valid Docker environment` | Docker is not running, or Testcontainers cannot find it; with Colima the build from a terminal finds it (a Maven profile in the parent POM). |
| `./mvnw verify` fails on Windows: `Failed to delete …\target\….jar` | The JAR is running. Stop the system first. |
| PowerShell: Maven reports an unknown lifecycle phase such as `.failIfNoSpecifiedTests=false` | Put the `-D` argument in double quotes. |
| PowerShell: `curl` prints an object or fails on `-H` | Type `curl.exe`, or use the `http/` files or Postman. |
| Windows: `run.cmd`, `stop.cmd` or `feed-agent.cmd` misbehaves | The scripts were not tested on Windows. Use the by-hand way of [Before the session](#before-the-session); `jps -lm` lists what runs and `taskkill /PID <id> /F` ends one. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the session is in the `solution` folder on the `solution` branch, but parts of it only work once every lab is done. |

<!-- /portal:hands-on-lab -->
