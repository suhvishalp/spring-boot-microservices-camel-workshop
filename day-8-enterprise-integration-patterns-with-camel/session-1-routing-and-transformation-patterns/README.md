# D8-S1 · Routing and transformation patterns

**The feed is routed by its content.** Day 8 · Session 1 · 120 minutes · about 95 minutes of labs · runs:
catalog-service on port 8081 with its Camel routes, the config server on 8888, the registry on 8761, MySQL 8.4
in a container on port 3306

<!-- portal:study-notes -->

## 1 · Choice and the Simple language

### Enterprise Integration Patterns: the book and its names

*Enterprise Integration Patterns* (Gregor Hohpe and Bobby Woolf, 2003) collected the recurring problems of
moving messages between systems that do not know each other, gave each solution a name, a symbol and a
paragraph of consequences, and so gave integration a vocabulary. Camel is built on that book: most of the
methods of its Java DSL are the book's patterns, so a route reads as a sentence of them.

| The book's name | What it answers | Camel's DSL | Today |
|---|---|---|---|
| Content-Based Router | Which way does *this* message go? | `choice().when(…).otherwise()` | Labs 1 and 4 |
| Message Endpoint, Point-to-Point Channel | How does one piece of code hand a message to another? | `direct:`, `seda:` | Lab 2 |
| Pipes and Filters | How are independent steps joined so that each works on the result of the last? | every route; `pipeline()` | Lab 3 |
| Recipient List (with a fixed list) | How does one message reach several receivers? | `multicast()` | Lab 3 |
| Splitter | How is a message with many elements handled one element at a time? | `split(…)` | Lab 4 |
| Aggregator | How do related messages become one again? | `aggregate(…)` | next session |
| Routing Slip, Dynamic Router | How is the route chosen per message, as a list or step by step? | `routingSlip(…)`, `dynamicRouter(…)` | next session |

Day 7 already used three of them without the names: the Message Translator (`FeedTranslator`, a bean that
turns the supplier's shape into ours), the Content Enricher (`enrich`, the store's name from the catalogue)
and, in the receiver of the order events, a first `choice` between XML and JSON.

### The Content-Based Router, and Camel's `choice`

A content-based router looks at each message and sends it to one of several destinations. The router itself
does no work on the message; it only decides.

```mermaid
flowchart LR
    IN[feed file] --> R{"choice: ${file:ext}"}
    R -->|"== 'json'"| J[unmarshal JSON]
    R -->|"== 'xml'"| X[unmarshal XML, translate]
    R -->|otherwise| E[throw: put aside]
```

In Camel:

```java
from("direct:orders")
        .choice()
            .when(simple("${header.country} == 'IN'"))
                .to("direct:orders-india")
            .when(simple("${header.country} in 'GB,IE'"))
                .to("direct:orders-uk")
            .otherwise()
                .to("direct:orders-elsewhere")
        .end()
        .log("Routed ${header.orderNumber}");
```

### How `choice` behaves: first match, `otherwise`, `end` and `endChoice`

- **The first `when` whose predicate is true takes the message**, and no other branch sees it. The order of
  the `when`s is the order of the questions: put the narrow question before the wide one.
- **`otherwise` takes what no `when` took.** Without an `otherwise` such a message passes the choice
  untouched and goes on after `end()`: often a silent loss. Write an `otherwise` even when it only throws or
  logs.
- **`end()` closes the choice.** The steps after it run for every message, whichever branch it took (the
  `log` in the example above).
- **`endChoice()` goes back to the choice from inside a branch.** The Java DSL is a chain of method calls
  that has to know, at every dot, what kind of thing it is building. After some steps, `unmarshal()` among
  them, it has forgotten that it is inside a choice, and the next `.when(...)` does not compile
  (`cannot find symbol`). `.endChoice()` at the end of that branch restores it; `.end()` there would close
  the whole choice instead. Simple steps such as `.to(...)` and `.log(...)` do not need it.

### The Simple language: what it reads

Simple is Camel's small expression language. It is evaluated against the exchange, per message, and is
written inside `${…}`; text outside the braces is kept as it is, so `"Feed of ${body.supplier}"` is a
template. The values below were evaluated against an exchange whose body is a feed record
`SupplierFeed("northfield", [two items])`, read from the file `northfield.json`, with a header `supplier`
and an exchange property `attempt`:

| Expression | Reads | Gave |
|---|---|---|
| `${body}` | the message body | the record |
| `${body.supplier}` | a property of the body: the getter, or the record's accessor | `northfield` |
| `${body.items.size}` | a method without arguments, called by name | `2` |
| `${body.items[1].sku}` | an element of a list (or an array, or a map key: `[key]`) | `SOFA-1` |
| `${body.supplier.toUpperCase()}` | any method, with brackets | `NORTHFIELD` |
| `${body?.supplier}` | null-safe: empty instead of an exception when the body is null | `northfield` |
| `${header.supplier}` (also `${headers.supplier}`) | a message header | `northfield` |
| `${exchangeProperty.attempt}` | an exchange property: belongs to the trip, not to the message | `2` |
| `${file:name}`, `${file:ext}`, `${file:onlyname.noext}`, `${file:size}` | the file the message came from (headers of the file component) | `northfield.json`, `json`, `northfield` |
| `${exchangeId}`, `${routeId}`, `${threadName}` | facts about the exchange and where it runs | an id, the route's id, `main` |
| `${date:now:yyyy-MM-dd}` | a function: the date, formatted | `2026-11-30` |
| `${properties:shopcentral.feed.inbox}` | a configuration property, read per message | `feeds/inbox` |
| `${uuid}`, `${random(1,10)}` | functions: an id, a number | |
| `${exception.message}` | the exception on the exchange, in an error route | |

Camel 4's Simple has well over a hundred functions (strings, lists, JSON, dates); the table has the ones a
route needs every day. Older examples write `${in.body}`, which still works and means `${body}`, and
`${property.x}`, which Camel 4 refuses at start-up (`Unknown function: property.x (did you mean
${exchangeProperty.x}?)`).

### Operators, and predicates

A Simple expression with an operator is a **predicate**: it answers true or false, and that is what
`when(...)` needs. The left side is a `${…}`, the right side a literal in single quotes or another `${…}`.

| Operator | Example | Note |
|---|---|---|
| `==`, `!=` | `${body.items.size} == 0` | the right side is converted to the type of the left: `0` becomes an `int`, and `${body.items[0].quantity} == '3'` is true as well |
| `>`, `>=`, `<`, `<=` | `${exchangeProperty.attempt} >= 2` | numbers, dates, strings |
| `=~` | `${body.supplier} =~ 'Northfield'` | equal, ignoring case (`==` is case-sensitive) |
| `contains`, `~~` | `${body.supplier} contains 'field'` | `~~` ignores case |
| `startsWith`, `endsWith` | `${file:name} endsWith '.json'` | the old `ends with` with a space still works and logs a deprecation warning |
| `regex` | `${body.sku} regex '[A-Z]+-[0-9]+'` | the whole value must match |
| `in` | `${body.categoryKey} in 'men,women'` | one quoted, comma-separated list; **no spaces**: `'men , women'` does not contain `men` |
| `range` | `${body.quantity} range '10..20'` | both ends included |
| `is` | `${body} is 'com.shopcentral.catalog.feed.domain.SupplierFeed'` | a type test |
| `&&`, `\|\|` | `${body.supplier} == null \|\| ${body.supplier} == ''` | join predicates; each side is a whole comparison |
| `!` before `in`, `contains`, `regex`, … | `${header.country} !in 'IN,GB'` | the negated form |

Every operator has a negated form (`!=`, `!contains`, `!regex`, `!in`, `!range`, `!is`, …). Spaces around an
operator are required, and a literal on the right is quoted: `${file:ext}=='json'` and `${file:ext} == json`
are both refused when the route is built (`Unexpected token`, `does not accept json on the right hand
side`). Numbers, `true`, `false` and `null` need no quotes.

### Where Simple is used

- `simple("…")` is a Simple expression or predicate in Java: `when(simple("${file:ext} == 'xml'"))`,
  `setHeader("feedSize", simple("${body.items.size}"))`, `split(simple("${body.items}"))`.
- **Every `log(...)` message is Simple**, and so is a `bean(...)` call's argument list:
  `.bean(importer, "importFeed(${body.supplier}, ${body.items})")`.
- An endpoint URI given to `toD(...)` is evaluated per message (Day 7's HTTP call); one given to `to(...)` is
  fixed when the route is built. A few endpoint options are evaluated per file by the component itself:
  `move=../done/${file:name}`.
- Camel's Java builders are an alternative for short predicates: `body().startsWith("<")`,
  `header("country").isEqualTo("IN")`. They are checked by the compiler; Simple is read at start-up.

### Property placeholders are not Simple

`{{shopcentral.feed.review-categories}}` is a **property placeholder**. Camel replaces it with the value from
Spring's `Environment` **once, when the route is built**, before Simple ever sees the text. So

```java
.when(simple("${body.categoryKey} in '{{shopcentral.feed.review-categories}}'"))
```

becomes `${body.categoryKey} in 'electronics,audio'` at start-up, and that is the predicate for as long as
the application runs. A changed value in the configuration repository and a `POST /actuator/refresh` do
**not** change a route that is running: the refresh reports the key as changed, the route keeps the old
list until the service is restarted. `${properties:key}` inside Simple is read per message instead; it sees
what the `Environment` holds at that moment.

### When a bean is better than Simple

Simple is good at one line that reads one or two values and compares them. It is a poor place for a
decision that needs a lookup, a loop, a configuration map, a null check per field, or a test of its own:
the expression is a string, the compiler does not see it, and a typo is found at start-up or, worse, by a
message. Rule of thumb: when the predicate no longer fits on one line, or when it encodes a business rule
somebody will ask about, make it a method of a Spring bean and call it with `method(bean, "name")` (topic 2).
The route then says *what* is decided; the bean says *how*.

## 2 · Reusable endpoints with `direct`, and complex deciders as beans

### A route behind a name: `direct:`

`direct:name` is an endpoint of the `direct` component: whoever sends a message to it runs the route that
starts with `from("direct:name")`, **on the sender's thread, synchronously**, and gets the route's result
back, or its exception. It is a method call between routes, inside one CamelContext, with a name instead of
a signature.

```java
from("file:feeds/inbox")            // a file arrives ...
        .unmarshal().json(SupplierFeed.class)
        .to("direct:feed");          // ... and is handed on by name

from("direct:feed")                  // the way in for a feed, wherever it came from
        .log("A feed of ${body.supplier}");
```

What that buys:

- **Reuse.** The file route, an HTTP controller (`producerTemplate.sendBody("direct:feed", feed)`), a
  message consumer and a test can all start a feed at the same place.
- **Smaller routes with names.** A long route cut into named steps can be read, started, stopped and listed
  (`/actuator/camelroutes`) one step at a time, and each step can be tested by sending to it.
- **The same exchange throughout.** Headers and properties set behind `direct:` are there when the call
  returns, because it is the same exchange: the file route can log `${header.feedSize}` that the feed's
  route set.

What it does not do: queue anything, change thread, or survive a restart. If nothing consumes a `direct:`
endpoint, sending to it fails with `No consumers available on endpoint`.

### `seda:`, in one paragraph

`seda:name` looks the same and behaves differently: the sender puts the message on an in-memory queue and
goes on at once, and the consuming route takes it from the queue **on a thread of its own**. That decouples
a fast producer from a slow consumer and lets several consumer threads work (`concurrentConsumers=4`), but
the queue is lost when the JVM stops, the sender does not see the consumer's exception, and the logging
context of the sender is not on the consumer's thread. It comes with `camel-spring-boot-starter`. Use
`direct:` for "call this step", `seda:` for "do this later, in this JVM", and a broker (Day 7's ActiveMQ or
Kafka) for "do this later, even if this JVM dies".

| | `direct:` | `seda:` | a broker queue |
|---|---|---|---|
| Sender waits for the route | yes | no (by default) | no |
| Thread of the route | the sender's | the consumer's own | the consumer's own |
| Sender sees the route's exception | yes | no | no |
| Survives a restart | nothing to survive | no, the queue is in memory | yes |
| Crosses processes | no | no | yes |

### Cutting a long route into named routes

A route of thirty steps with two choices and a split inside each other is hard to read and impossible to
test in parts. The usual cut is one route per decision or per destination, each starting at a `direct:`
endpoint whose name says what arrives there: `direct:feed` (a whole feed), `direct:feed-item` (one item),
`direct:feed-rejected` (an item that is not taken). A constant for a name that several classes use avoids a
typo that would only show at run time.

### A bean method as a predicate

`when(...)` takes any `Predicate`. `method(bean, "name")` makes one from a method of an ordinary object:
Camel calls the method for each message and reads a `boolean` result as the answer.

```java
@Component
public class StockRules {
    private final StockProperties properties;

    public StockRules(StockProperties properties) {
        this.properties = properties;
    }

    /** A large order from a store that has a limit for this warehouse. */
    public boolean needsApproval(@Header("store") String store, @Body OrderLine line) {
        Integer limit = properties.limits().get(store);
        return limit != null && line.quantity() > limit;
    }
}

// in the route
.choice()
    .when(method(stockRules, "needsApproval")).to("direct:approval")
    .otherwise().to("direct:reserve")
.end()
```

The bean has no Camel type except two annotations on its parameters, so it can be a Spring bean with its
own dependencies and configuration, and it is tested like any other class.

### Parameter binding: how Camel fills the arguments

| Parameter | Gets |
|---|---|
| `@Body` (or the first parameter without an annotation) | the body, converted to the parameter's type |
| `@Header("name")` | one header |
| `@ExchangeProperty("name")` | one exchange property |
| `@Headers Map<String, Object>` | all headers |
| `Exchange`, `Message` | the exchange itself, or its message |
| `@Variable("name")` | a variable (Camel 4) |

Without annotations Camel binds the body to the first parameter and does not know what the others are.
Annotate every parameter that is not the body; it also tells the reader where each value comes from.
`.bean(importer, "importFeed(${body.supplier}, ${body.items})")` is the other way: the arguments are named
in the call, as Simple.

### Test the rule without Camel

A decider that is a plain method is tested as a plain method: construct the bean with its configuration,
call it with a supplier and an item, assert the answer. No CamelContext, no exchange, no route. A second,
smaller test then proves that the route asks it. That split, the rule tested alone and the wiring tested
once, is the reason to move a rule out of Simple.

## 3 · Pipeline and multicast

### Pipes and Filters: every route is a pipeline

In *Pipes and Filters* each step (a filter) works on what the step before it produced, and the steps are
joined by channels (pipes). A Camel route is that, without saying so: in

```java
from("direct:item")
        .bean(translator, "feedOfOne")     // item -> feed of one
        .bean(importer, "importFeed")      // feed -> report
        .log("${body.created} created");    // the report
```

each step gets the body the last one left. `.pipeline()…end()` writes the same thing explicitly; it is
needed where Camel would otherwise do something else with a list of endpoints. `to("direct:a", "direct:b")`
outside a multicast is also a pipeline: `b` receives what `a` returned.

```mermaid
flowchart LR
    A[item] -->|"feedOfOne"| B[feed of one] -->|"importFeed"| C[report] --> D[log]
```

### Multicast: the same message to several receivers

A **multicast** sends *a copy of the same message* to each of a fixed list of endpoints. The book calls the
general form a Recipient List; a multicast is one whose list is written in the route. Each branch starts
from the message as it was before the multicast, not from what the previous branch made of it.

```mermaid
flowchart LR
    A[accepted item] --> M((multicast))
    M -->|copy| I[direct:feed-import: importer]
    M -->|copy| U[direct:feed-audit: audit line]
```

```java
from("direct:order-placed")
        .multicast()
            .to("direct:send-confirmation", "direct:update-statistics")
        .end()
        .log("after the multicast the body is ${body}");
```

| | `to(a).to(b)`, a pipeline | `multicast().to(a, b)` |
|---|---|---|
| What `b` receives | what `a` returned | a copy of the original |
| The body after the step | `b`'s result | by default the last branch's result; an `AggregationStrategy` can combine them |
| Exchanges | one | one per branch (copies), and the original |

What comes out of a multicast is decided by its aggregation strategy: without one, the result of the last
branch replaces the body. `multicast(strategy)` combines the branches' results into one, which is how a
multicast becomes a *scatter-gather*. Headers set inside a branch stay in the branch's copy.

### Sequential and parallel

| | `multicast()` | `multicast().parallelProcessing()` |
|---|---|---|
| Branches run | one after the other, in the order written | at the same time, on threads of Camel's pool (named `Camel (camel-1) thread #3 - Multicast`) |
| The caller | runs the branches itself | waits until every branch is done |
| The rest of the route, after `end()` | on the caller's thread | on one of the pool's threads, unless `.synchronous()` is added |
| Time for two branches of 100 ms | about 200 ms | about 100 ms |
| Order of side effects | fixed | none |

### What parallel does to thread-bound context

A great deal of Java state lives on the thread: SLF4J's MDC (the request id that every log line of this
course carries), Spring's transaction, the security context, a `ThreadLocal` of one's own. A parallel
branch runs on another thread, where none of that is. In this project that is visible at once: the request
id of a feed file is in the MDC of the file consumer's thread, and with `parallelProcessing()` the branches'
log lines and the line after the multicast had `[]` where the id should be. There are three answers: stay
sequential (today's choice), copy the context to the branch in Camel's own terms (a header, which is copied
with the message, and a logging set-up that reads it: next session's `camel-mdc`), or accept that the
branches are anonymous. `.synchronous()` brings the rest of the route back to the caller's thread; the
branches stay anonymous. And a branch that writes to the database does it in a transaction of its own, never
in the caller's.

### Errors in a multicast

By default a multicast **goes on** when a branch fails: the other branches still run, and the exception is
raised after the last one. That is right for independent receivers and surprising for a pair like "import,
then audit": with the item whose SKU is too long for its column, the import branch failed and the audit
branch still logged `ACCEPTED`. `stopOnException()` stops at the first failing branch. Which one you want is
a question about the receivers, not about Camel: are they independent, or is the second a record of the
first?

## 4 · Content-based routing and the splitter on the supplier feed

### The Splitter

A **splitter** takes a message that holds many elements and sends one message per element through the steps
that follow it, up to `end()`. The book's motivation is exactly the feed's: a message arrives as a batch, but
each element needs its own decision.

```mermaid
flowchart LR
    F["feed: 5 items"] --> S((split))
    S --> I1[item 1] --> R{router}
    S --> I2[item 2] --> R
    S --> I5[item 5] --> R
    R --> A[accepted]
    R --> V[review]
    R --> X[rejected]
```

```java
from("direct:feed")
        .split(simple("${body.items}"))      // a List: one message per element
            .to("direct:feed-item")
        .end()
        .log("done: the body is the feed again");
```

The expression must give something Camel can iterate: a `Collection`, an array, an `Iterator`, a `Map` (one
message per entry), or a String, which is split at commas.

### What a split message carries

- **The body is one element.** After `end()` the body is the original message again (unless an aggregation
  strategy says otherwise, below).
- **The headers are copies of the original's**: `supplier` and `feedSize`, set before the split, are on
  every item's message. That is how a route behind the split knows which supplier an item came from.
- **Three exchange properties** say where the element was: `CamelSplitIndex` (from 0), `CamelSplitSize` and
  `CamelSplitComplete` (true on the last one). In Simple: `${exchangeProperty.CamelSplitIndex}`; in Java:
  `Exchange.SPLIT_INDEX`.
- **Each element is its own exchange** with its own unit of work: what one element does (an exception, a
  changed header) is not seen by the next.

### Splitting other bodies: `tokenize` and `jsonpath`

A body that is text is split with the `tokenize` language, which is part of Camel's core:
`split(body().tokenize("\n"))` gives one message per line, the usual start for CSV;
`split().tokenizeXML("product")` one per XML element, without building the whole document. A JSON body that
has not been unmarshalled can be split with JsonPath: `split().jsonpath("$.items[*]")` gives one message per
element of the array, as a `Map`. JsonPath needs the `camel-jsonpath` dependency, which this project does
not have; the feed is unmarshalled into a record first, so splitting the `List` is the simpler way here.

### Streaming

By default the splitter evaluates the expression completely before it sends the first message: every line
of a file, every element of a list, in memory at once. `.streaming()` asks the expression for one element at
a time instead, which is what makes a file of a million lines possible with `tokenize`. The cost: the size is
not known in advance, so `CamelSplitSize` is set only on the last message, and an aggregation strategy sees
the elements as they come. For a list that is already in memory, as the feed's is, streaming changes
nothing.

### When an element fails: the default and `stopOnException`

| | `split(…)` | `split(…).stopOnException()` |
|---|---|---|
| The element after a failing one | is still processed | is not processed |
| After the last element | the exception is raised on the original exchange | raised at once |
| What happened to the elements before | done, and stays done | the same |

So by default a split goes on and fails at the end. Measured with three elements `A`, `B`, `C`, where `B`
throws: without the option all three are processed and the exception comes after `C`; with
`stopOnException()` `C` is never processed. Either way **the elements before the failure are not undone**:
each element did its own work, in its own transaction if it touched a database. A split is not a
transaction over the batch. In the feed: a file whose second item cannot be stored has its first and third
items in the catalogue, and the file itself goes to `feeds/error`, because the exception reached the file
route.

### The aggregation strategy on a split

`split(expression, strategy)` hands every element's result to an `AggregationStrategy`, and what the
strategy builds becomes the body after `end()`. With it, a splitter becomes the book's **Composed Message
Processor**: split, process each part, put the results back together.

```java
from("direct:sum")
        .split(simple("${body}"), (total, next) -> {
            if (total == null) {
                return next;                                   // the first element
            }
            int sum = total.getMessage().getBody(Integer.class) + next.getMessage().getBody(Integer.class);
            total.getMessage().setBody(sum);
            return total;
        })
            .to("direct:price-one")
        .end()
        .log("${body}");                                       // [1, 2, 3] in: 6
```

Without a strategy the body after `end()` is the original message, which is what today's feed route
wants: the file route only needs to know that every item was handled. Next session reassembles the feed's
items into a summary with an aggregator of its own, which can also wait for items that arrive in different
exchanges.

### Splitter and router together: the item routes of the feed

The two patterns are almost always used together: a batch is split so that each element can be routed by
what it says. The feed of this course, at the end of today:

```
feeds/inbox/*.json|xml|csv
  supplier-feed-file      choice on ${file:ext}: JSON, or XML and translate, otherwise throw;
                          a second choice: no supplier (throw), no items (warn), otherwise:
    -> direct:feed
  supplier-feed           headers supplier and feedSize; split: one message per item
    -> direct:feed-item
  supplier-feed-item      content-based router, three questions in order:
                            outside the supplier's agreement?   (a bean)     -> direct:feed-rejected
                            a reviewed category?                (Simple)     -> direct:feed-review
                            otherwise                                         -> direct:feed-accepted
  supplier-feed-accepted  multicast -> direct:feed-import (a pipeline: item, feed of one, importer)
                                    -> direct:feed-audit  (one line in the log feed-audit)
```

`direct:feed-rejected` is the feed's **error route**: a place, with a name, where everything that is not
taken ends, with the reason. It does not throw, so a rejected item does not fail the file.

### Rules that belong to the route, and rules that belong to the domain

The router decides about the *delivery*: may this supplier send this category, does a person look at this
category first. The importer still decides about the *catalogue*: is the category one we have, is the
variant new, changed or the same. Keeping that line keeps both testable and stops a rule from being written
twice. A rule that changes what a product is belongs in the domain, whatever the route looks like.

## Interview questions

1. **What is an Enterprise Integration Pattern?**
   A named, documented solution to a recurring problem of connecting systems by messages, from the book by
   Hohpe and Woolf. The names (content-based router, splitter, aggregator, …) are a shared vocabulary, and in
   Camel they are the methods of the DSL.

2. **What does a content-based router do, and what is Camel's DSL for it?**
   It sends each message to one of several destinations by looking at the message. In Camel:
   `choice().when(predicate)…otherwise()…end()`.

3. **Two `when`s of a choice are true for a message. Which branch runs?**
   Only the first. The order of the `when`s is the order of the questions.

4. **What happens to a message no `when` matches, in a choice without `otherwise`?**
   It passes the choice unchanged and continues after `end()`. That is easily a silent loss; an `otherwise`
   that throws or logs makes it visible.

5. **Why does `.when(...)` sometimes not compile after `.unmarshal()` inside a choice?**
   The Java DSL no longer knows it is inside a choice after some steps. `.endChoice()` at the end of the
   branch brings it back; `.end()` would close the whole choice.

6. **What can Simple read from an exchange?**
   The body and its properties and methods (`${body.items.size}`), headers (`${header.x}`), exchange
   properties (`${exchangeProperty.x}`), file information (`${file:name}`), the exchange id, the route id,
   configuration (`${properties:key}`) and many functions such as dates.

7. **`${body.items.size} == 0`: what type is compared?**
   The right side is converted to the type of the left, so the integer 0. `'0'` would work as well.

8. **What is the difference between `{{key}}` and `${properties:key}` in a route?**
   `{{key}}` is replaced once, when the route is built; `${properties:key}` is read for each message. A
   refreshed configuration does not change a `{{key}}` in a running route.

9. **When would you replace a Simple predicate with a bean?**
   When it needs more than one line, a lookup or configuration, or is a business rule that deserves a test of
   its own. `when(method(bean, "name"))` calls a method that returns `boolean`.

10. **How does Camel fill the parameters of a bean method?**
    The body into the first parameter or the one annotated `@Body`, converted to its type; `@Header`,
    `@ExchangeProperty`, `@Headers` for the rest; `Exchange` or `Message` if asked for.

11. **What is a `direct:` endpoint?**
    A synchronous, in-process call to the route that starts there, on the caller's thread, with the same
    exchange; the caller gets the result or the exception. No consumer means `No consumers available`.

12. **How is `seda:` different from `direct:`?**
    The sender puts the message on an in-memory queue and goes on; the route runs on its own thread. The
    queue is lost on a restart, and the sender does not see the route's exception.

13. **What is the difference between a pipeline and a multicast?**
    A pipeline hands each step the result of the one before. A multicast hands each branch a copy of the same
    original message.

14. **What is the body after a multicast without an aggregation strategy?**
    The last branch's result.

15. **What changes with `parallelProcessing()` on a multicast?**
    The branches run at the same time on threads of Camel's pool, and the route after it continues on one of
    them. Thread-bound context, the MDC, a transaction, the security context, is not on those threads.

16. **A branch of a multicast fails. Do the other branches run?**
    By default yes, and the exception is raised at the end. `stopOnException()` stops at the first failure.

17. **What does a splitter produce, and what do the messages share?**
    One message per element of the expression's result. Each has one element as its body and a copy of the
    original headers, plus `CamelSplitIndex`, `CamelSplitSize` and `CamelSplitComplete`.

18. **What is the body after `end()` of a split?**
    The original message, unless an aggregation strategy builds another.

19. **When do you use `streaming()` on a splitter?**
    When the input is too large to split in memory first, typically a big file split with `tokenize`. The
    size is then known only at the last element.

20. **The third of five elements fails in a split. What has happened to the first two?**
    They were processed and stay processed. By default the fourth and fifth are processed too and the split
    fails at the end; with `stopOnException()` they are not. A split is not a transaction.

21. **How do you split a JSON array or a large text file without unmarshalling it?**
    `split().jsonpath("$.items[*]")` with `camel-jsonpath`, or `split(body().tokenize("\n")).streaming()` for
    lines.

22. **Why route by rules the importer does not know, instead of adding them to the importer?**
    The route decides about the delivery (who may send what, what a person sees first); the importer about
    the catalogue. Each rule lives in one place and is tested there.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

The supplier feed of Day 7, routed by its content. Yesterday a feed file was unmarshalled and handed to the
importer whole, by one of two routes. Today:

- **One file route for every format.** It chooses the data format by the file's extension, puts aside a
  format it does not know (`.csv`), and does nothing with an empty feed but say so.
- **A feed is split into its items**, and every item finds its own way: rejected when the supplier has not
  agreed to deliver its category, put aside for a person when its category is reviewed, imported and
  audited otherwise.
- **Every step is a route with a name**, behind a `direct:` endpoint: nine routes in catalog-service, listed
  by Actuator, each testable alone.
- **The rule about agreements is a Spring bean** with a test of its own; the review rule is one line of
  Simple.
- **An accepted item goes to the importer and to the audit log** as one message to two receivers.
- The log tells the story: one `feed-audit` line per item, `ACCEPTED`, `REVIEW` or `REJECTED` with its
  reason.

## Feature brief

**As** the catalogue team, **we want** each item of a supplier's feed routed by what it says, rejected if
the supplier may not deliver it, held for a person if its category is sensitive, and imported otherwise, **so
that** a supplier cannot fill the catalogue with products we did not agree to, and a reviewer sees what must
be reviewed before a shopper does.

Acceptance criteria:

1. `./mvnw verify` is green with **423 tests, none skipped**: 17 in the starter, 19 in config-server, 8 in
   discovery-server, 144 in catalog-service, 27 in pricing-service, 22 in inventory-service, 24 in
   notification-service, 99 in order-service, 63 in api-gateway.
2. `GET /actuator/camelroutes` on catalog-service lists nine routes, all `Started`: `feed-inbox-status`,
   `supplier-feed-file`, `supplier-feed`, `supplier-feed-item`, `supplier-feed-accepted`,
   `supplier-feed-import`, `supplier-feed-audit`, `supplier-feed-review`, `supplier-feed-rejected`.
3. `feeds/northfield.json` (JSON) and `feeds/harbourline.xml` (XML) are both taken by the one file route, end
   in `feeds/done/`, and their items are imported, each with an `ACCEPTED` line, except the one in `garden`,
   which is `REJECTED` with the reason.
4. `feeds/harbourline-autumn.xml`: the two kettles and the book are imported; the radio (`audio`) is a file
   in `feeds/review/` and not in the catalogue (`GET /api/products/harbour-radio` is `404`); the parasol
   (`garden`) is rejected. The file route logs `5 item(s) routed`.
5. `feeds/unsupported.csv` and `feeds/broken.json` end in `feeds/error/` with the reason in the log;
   `feeds/empty.json` ends in `feeds/done/` with a warning that there was nothing to do.
6. `FeedItemRules.outsideAgreement` is tested without Camel; the agreements and the review categories are
   in `config-repo/catalog-service.yml`, not in code.

How you work: a copy of the starter (or a branch), a green build after every lab, a commit after every lab if
you use Git.

## Before the session

**Stop the previous session's system first.** Run `./stop.sh` (Windows: `.\stop.cmd`) in the folder of the
session you worked in last. Its processes keep their ports otherwise, and the run script would report today's
services as up because the old ones answer its health check, while today's have failed with `Port … was
already in use`. Stop yesterday's broker and Redis containers too (`docker compose stop activemq kafka redis` in
yesterday's folder): this session needs only MySQL, and they hold about half a gigabyte.

**You need** JDK 17 or newer, your IDE, Git on the command line, `curl`, and a running Docker engine with the
images `mysql:8.4` and `testcontainers/ryuk:0.14.0`, as installed with the course's
[set-up guide](../../SETUP.md). Nothing new today: no dependency, container or image is added. Everything of
this session is in `camel-core`, which catalog-service has had since Day 7.

**Open the starter.** Copy this session's `starter/` folder to a place of your own **inside your home
directory** (Colima and Rancher Desktop share only that with containers), and open the copy in your IDE as a
Maven project. The starter is yesterday's last session, finished, plus some code that is not today's lesson.

**The light start is today's default.** Every lab of today is in catalog-service, and the feed needs only
MySQL, the config server and the registry beside it: three JVMs and one container, about 1.3 GB, instead of
eight JVMs and four containers. In the folder that holds `compose.yaml`:

```
macOS, Linux:    INFRA="mysql" START="config-server discovery-server catalog-service" ./run.sh
PowerShell:      $env:INFRA="mysql"; $env:START="config-server discovery-server catalog-service"; .\run.cmd
cmd:             set INFRA=mysql
                 set START=config-server discovery-server catalog-service
                 run.cmd
```

```
Starting the containers: mysql (MySQL 3306, Redis 6379, ActiveMQ 61616 with its console on 8161, Kafka 9092) ...
 Container sbmc-mysql-1 Starting
 Container sbmc-mysql-1 Started
 Container sbmc-mysql-1 Waiting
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
The ActiveMQ console: http://localhost:8161/  (admin / admin)
```

The script prints the addresses of the whole system; today only the first three processes and MySQL run, so
the gateway's and the console's addresses do not answer, and do not need to. The first `./run.sh` builds the
JARs (a minute or two). The data of the earlier days is kept in MySQL's volume and is used as it is: the
products the feeds created on Day 7 are there, and today's first import of the same file reports them as
`unchanged`.

**Check that the starter runs as it is**: `curl http://localhost:8081/actuator/camelroutes`, or the first
request of `catalog-service/http/camel.http`. Six routes, each `"status":"Started"`: `feed-inbox-status`,
Day 7's two file routes `supplier-feed-json` and `supplier-feed-xml`, and three small routes the starter has
ready for today, `supplier-feed-rejected`, `supplier-feed-review` and `supplier-feed-audit`.

**The commands of the session.**

| | macOS, Linux | Windows (PowerShell) |
|---|---|---|
| Build and test everything | `./mvnw verify` | `.\mvnw.cmd verify` |
| Run some test classes | `./mvnw test -pl catalog-service -am -Dtest='ChoiceAndSimpleTest,FeedFileRouteTest' -Dsurefire.failIfNoSpecifiedTests=false` | `.\mvnw.cmd test -pl catalog-service -am "-Dtest=ChoiceAndSimpleTest,FeedFileRouteTest" "-Dsurefire.failIfNoSpecifiedTests=false"` |
| Build only catalog-service's JAR | `./mvnw -q package -DskipTests -pl catalog-service -am` | `.\mvnw.cmd -q package -DskipTests -pl catalog-service -am` |
| Drop a feed file into the inbox | `cp feeds/northfield.json feeds/inbox/` | `copy feeds\northfield.json feeds\inbox\` |
| Search the log | `grep -h "feed-" logs/catalog-service.log` | `findstr /L /C:"feed-" logs\catalog-service.log` |
| Follow the log | `tail -f logs/catalog-service.log` | `Get-Content logs\catalog-service.log -Wait -Tail 20` |
| Stop everything except MySQL | `./stop.sh` | `.\stop.cmd` |
| Make the configuration repository again from `config-repo/` | `./config-repo.sh --reset` | `.\config-repo.cmd --reset` |

`copy` works in PowerShell and in cmd; in the Explorer, copying the file into `feeds\inbox` with the mouse
does the same. The route moves a file away within a second or two of its arrival, so do not be surprised
that the inbox is empty again. In PowerShell, put every `-D…` argument that contains a dot in double quotes.

**Restarting catalog-service after a lab.** Labs 1, 2 and 4 end with a look at the running service, which
needs the new code:

- **macOS, Linux.** Stop the one process, build its JAR, and let the script start what is missing. It leaves
  the config server and the registry alone.

  ```
  kill $(cat .run/catalog-service.pid)
  ./mvnw -q package -DskipTests -pl catalog-service -am
  INFRA="mysql" START="config-server discovery-server catalog-service" ./run.sh
  ```

- **Windows.** A JAR that is running cannot be replaced: close the minimised window named
  `sbmc-catalog-service` (or `.\stop.cmd`, which stops all three), build the JAR, and start again with the
  same `INFRA` and `START` as above. Closing the window is a clean stop.
- **Any platform, catalog-service in a terminal of its own.** Stop the script's catalog-service once, then in
  the project folder `java -Xmx256m -jar catalog-service/target/catalog-service.jar` (Windows:
  `catalog-service\target\catalog-service.jar`). Its log is then on your screen, not in
  `logs/catalog-service.log`. Start it from the project folder: the inbox `feeds/inbox` is relative to the
  folder the service is started in.

**The configuration repository: two folders, as on Day 5.** `config-repo/` is part of the project and is what
the tests read. `local-config-repo/` is the Git repository the config server serves; the run script makes it
from `config-repo/` when it is missing. **After a change in `config-repo/`, run the `config-repo` script with
`--reset`**, then restart catalog-service. Today's labs change nothing there; a Challenge does.

**By hand**, without any script: build the JARs once, make the repository, then one terminal per process,
all started from the project folder, in this order, each after the one before has logged `Started …`:

```
./mvnw -q package -DskipTests                               (Windows: .\mvnw.cmd -q package -DskipTests)
./config-repo.sh                                            (Windows: .\config-repo.cmd)
docker compose up -d --wait mysql

terminal 1:   java -Xmx256m -jar config-server/target/config-server.jar
terminal 2:   java -Xmx256m -jar discovery-server/target/discovery-server.jar
terminal 3:   java -Xmx256m -jar catalog-service/target/catalog-service.jar
```

Terminal 1 needs the key first: `export ENCRYPT_KEY=shopcentral-classroom-key-not-a-secret` (PowerShell
`$env:ENCRYPT_KEY="shopcentral-classroom-key-not-a-secret"`).

**The Windows scripts have not been run on a Windows machine by the authors.** If `run.cmd` or `stop.cmd`
misbehaves on yours, use the by-hand way.

**Ports.** Every port can be set from the environment, once per terminal window, before the script:
`CATALOG_PORT` (8081), `CONFIG_PORT` (8888), `DISCOVERY_PORT` (8761), `MYSQL_PORT` (3306), and the others of
Day 6 for the processes that do not run today.

```
macOS, Linux:    export CATALOG_PORT=18081 MYSQL_PORT=13306
PowerShell:      $env:CATALOG_PORT=18081; $env:MYSQL_PORT=13306
```

Change the `@host` line at the top of `catalog-service/http/camel.http` and the `catalogUrl` of the Postman
environment to match.

**Run the first build.** The tests start MySQL in a container of their own, so they need Docker but not the
Compose container. Expected, after about two and a half minutes:

```
[INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 144, Failures: 0, Errors: 0, Skipped: 22
[INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 99, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 63, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

The 22 skipped tests are today's work, all in catalog-service: four new test classes carry
`@Disabled("enable in Lab N")`, and so do five methods of two of Day 7's classes, `FeedFileRouteTest` and
`UnmarshallingTest`, whose expected log lines change today. Each lab's Verify removes the annotations of that
lab. On Windows, stop the system before a full build: a running JAR cannot be replaced.

**What is already there.** So that the labs stay on today's subject, the starter has:

- `SupplierFeedRoutes` in place of Day 7's `SupplierFeedFileRoutes`: still Day 7's two file routes, the
  constants of today's route ids and endpoints, the three beans in the constructor, and three small routes
  that are not the lesson: `supplier-feed-rejected` and `supplier-feed-audit` (a log line each, in the log
  named `feed-audit`) and `supplier-feed-review` (the item as a JSON file in `feeds/review/`).
- `FeedProperties` with two new fields, and their values in `config-repo/catalog-service.yml`:

  ```yaml
      review-categories: electronics,audio
      agreements:
        northfield: fashion,men,women
        harbourline: home,kitchen,books,audio
  ```

- `FeedItemRules`, a Spring bean whose one method Lab 2 writes; `FeedTranslator.feedOfOne`, which makes a
  feed of one item (the importer takes a feed).
- The sample files in `feeds/` (their `README.md` says what each does), the requests of today at the end of
  `catalog-service/http/camel.http`, and the folder *Camel (D8-S1)* of the Postman collection.
- `docs/camel.md`: the words, the table of routes and where each topic is covered.

**Finding your way.** The starter has `TODO(lab-x.y)` comments, x the lab and y the step. IntelliJ IDEA lists
them under *View → Tool Windows → TODO*; in VS Code search for `TODO(lab-`. All but one are in
`catalog-service/src/main/java/com/shopcentral/catalog/feed/infrastructure/SupplierFeedRoutes.java`, in the
order of the route's picture rather than of the labs; the other is in `FeedItemRules.java` beside it.

**For the trainer: the clock.** Lab minutes include the few minutes of teaching from the study notes that
open each lab.

| Time | Block |
|---|---|
| 09:10 | Opening: the book's patterns and today's feed; the feature brief (10) |
| 09:20 | Lab 1 (25) |
| 09:45 | Lab 2 (20) |
| 10:05 | Slack, or Lab 2's running check on the trainer's screen (5) |
| 10:10 | **Break.** Lab 2 is finished: the build is green and catalog-service runs with the new routes |
| 10:25 | Lab 3 (20) |
| 10:45 | Lab 4 (30) |
| 11:15 | Ship it and wrap-up (10) |
| 11:25 | End of the session |

The break comes 60 minutes into the session, after Lab 2. Lab 1 carries the most teaching (Simple's tables);
its first Verify, the tests, is enough before going on, and the running check can be shown once by the
trainer. Lab 4 is the payoff: leave its running Verify the full ten minutes, with every sample file.

## Lab 1 · Choice and the Simple language (25 min)

### Problem

Day 7 left two routes on one folder, one per format, each with its own `include` filter:

```
curl http://localhost:8081/actuator/camelroutes
```

lists `supplier-feed-json` and `supplier-feed-xml` beside each other, the same five steps written twice. A
third format means a third route. And a file of a format nobody asked for, copy one in:

```
cp feeds/unsupported.csv feeds/inbox/                 (Windows: copy feeds\unsupported.csv feeds\inbox\)
```

stays in `feeds/inbox/` for ever, and nothing in the log says so: no route takes it, and even the status
line of the inbox (`Feed inbox feeds/inbox: 0 waiting, …`) counts only `.json` and `.xml` files. Delete it
from the inbox again before you go on.

### Concept

A `choice` is Camel's content-based router: the first `when` whose predicate is true takes the message,
`otherwise` takes the rest, `end()` closes it. The predicates are Simple, which reads the body, the headers
and the file's name. One consumer can then take every feed file and decide per message how to read it.
Recap in [Study notes §1 · Choice and the Simple language](#1--choice-and-the-simple-language).

### Steps

All three steps are in
`catalog-service/src/main/java/com/shopcentral/catalog/feed/infrastructure/SupplierFeedRoutes.java`, in the
section "Lab 1". Keep the `String inbox = …` line and its comment; the two routes below it go.

1. **`TODO(lab-1.1)` One consumer for every feed file.** Delete the two routes `supplier-feed-json` and
   `supplier-feed-xml` (from the first `from(inbox …` to the end of the second route) and the three TODO
   comments, and start one route in their place. Its first four steps are Day 7's:

   ```java
           from(inbox + "&include=.*\\.(json|xml|csv)")
                   .routeId(FILE_ROUTE_ID)
                   .onCompletion().process(FeedFileRequestId::clear).end()
                   .process(new FeedFileRequestId())
                   .log("Feed file ${file:name} taken from the inbox (${file:size} bytes)")
   ```

   No semicolon yet: the route goes on in the next two steps. The `include` filter is a regular expression
   over the file's name; `.csv` is in it on purpose, so that a CSV file is taken and its fate decided in the
   route, not ignored by the consumer.

2. **`TODO(lab-1.2)` A choice picks the data format.** Directly below:

   ```java
                   // choice: the first when(...) whose predicate is true takes the message; otherwise, the rest.
                   .choice()
                       .when(simple("${file:ext} == 'json'"))
                           .unmarshal().json(JsonLibrary.Jackson, SupplierFeed.class)
                           .endChoice()
                       .when(simple("${file:ext} == 'xml'"))
                           .unmarshal().jacksonXml(HarbourlineCatalogue.class)
                           .bean(translator, "fromHarbourline")
                           .endChoice()
                       .otherwise()
                           .throwException(IllegalArgumentException.class,
                                   "No data format for a .${file:ext} feed: ${file:name} is put aside")
                   .end()
   ```

   The indentation is for the reader; Camel does not see it. Try once without the first `.endChoice()`: the
   IDE marks the second `.when` as unknown. After `unmarshal()` the DSL has forgotten that it is in a choice.
   The `throwException` message is Simple too, so the file's name and extension are in it. Throwing is what
   sends the file to `feeds/error/`: the file consumer's `moveFailed`.

3. **`TODO(lab-1.3)` A second choice, on the bean.** After the first choice the body is a `SupplierFeed`
   whichever branch ran, so the second choice asks the record:

   ```java
                   // A second choice, on the bean this time: Simple reads properties and calls methods of the body.
                   .choice()
                       .when(simple("${body.supplier} == null || ${body.supplier} == ''"))
                           .throwException(IllegalArgumentException.class,
                                   "Feed file ${file:name} does not say which supplier it is from")
                       .when(simple("${body.items.size} == 0"))
                           .log(LoggingLevel.WARN, "Feed file ${file:name} from ${body.supplier} is empty: nothing to do")
                       .otherwise()
                           .bean(importer, "importFeed(${body.supplier}, ${body.items})")
                           .log("Feed file ${file:name} imported: ${body.received} received, ${body.created} created, "
                                   + "${body.updated} updated, ${body.unchanged} unchanged, ${body.rejected.size} rejected")
                   .end();
   ```

   The `otherwise` is still Day 7's import of the whole feed; Lab 2 replaces it. Note the log line of the
   empty feed: `${body.supplier}` is read from the body, and after the importer's call the body is the
   importer's `FeedReport`, so the last log line reads the report's fields.

4. **Enable the tests.** In `catalog-service/src/test/java/com/shopcentral/catalog/camel/`, delete
   `@Disabled("enable in Lab 1")` in `ChoiceAndSimpleTest.java` (on the class) and in `FeedFileRouteTest.java`
   (on the method `aFileThatIsNotAFeedIsLeftWhereItIs`), and the `Disabled` import in `ChoiceAndSimpleTest`.
   `FeedFileRouteTest` keeps the import: it has two more for later labs.

   ```
   ./mvnw test -pl catalog-service -am -Dtest='ChoiceAndSimpleTest,FeedFileRouteTest' -Dsurefire.failIfNoSpecifiedTests=false
   ```

   PowerShell: `.\mvnw.cmd test -pl catalog-service -am "-Dtest=ChoiceAndSimpleTest,FeedFileRouteTest" "-Dsurefire.failIfNoSpecifiedTests=false"`.

5. **Restart catalog-service** as in [Before the session](#before-the-session).

### Verify

**The tests:**

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 5.88 s -- in com.shopcentral.catalog.camel.ChoiceAndSimpleTest
[WARNING] Tests run: 5, Failures: 0, Errors: 0, Skipped: 2, Time elapsed: 13.30 s -- in com.shopcentral.catalog.camel.FeedFileRouteTest
[INFO] BUILD SUCCESS
```

Read `ChoiceAndSimpleTest.simpleReadsTheBodyAndTheHeadersOfAnExchange`: it evaluates a dozen Simple
expressions against an exchange of its own, the operators of the study notes among them, and its last line
shows that `{{…}}` is replaced before Simple sees it. The two skipped tests of `FeedFileRouteTest` are for
Labs 2 and 4.

**The routes** (`curl http://localhost:8081/actuator/camelroutes`): five now, `supplier-feed-file` in place
of the two of Day 7. The start of `logs/catalog-service.log` says the same:

```
… o.a.c.impl.engine.AbstractCamelContext   : Routes startup (total:5)
… o.a.c.impl.engine.AbstractCamelContext   :     Started feed-inbox-status (timer://feed-inbox)
… o.a.c.impl.engine.AbstractCamelContext   :     Started supplier-feed-file (file://feeds/inbox)
… o.a.c.impl.engine.AbstractCamelContext   :     Started supplier-feed-rejected (direct://feed-rejected)
… o.a.c.impl.engine.AbstractCamelContext   :     Started supplier-feed-review (direct://feed-review)
… o.a.c.impl.engine.AbstractCamelContext   :     Started supplier-feed-audit (direct://feed-audit)
```

**Each branch, with a file.** Two files at once, a format no branch knows and a feed without items:

```
cp feeds/unsupported.csv feeds/empty.json feeds/inbox/
```

Windows: `copy feeds\unsupported.csv feeds\inbox\` and `copy feeds\empty.json feeds\inbox\`. Within two
seconds, in `logs/catalog-service.log` (shortened here and below: the time, the process id and the thread
are left out; the part in square brackets is the file's request id, which carries the time of day):

```
INFO  [feed-empty-100208] supplier-feed-file : Feed file empty.json taken from the inbox (40 bytes)
WARN  [feed-empty-100208] supplier-feed-file : Feed file empty.json from northfield is empty: nothing to do
INFO  [feed-unsupported-100209] supplier-feed-file : Feed file unsupported.csv taken from the inbox (124 bytes)
ERROR [feed-unsupported-100209] o.a.c.p.e.DefaultErrorHandler : Failed delivery for (MessageId: 56BEB914506147C-0000000000000002 on ExchangeId: 56BEB914506147C-0000000000000002) at supplier-feed-file. Exhausted after delivery attempt: 1 caught: java.lang.IllegalArgumentException: No data format for a .csv feed: unsupported.csv is put aside
…
java.lang.IllegalArgumentException: No data format for a .csv feed: unsupported.csv is put aside
WARN  [feed-unsupported-100209] o.a.c.c.file.GenericFileOnCompletion : Rollback file strategy: … for file: GenericFile[unsupported.csv]
```

`feeds/done/` has `empty.json`, `feeds/error/` has `unsupported.csv`. The `ERROR` comes with Camel's message
history and a stack trace: the default error handler. Next session gives the feed an error handler of its
own.

**The two formats, one route.** `cp feeds/northfield.json feeds/inbox/`, wait two seconds, then
`cp feeds/harbourline.xml feeds/inbox/`:

```
INFO  [feed-northfield-100219] supplier-feed-file : Feed file northfield.json taken from the inbox (784 bytes)
INFO  [feed-northfield-100219] c.s.c.f.a.SupplierFeedImporter : Supplier feed from northfield: 5 received, 1 created, 2 updated, 1 unchanged, 1 rejected
INFO  [feed-northfield-100219] supplier-feed-file : Feed file northfield.json imported: 5 received, 1 created, 2 updated, 1 unchanged, 1 rejected
INFO  [feed-harbourline-100223] supplier-feed-file : Feed file harbourline.xml taken from the inbox (947 bytes)
INFO  [feed-harbourline-100223] c.s.c.f.a.SupplierFeedImporter : Supplier feed from harbourline: 5 received, 2 created, 2 updated, 0 unchanged, 1 rejected
INFO  [feed-harbourline-100223] supplier-feed-file : Feed file harbourline.xml imported: 5 received, 2 created, 2 updated, 0 unchanged, 1 rejected
```

These are the numbers of a database that has not seen the files; if you imported them on Day 7, every item
is `unchanged` now. Both lines are written by the same route, `supplier-feed-file`.

**Optional: see the branch being taken.** Camel's tracer logs every step a message passes. Stop
catalog-service as for a restart, start it with the tracer switched on, `RUN_ARGS="--camel.main.tracing=true"`
in front of the start line (PowerShell: `$env:RUN_ARGS="--camel.main.tracing=true"` before `.\run.cmd`, and
`Remove-Item Env:RUN_ARGS` afterwards; the script passes `RUN_ARGS` only to the processes it starts), and
drop `empty.json` again. Shortened to the step column:

```
SupplierFeedRoutes:69   : *--> [supplier-fee] [from[file:{{shopcentral.feed.inbo]
SupplierFeedRoutes:75   :      [supplier-fee] [choice[when[simple{${file:ext} ==]
DataFormatClause:1637   :      [supplier-fee] [unmarshal[org.apache.camel.model.]
SupplierFeedRoutes:88   :      [supplier-fee] [choice[when[simple{${body.supplie]
SupplierFeedRoutes:93   :      [supplier-fee] [log[Feed file ${file:name} from $]
SupplierFeedRoutes:69   : *<-- [supplier-fee] [from[file:{{shopcentral.feed.inbo]
```

The first choice was followed by the `unmarshal` of the JSON branch, the second by the warning's `log` (the
line number is the line of the route class). Every line also prints the whole exchange, headers and body:
switch it off again, it is far too much for a normal day.

### Watch out

- **`.endChoice()` after `unmarshal()` (or `bean()`) inside a choice**, before the next `when`. Without it the
  next `.when` is `cannot find symbol`. `.end()` there compiles and closes the whole choice: the following
  `.when` then belongs to nothing, and does not compile either.
- **`.log(LoggingLevel.WARN, "…")` has two arguments, the level and the message.** The form with a log name
  has three: `.log(LoggingLevel.INFO, "feed-audit", "…")`. `.log("feed-audit", "…")` compiles and fails at
  start-up with `No language could be found for: feed-audit`: the two-argument form with two strings takes
  a *log language* and a message.
- **`==` compares exactly.** `${file:ext} == 'json'` is false for `NORTHFIELD.JSON` (and the `include`
  filter would not take it either). `=~` ignores case.
- **Single quotes around literals in Simple.** `${file:ext} == json` without quotes does not start:
  `Binary operator == does not accept json on the right hand side: write it as a quoted literal 'x'`. Only
  numbers, `true`, `false` and `null` go without.
- **An `otherwise` that only logs** would move an unsupported file to `feeds/done/`, as if it had been
  imported. Throwing is the signal the file consumer understands.
- **A file that was already in the inbox** when you started the new route is taken at once. That is the
  `unsupported.csv` of the Problem if you did not delete it.

### Challenge

A third supplier sends `.ndjson`, one JSON item per line, no envelope. Without writing it, say exactly what
changes: the `include` filter, a new `when` and where it goes relative to the others, and what the branch
must leave in the body so that the second choice and everything after it work unchanged. Which pattern of
Lab 4 would turn the lines into items? Then make the `.csv` branch's message say which formats are
supported, using one Simple function from the study notes.

### In the real world

Content-based routing on the format is the front door of most file and message integrations: one endpoint,
several formats, a decision per message. The decision is kept dull on purpose (an extension, a header, a
first character) because what follows it, the unmarshalling, is where the real errors are. Production
routes add a format version to the decision (`v1` and `v2` of the same supplier arrive side by side for
months) and log the branch taken, so that "why was this file read as XML?" has an answer in the log, not in
a debugger.

## Lab 2 · Reusable endpoints with `direct`, and complex deciders as beans (20 min)

### Problem

The file route of Lab 1 does everything itself: it reads the file, decides the format, and imports. A feed
that arrives some other way, through the HTTP API, a queue, or a test, cannot use any of it; it would need a
copy of the route. And the next rule the catalogue team asks for, *a supplier may only deliver the
categories it has agreed to*, needs a table of agreements per supplier: a line of Simple is no place for
that, and a rule written as a string cannot be tested by itself.

### Concept

`direct:name` is a synchronous call to the route that starts there: the file route hands a whole feed to
`direct:feed`, and so can anything else in the service. A decision that needs configuration and more than
one line is a method of a Spring bean, and `when(method(bean, "name"))` makes it a predicate; Camel binds
the message header to the parameter annotated `@Header`, the body to the other. Recap in
[Study notes §2 · Reusable endpoints with `direct`, and complex deciders as beans](#2--reusable-endpoints-with-direct-and-complex-deciders-as-beans).

### Steps

1. **`TODO(lab-2.1)` The reusable way in: `direct:feed`.** In `SupplierFeedRoutes.java`, in the `otherwise` of
   the second choice of Lab 1, replace the importer's call and its log line with a call to the new endpoint
   and a line of the file's own:

   ```java
                           .to(FEED)
                           .log("Feed file ${file:name} from ${header.supplier}: ${header.feedSize} item(s) routed")
                   .end();
   ```

   Then, in the section "Lab 2", replace the comment `TODO(lab-2.1)` (leave the one of Lab 4 below it) with
   the route behind the endpoint. The importer's call moves here:

   ```java
           from(FEED)
                   .routeId(FEED_ROUTE_ID)
                   // Headers travel with the message, also into the routes it is sent to.
                   .setHeader(SUPPLIER, simple("${body.supplier}"))
                   .setHeader("feedSize", simple("${body.items.size}"))
                   .bean(importer, "importFeed(${body.supplier}, ${body.items})");
   ```

   `FEED` is the constant `"direct:feed"` at the top of the class; `SUPPLIER` is `"supplier"`. The file route
   can log `${header.feedSize}` because `direct:` runs the route on the same exchange: what it set is there
   when the call returns.

2. **`TODO(lab-2.2)` The decider.** In `FeedItemRules.java` (beside the routes), replace the TODO comment, the
   method and its `return false;`:

   ```java
       public boolean outsideAgreement(@Header(SupplierFeedRoutes.SUPPLIER) String supplier, SupplierFeedItem item) {
           List<String> agreed = supplier == null ? null : properties.agreements().get(supplier);
           if (agreed == null) {
               return false;
           }
           return item.categoryKey() == null || !agreed.contains(item.categoryKey());
       }
   ```

   and add two imports, `java.util.List` and `org.apache.camel.Header`:

   ```java
   import java.util.List;

   import com.shopcentral.catalog.FeedProperties;
   import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
   import org.apache.camel.Header;
   ```

   The method returns `boolean`, so Camel can use it as a predicate. The item is the body, bound by its type;
   the supplier is the header the feed's route sets. A supplier without an agreement may deliver everything:
   that is the rule the team gave, and the test checks it.

3. **`TODO(lab-2.3)` The item route asks the bean.** In the section below, replace the comment
   `TODO(lab-2.3)` (leave the one of Lab 4) with a route for one item:

   ```java
           from("direct:feed-item")
                   .routeId(ITEM_ROUTE_ID)
                   .setHeader("sku", simple("${body.sku}"))
                   .choice()
                       // A decision that needs configuration and more than one line is a method of a bean.
                       .when(method(rules, "outsideAgreement"))
                           .to("direct:feed-rejected")
                       .otherwise()
                           .to("direct:feed-accepted")
                   .end();
   ```

   Nothing sends items to this route yet (Lab 4's splitter will), and `direct:feed-accepted` has no route
   yet (Lab 3's multicast). Both are fine at start-up: a `direct:` endpoint without a consumer fails only when
   a message is sent to it.

4. **Enable the tests.** Delete `@Disabled("enable in Lab 2")`: on the class `ReusableEndpointsAndDecidersTest`,
   on `FeedFileRouteTest.everyLogLineOfOneFileCarriesThatFilesRequestId` and on
   `UnmarshallingTest.anXmlFileInTheInboxIsUnmarshalledTranslatedAndImported`. The first class keeps two
   method-level annotations, for Labs 3 and 4, and its import.

   ```
   ./mvnw test -pl catalog-service -am -Dtest='ReusableEndpointsAndDecidersTest,FeedFileRouteTest,UnmarshallingTest,ChoiceAndSimpleTest' -Dsurefire.failIfNoSpecifiedTests=false
   ```

5. **Restart catalog-service.**

### Verify

**The tests:**

```
[WARNING] Tests run: 5, Failures: 0, Errors: 0, Skipped: 1, Time elapsed: 16.19 s -- in com.shopcentral.catalog.camel.FeedFileRouteTest
[WARNING] Tests run: 4, Failures: 0, Errors: 0, Skipped: 2, Time elapsed: 0.055 s -- in com.shopcentral.catalog.camel.ReusableEndpointsAndDecidersTest
[WARNING] Tests run: 6, Failures: 0, Errors: 0, Skipped: 1, Time elapsed: 1.193 s -- in com.shopcentral.catalog.camel.UnmarshallingTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 5.832 s -- in com.shopcentral.catalog.camel.ChoiceAndSimpleTest
[INFO] Tests run: 20, Failures: 0, Errors: 0, Skipped: 4
[INFO] BUILD SUCCESS
```

Two tests of `ReusableEndpointsAndDecidersTest` ran, and they are the two halves of the lab:
`aFeedSentToTheDirectEndpointIsImportedWithoutAnyFile` sends a `SupplierFeed` to `direct:feed` with a
`ProducerTemplate`, no file anywhere, and finds the product in the catalogue when the call returns;
`theDeciderKnowsWhatEachSupplierHasAgreedToDeliver` constructs `FeedItemRules` with a `FeedProperties` of its
own and asks four questions, without Camel. The test that the *route* asks the bean waits for Lab 4: until
the splitter exists, no item reaches `supplier-feed-item` from a feed.

**The routes:** `curl http://localhost:8081/actuator/camelroutes` lists seven, each `"status":"Started"`,
`supplier-feed` and `supplier-feed-item` among them:

```
[{"id":"supplier-feed","uptime":"4s","uptimeMillis":4044,"properties":{…},"status":"Started"},{"id":"supplier-feed-item",…,"status":"Started"},…]
```

**A feed through the reusable endpoint:** `cp feeds/northfield.json feeds/inbox/`:

```
INFO  [feed-northfield-…] supplier-feed-file : Feed file northfield.json taken from the inbox (784 bytes)
INFO  [feed-northfield-…] c.s.c.f.a.SupplierFeedImporter : Supplier feed from northfield: 5 received, 0 created, 0 updated, 4 unchanged, 1 rejected
INFO  [feed-northfield-…] supplier-feed-file : Feed file northfield.json from northfield: 5 item(s) routed
```

The last line is the file route's, written after `direct:feed` returned, with two headers that the feed's
route set. The importer's line in between ran inside `supplier-feed`, on the same thread: it carries the
file's request id. The rejected item is the importer's own rule (it has no category `garden`); the agreement
rule is not asked yet.

### Watch out

- **Without `@Header`** Camel binds the body to the first parameter. Tried with a bean like this one: the
  `String supplier` received the item converted to text (`Item[sku=X-1, …]`), the item parameter was `null`,
  and the method answered without an error. Every parameter that is not the body gets its annotation.
- **`method(rules, "outsideAgreement")` names the method as a string.** A rename in the IDE does not change
  it; catalog-service then does not start: `Failed to create route … MethodNotFoundException: Method with
  name: outsideAgreement not found on bean`.
- **`No consumers available on endpoint: direct://feed-accepted`** if something sends an accepted item before
  Lab 3: correct, the route is not there yet.
- **The header is set in `supplier-feed`, not in the file route.** A test or a caller that sends straight to
  `direct:feed-item` must set `supplier` itself, as the tests of Lab 3 do.
- **`direct:` is a call, not a queue.** The file is moved to `feeds/done/` only when `direct:feed` has
  returned; an exception there fails the file.
- **The `FEED` constant and the `"direct:feed-item"` literal** are both fine; a constant pays when the name
  is used from another class, as the tests do with `SupplierFeedRoutes.FEED`.

### Challenge

`POST /api/supplier-feeds/{supplier}` (`SupplierFeedController`) still calls the importer directly, so a feed
sent over HTTP skips everything the routes will decide today. Make it go through `direct:feed` instead:
which Camel type does the controller need, how does it build the `SupplierFeed`, and what does it answer,
now that the route's result is a `FeedReport` only until Lab 4? Do not change the controller's tests'
expectations without saying why.

### In the real world

Splitting one route into a set of named `direct:` routes is the first refactoring of every Camel code base
that grows: one route per decision, a name that says what arrives, and a test per route. The bean decider is
the second: business rules leave the route DSL for plain classes with plain unit tests, and the routes are
left with *where*, not *why*. Teams that keep the rules in Simple strings find them again during an
incident, in a log line that says `false`.

## Lab 3 · Pipeline and multicast (20 min)

### Problem

An accepted item has to do two things: be imported, and leave a line in the audit log that names the
product and its category, for the catalogue team. Written as two steps in a row,
`.to("direct:feed-import").to("direct:feed-audit")`, the audit would receive what the import returned, a
`FeedReport`, and could no longer say which product it was. And the import itself is three steps whose order
matters: an item becomes a feed of one, the feed becomes a report, the report is logged.

### Concept

Every route is a pipeline: each step works on what the step before it left, and `.pipeline()` says so
explicitly. A multicast sends a copy of the same message to each of its endpoints, one after the other
unless `parallelProcessing()` is asked for; each branch gets the original, not its neighbour's result.
Parallel branches run on threads of Camel's pool, where the logging context has no request id. Recap in
[Study notes §3 · Pipeline and multicast](#3--pipeline-and-multicast).

### Steps

1. **`TODO(lab-3.1)` The import, as a pipeline.** In `SupplierFeedRoutes.java`, section "Lab 3", replace the
   comment `TODO(lab-3.1)`:

   ```java
           from("direct:feed-import")
                   .routeId("supplier-feed-import")
                   .pipeline()
                       .bean(translator, "feedOfOne")
                       .bean(importer, "importFeed(${body.supplier}, ${body.items})")
                       .log("Item ${header.sku} of ${header.supplier} imported: ${body.created} created, "
                               + "${body.updated} updated, ${body.unchanged} unchanged, ${body.rejected.size} rejected")
                   .end();
   ```

   Follow the body: a `SupplierFeedItem` arrives; `feedOfOne(@Header("supplier") String, SupplierFeedItem)`
   returns a `SupplierFeed`; `importFeed` returns a `FeedReport`; the log reads it. The same three steps
   without `.pipeline()` and `.end()` do the same thing.

2. **`TODO(lab-3.2)` The multicast.** Replace the comment `TODO(lab-3.2)`:

   ```java
           from("direct:feed-accepted")
                   .routeId("supplier-feed-accepted")
                   .multicast()
                       .to("direct:feed-import", "direct:feed-audit")
                   .end();
   ```

   `direct:feed-audit` is one of the starter's ready routes: it logs `ACCEPTED`, the SKU, the product's key
   and its category, all read from the body, which is still the item.

3. **Enable the tests.** Delete `@Disabled("enable in Lab 3")`: on the class `PipelineAndMulticastTest` (and
   its import), and on `ReusableEndpointsAndDecidersTest.everyStepOfTheFeedIsARouteWithAnEndpointOfItsOwn`.

   ```
   ./mvnw test -pl catalog-service -am -Dtest='PipelineAndMulticastTest,ReusableEndpointsAndDecidersTest' -Dsurefire.failIfNoSpecifiedTests=false
   ```

4. **Read the parallel form.** Open `PipelineAndMulticastTest.aPipelineHandsOnResultsAndAMulticastHandsOutCopies`.
   It builds three small routes of its own with the same two steps: a pipeline, a multicast, and a multicast
   with `.parallelProcessing()`, whose branches note the name of the thread they ran on.

### Verify

**The tests:**

```
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 9.444 s -- in com.shopcentral.catalog.camel.PipelineAndMulticastTest
[WARNING] Tests run: 4, Failures: 0, Errors: 0, Skipped: 1, Time elapsed: 0.087 s -- in com.shopcentral.catalog.camel.ReusableEndpointsAndDecidersTest
[INFO] BUILD SUCCESS
```

**Both branches of the multicast, in the test's log.** The first two tests send one item to
`direct:feed-item` with the header `supplier`, so they also pass Lab 2's decider (the item is in `men`,
which northfield may deliver). Search the build's output for the item's SKU (a random suffix per run):

```
INFO … [           main] [] supplier-feed-import : Item TIE-b562cc56 of northfield imported: 1 created, 0 updated, 0 unchanged, 0 rejected
INFO … [           main] [] feed-audit           : ACCEPTED northfield TIE-b562cc56: product 'feedtest-tie-b562cc56', category 'men'
```

Two lines, two routes, in the order of the multicast, and both on the test's own thread, `main`: a
sequential multicast runs its branches on the caller's thread. The audit line names the product, so it got
the item and not the report. `bothBranchesGetTheSameMessageNotEachOthersResult` asserts exactly that.
`aPipelineHandsOnResultsAndAMulticastHandsOutCopies` asserts the three forms: the pipeline ends with
`item + importer + audit`, the multicast's branches with `item + importer` and `item + audit`, and the
parallel branches ran on threads whose names contain `Multicast`, not on `main`.

**The routes:** after a restart of catalog-service, `/actuator/camelroutes` lists nine. No file reaches the
multicast yet; that is Lab 4's splitter.

### Watch out

- **`parallelProcessing()` and the request id.** This project's routes are sequential on purpose. In a
  parallel multicast the branches' log lines, and the route's lines after it, lost the file's request id: it
  lives in the logging context of the file consumer's thread (`[]` where `[feed-…]` should be). Next session
  comes back to the logging context.
- **The body after the multicast** is the last branch's result (the audit route's item), not the import's
  report. Nothing after the multicast uses it here; if something did, it would need an aggregation strategy.
- **A failing branch does not stop the other.** The import of an item can fail and the audit still logs
  `ACCEPTED` for it: Lab 4 shows it with a real file. `stopOnException()` would stop the multicast at the
  failure.
- **`to("direct:feed-import", "direct:feed-audit")` outside a multicast** is a pipeline: the audit would get
  the report. The two forms look almost the same.
- **The header `sku` is set in `supplier-feed-item`.** A test that sends straight to `direct:feed-import`
  gets `Item  of northfield imported` with an empty SKU.

### Challenge

Predict, then try in the test's own routes: with `.multicast().parallelProcessing()`, on which thread does
the step after `end()` run, and what changes with `.synchronous()` added? (Hint: the study notes have the
table; `${threadName}` in a `transform` is how the test finds out.) Then say in one sentence why the audit
of an accepted item would be wrong in parallel even if the logging context were fixed.

### In the real world

Multicast is the pattern behind "and also tell…": the audit trail, the search index, the cache that has to
be invalidated, the metrics. In production the sequential form is the safe default; parallel is chosen per
case, when the branches are slow, independent and stateless, and then thread-bound context (the MDC,
tracing spans, the security principal, a transaction) is propagated on purpose or not relied upon.
Distributed tracing libraries exist largely because of this kind of hand-over between threads.

## Lab 4 · Content-based routing and the splitter on the supplier feed (30 min)

### Problem

The routes behind `direct:feed-item` decide per item, but no item gets there: `direct:feed` still hands the
whole feed to the importer, so harbourline's parasol, in a category harbourline never agreed to deliver,
goes to the importer like everything else, and the radio, in a category that a person must look at first,
would be in the catalogue for shoppers to see. And the catalogue team cannot tell from the log what became
of a single item.

### Concept

A splitter sends one message per element of a list through the steps up to `end()`, each with a copy of the
original's headers and one element as its body; after `end()` the body is the original again. Together with
the content-based router behind it, each item is routed by what it says: the bean's question first, the
review categories second, `otherwise` last. Recap in
[Study notes §4 · Content-based routing and the splitter on the supplier feed](#4--content-based-routing-and-the-splitter-on-the-supplier-feed).

### Steps

1. **`TODO(lab-4.1)` The splitter.** In `SupplierFeedRoutes.java`, in the route `supplier-feed` of Lab 2,
   replace the last step, the importer's call `.bean(importer, "importFeed(${body.supplier}, ${body.items})");`,
   with the split, and delete the comment `TODO(lab-4.1)`:

   ```java
                   // The Splitter: one message per element of the list, each sent through the steps up to end().
                   .split(simple("${body.items}"))
                       .to("direct:feed-item")
                   .end();
   ```

   The two `setHeader` lines stay before it: every item's message gets copies of `supplier` and `feedSize`.
   The importer is now called only from `supplier-feed-import`, once per item.

2. **`TODO(lab-4.2)` The review branch.** In the route `supplier-feed-item` of Lab 2, add a second `when`
   between the bean's branch and `otherwise`, and delete the comment `TODO(lab-4.2)`:

   ```java
                           .to("direct:feed-rejected")
                       // One that fits into a line stays in the route: Simple's "in" over a list from properties.
                       .when(simple("${body.categoryKey} in '{{shopcentral.feed.review-categories}}'"))
                           .to("direct:feed-review")
                       .otherwise()
   ```

   The order is the order of the questions: an item outside the agreement is rejected even if its category
   is reviewed. `{{shopcentral.feed.review-categories}}` becomes `electronics,audio` when the route is built.

3. **Enable the last tests.** Delete `@Disabled("enable in Lab 4")`: on the class
   `SplitterAndContentBasedRoutingTest`, on `ReusableEndpointsAndDecidersTest.theRouteAsksTheBeanAndRejectsWhatIsOutsideTheAgreement`,
   on `FeedFileRouteTest.theSameFeedTwiceChangesNothingTheSecondTime` and on
   `UnmarshallingTest.anItemTheImporterRejectsDoesNotFailTheFile`, and the `Disabled` import in all four
   files: no `@Disabled` is left in the project.

   ```
   ./mvnw test -pl catalog-service -am -Dtest='SplitterAndContentBasedRoutingTest,ReusableEndpointsAndDecidersTest,FeedFileRouteTest,UnmarshallingTest' -Dsurefire.failIfNoSpecifiedTests=false
   ```

4. **Restart catalog-service.** Then drop the sample files one at a time, as below, and read the log after
   each. Keep a second terminal on the log: `tail -f logs/catalog-service.log`, or in PowerShell
   `Get-Content logs\catalog-service.log -Wait -Tail 20`.

### Verify

**The tests:**

```
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 1.339 s -- in com.shopcentral.catalog.camel.SplitterAndContentBasedRoutingTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.091 s -- in com.shopcentral.catalog.camel.ReusableEndpointsAndDecidersTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 7.379 s -- in com.shopcentral.catalog.camel.FeedFileRouteTest
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 2.552 s -- in com.shopcentral.catalog.camel.UnmarshallingTest
[INFO] BUILD SUCCESS
```

**The routes at start-up**, in `logs/catalog-service.log`:

```
Routes startup (total:9)
    Started feed-inbox-status (timer://feed-inbox)
    Started supplier-feed-file (file://feeds/inbox)
    Started supplier-feed (direct://feed)
    Started supplier-feed-item (direct://feed-item)
    Started supplier-feed-rejected (direct://feed-rejected)
    Started supplier-feed-review (direct://feed-review)
    Started supplier-feed-import (direct://feed-import)
    Started supplier-feed-accepted (direct://feed-accepted)
    Started supplier-feed-audit (direct://feed-audit)
```

**1. Three ways in one feed, XML.** `cp feeds/harbourline-autumn.xml feeds/inbox/` (Windows:
`copy feeds\harbourline-autumn.xml feeds\inbox\`). Every line carries the file's request id:

```
INFO  [feed-harbourline-autumn-100421] supplier-feed-file : Feed file harbourline-autumn.xml taken from the inbox (1242 bytes)
INFO  [feed-harbourline-autumn-100421] c.s.c.f.a.SupplierFeedImporter : Supplier feed from harbourline: 1 received, 1 created, 0 updated, 0 unchanged, 0 rejected
INFO  [feed-harbourline-autumn-100421] supplier-feed-import : Item KETTLE-RED of harbourline imported: 1 created, 0 updated, 0 unchanged, 0 rejected
INFO  [feed-harbourline-autumn-100421] feed-audit : ACCEPTED harbourline KETTLE-RED: product 'enamel-kettle', category 'kitchen'
INFO  [feed-harbourline-autumn-100421] c.s.c.f.a.SupplierFeedImporter : Supplier feed from harbourline: 1 received, 0 created, 1 updated, 0 unchanged, 0 rejected
INFO  [feed-harbourline-autumn-100421] supplier-feed-import : Item KETTLE-BLUE of harbourline imported: 0 created, 1 updated, 0 unchanged, 0 rejected
INFO  [feed-harbourline-autumn-100421] feed-audit : ACCEPTED harbourline KETTLE-BLUE: product 'enamel-kettle', category 'kitchen'
INFO  [feed-harbourline-autumn-100421] feed-audit : REVIEW harbourline RADIO-DAB: category 'audio' is reviewed before it enters the catalogue
INFO  [feed-harbourline-autumn-100421] c.s.c.f.a.SupplierFeedImporter : Supplier feed from harbourline: 1 received, 1 created, 0 updated, 0 unchanged, 0 rejected
INFO  [feed-harbourline-autumn-100421] supplier-feed-import : Item BOOK-LIGHT-HB of harbourline imported: 1 created, 0 updated, 0 unchanged, 0 rejected
INFO  [feed-harbourline-autumn-100421] feed-audit : ACCEPTED harbourline BOOK-LIGHT-HB: product 'lighthouse-guide', category 'books'
WARN  [feed-harbourline-autumn-100421] feed-audit : REJECTED harbourline PARASOL-2M: harbourline has no agreement for category 'garden'
INFO  [feed-harbourline-autumn-100421] supplier-feed-file : Feed file harbourline-autumn.xml from harbourline: 5 item(s) routed
```

Read it as the patterns: the **choice** of the file route took the XML branch (the translator made five
items out of four products); the **splitter** sent five messages, in the order of the file; the
**router** sent each one way, `ACCEPTED` three times, `REVIEW` once, `REJECTED` once; each accepted item
went through the **multicast**'s two branches, the import's three lines (the importer's, then the
**pipeline**'s own) and then the audit's. The second kettle is `updated`, not `created`: the first one made
the product, the second added its variant, in its own transaction. Then:

```
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8081/api/products/enamel-kettle      200
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8081/api/products/lighthouse-guide   200
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8081/api/products/harbour-radio      404
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8081/api/products/beach-parasol      404
```

(or the requests at the end of `catalog-service/http/camel.http`). `GET /api/products/enamel-kettle` in full:

```
{"key":"enamel-kettle","name":"Enamel Kettle","description":null,"brand":"Harbourline","categoryKey":"kitchen","status":"DRAFT","variants":[{"sku":"KETTLE-RED","name":"Red"},{"sku":"KETTLE-BLUE","name":"Blue"}],"categoryKeys":["kitchen"]}
```

The file is in `feeds/done/`; the radio is a file for a person, `feeds/review/harbourline-RADIO-DAB.json`:

```
{
  "productKey" : "harbour-radio",
  "name" : "Harbour Radio",
  "brand" : "Harbourline",
  "categoryKey" : "audio",
  "sku" : "RADIO-DAB",
  "variantName" : "DAB+"
}
```

**2. JSON, and the bean's rule.** `cp feeds/northfield.json feeds/inbox/`:

```
INFO  [feed-northfield-100523] supplier-feed-file : Feed file northfield.json taken from the inbox (784 bytes)
INFO  [feed-northfield-100523] c.s.c.f.a.SupplierFeedImporter : Supplier feed from northfield: 1 received, 0 created, 0 updated, 1 unchanged, 0 rejected
INFO  [feed-northfield-100523] supplier-feed-import : Item SHIRT-XL of northfield imported: 0 created, 0 updated, 1 unchanged, 0 rejected
INFO  [feed-northfield-100523] feed-audit : ACCEPTED northfield SHIRT-XL: product 'linen-shirt', category 'men'
…   the same three lines for SHIRT-M, JUMPER-M and JUMPER-L
WARN  [feed-northfield-100523] feed-audit : REJECTED northfield CHAIR-1: northfield has no agreement for category 'garden'
INFO  [feed-northfield-100523] supplier-feed-file : Feed file northfield.json from northfield: 5 item(s) routed
```

The garden chair no longer reaches the importer: the route rejects it, with the reason, before the
importer's own rule would have. `feeds/done/northfield.json`; `GET /api/products/wool-jumper` is `200` with
`JUMPER-M` and `JUMPER-L`, `GET /api/products/garden-chair` is `404`. The items are `unchanged` because the
file was imported in Lab 1; on a fresh database the first two lines would say `created` and `updated`.
`cp feeds/harbourline.xml feeds/inbox/` looks the same: four `ACCEPTED` (`PAN-24`, `PAN-28`, `LAMP-BRASS`,
`BOOK-COAST-PB`) and `REJECTED harbourline HEATER-1: harbourline has no agreement for category 'garden'`.

**3. A file that cannot be read.** `cp feeds/broken.json feeds/inbox/`:

```
INFO  [feed-broken-100535] supplier-feed-file : Feed file broken.json taken from the inbox (191 bytes)
ERROR [feed-broken-100535] o.a.c.p.e.DefaultErrorHandler : Failed delivery for (MessageId: …) at supplier-feed-file. Exhausted after delivery attempt: 1 caught: com.fasterxml.jackson.databind.JsonMappingException: Unexpected end-of-input: expected close marker for Object …
…
WARN  [feed-broken-100535] o.a.c.c.file.GenericFileOnCompletion : Rollback file strategy: … for file: GenericFile[broken.json]
```

The JSON branch of the choice threw in `unmarshal`; nothing was split. The file is in `feeds/error/`.

**4. Unsupported and empty.** `cp feeds/unsupported.csv feeds/empty.json feeds/inbox/`: the same lines as
in Lab 1, `No data format for a .csv feed: unsupported.csv is put aside` (into `feeds/error/`) and
`Feed file empty.json from northfield is empty: nothing to do` (into `feeds/done/`). The second choice kept
the empty feed away from `direct:feed`: there is no `0 item(s) routed` line.

**5. One item that cannot be stored.** `feeds/too-long-sku.json` has three items of one product; the second
has a SKU longer than the 64 characters of its column. `cp feeds/too-long-sku.json feeds/inbox/`:

```
INFO  [feed-too-long-sku-100543] supplier-feed-file : Feed file too-long-sku.json taken from the inbox (536 bytes)
INFO  [feed-too-long-sku-100543] c.s.c.f.a.SupplierFeedImporter : Supplier feed from northfield: 1 received, 1 created, 0 updated, 0 unchanged, 0 rejected
INFO  [feed-too-long-sku-100543] supplier-feed-import : Item CAPE-M of northfield imported: 1 created, 0 updated, 0 unchanged, 0 rejected
INFO  [feed-too-long-sku-100543] feed-audit : ACCEPTED northfield CAPE-M: product 'rain-cape', category 'men'
WARN  [feed-too-long-sku-100543] org.hibernate.orm.jdbc.error : Data truncation: Data too long for column 'sku' at row 1
ERROR [feed-too-long-sku-100543] o.a.c.p.e.DefaultErrorHandler : Failed delivery for (MessageId: …) at supplier-feed-import. Exhausted after delivery attempt: 1 caught: org.springframework.dao.DataIntegrityViolationException: could not execute statement [Data truncation: Data too long for column 'sku' at row 1] …
…
INFO  [feed-too-long-sku-100543] feed-audit : ACCEPTED northfield CAPE-L-THIS-SKU-IS-LONGER-THAN-THE-SIXTY-FOUR-CHARACTERS-THE-CATALOGUE-HAS-ROOM-FOR: product 'rain-cape', category 'men'
INFO  [feed-too-long-sku-100543] c.s.c.f.a.SupplierFeedImporter : Supplier feed from northfield: 1 received, 0 created, 1 updated, 0 unchanged, 0 rejected
INFO  [feed-too-long-sku-100543] supplier-feed-import : Item CAPE-XL of northfield imported: 0 created, 1 updated, 0 unchanged, 0 rejected
INFO  [feed-too-long-sku-100543] feed-audit : ACCEPTED northfield CAPE-XL: product 'rain-cape', category 'men'
WARN  [feed-too-long-sku-100543] o.a.c.c.file.GenericFileOnCompletion : Rollback file strategy: … for file: GenericFile[too-long-sku.json]
```

Read it slowly; it is the study notes' error tables in a real file. The second item's import failed. **The
multicast went on**: its audit branch still logged `ACCEPTED` for the item that was not stored. **The
splitter went on**: the third item was imported. Then the exception reached the file route, there is no
`item(s) routed` line, and the file is in `feeds/error/`, although two of its three items are in the
catalogue: `GET /api/products/rain-cape` has `CAPE-M` and `CAPE-XL`. Nothing was undone, because each item
was its own transaction. Next session gives the feed redelivery and a dead-letter folder for exactly this
item.

**The folders now:** `feeds/done/` has `empty.json`, `harbourline-autumn.xml`, `harbourline.xml`,
`northfield.json`; `feeds/error/` has `broken.json`, `too-long-sku.json`, `unsupported.csv`;
`feeds/review/` has `harbourline-RADIO-DAB.json`.

### Watch out

- **The order of the `when`s.** An `audio` item from northfield, which has no agreement for `audio`, is
  rejected, not reviewed: the first matching branch wins.
  `SplitterAndContentBasedRoutingTest.theFirstBranchThatMatchesTakesTheItem` holds it.
- **`in` takes one quoted, comma-separated list without spaces.** `review-categories: electronics, audio` in
  the YAML would make the list `'electronics, audio'`, and `audio` would no longer match.
- **`{{…}}` is resolved when the route is built.** Change `review-categories` in the configuration
  repository and `POST /actuator/refresh`: the refresh answers `["config.client.version","shopcentral.feed.review-categories"]`,
  and the route still accepts what it accepted before. Only a restart builds the route again.
- **After changing `config-repo/`, run `./config-repo.sh --reset`** (Windows: `.\config-repo.cmd --reset`)
  before the restart, or the config server still serves the old file. The tests read `config-repo/`
  directly and see the change at once, so green tests and an unchanged running service are no contradiction.
- **After `end()` of the split the body is the feed again**, not the last item: that is why the file route
  can still log `${header.supplier}` and why the log line of the empty feed would read `${body.supplier}`.
- **One importer call, and one transaction, per item.** A failing item does not undo the ones before it, and
  by default does not stop the ones after it.
- **`feeds/review/<supplier>-<sku>.json`** is overwritten by the next item with the same SKU; nothing reads it
  back yet. Releasing a reviewed item is not built.
- **The same file name twice** in `feeds/done/` overwrites the first. To import a file again, copy it again.

### Challenge

Make the feed stop at the first item that cannot be stored, and predict the log of `too-long-sku.json`
before you try: which lines of the third item disappear, and does the audit of the second item still
appear? Then make the multicast stop at a failing import too, so that an item is never audited as accepted
when it was not stored. Which of the two changes would the catalogue team want, and which would the
supplier? Undo both before Ship it: the tests describe today's behaviour.

### In the real world

Split, route, process each element is the shape of almost every batch integration: price files, stock
files, order exports, bank statements. The questions that matter in production are the ones this lab
raised: what happens to the elements before a failure (here: they stay), whether the batch stops or
continues (here: continues), whether the file is "done" when one element failed (here: no), and where the
failed element goes so that someone can see it (here: only the log, until next session). Answer them on
purpose, write them in the feature brief, and test them, because the defaults answered them for you.

## Ship it

1. **Everything as it should be left.** Nothing of a Challenge is left in `SupplierFeedRoutes`,
   `config-repo/` or `local-config-repo/`. If in doubt: `./config-repo.sh --reset` (Windows:
   `.\config-repo.cmd --reset`).

2. **The whole build from scratch**, with nothing skipped. On Windows stop the system first:

   ```
   ./mvnw clean verify                              (Windows: .\mvnw.cmd clean verify)
   ```

   ```
   [INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 144, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 99, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 63, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

3. **No leftovers.** Search the project for `TODO(lab-` and for `@Disabled`: none should be found.

4. **The running service, once more from a clean start.** `./stop.sh`, then
   `INFRA="mysql" START="config-server discovery-server catalog-service" ./run.sh --build` (Windows: `.\stop.cmd`,
   then the same `INFRA` and `START` and `.\run.cmd --build`), and `cp feeds/harbourline-autumn.xml feeds/inbox/`
   again: five `feed-audit` lines and `5 item(s) routed`.

5. **The acceptance criteria.** Walk the six of the [feature brief](#feature-brief) with your neighbour as
   reviewer. For criterion 3, the neighbour picks one item of each file and asks where it went and why.

6. **The documents.** `docs/camel.md`, sections 2 and 3, describe the routes you built and where each topic
   is; correct what does not match. `feeds/README.md` says what each sample file does.

7. **Commit**, if you work in Git: one commit per lab.

## Wrap-up: what you can now do

- Name the integration patterns of the book that a route uses, and find the DSL method for each.
- Route messages by their content with `choice`, `when` and `otherwise`, and know when `end()` and when
  `endChoice()` closes what.
- Read and write Simple: the body and its properties, headers, exchange properties, the file's name,
  functions, and the operators, and tell a property placeholder from a Simple expression.
- Cut a route into named, reusable `direct:` routes, and say when `seda:` or a broker is the better hand-over.
- Move a decision out of Simple into a Spring bean, bind its parameters with `@Header` and `@Body`, and test
  it without Camel.
- Tell a pipeline from a multicast by what each step receives, and say what parallel processing does to the
  thread, the logging context and a transaction.
- Split a batch into its elements, route each one, and say what happens to the others when one fails, with
  and without `stopOnException`, and what an aggregation strategy on a split would change.
- Read a feed's log as a story: which branch, which item, which route, in which order.

Three questions to take home: Which of your integrations treat a batch as one thing, so that one bad element
fails or passes the whole? Where in your routes is a business rule written as a string? And which of your
"also do this" steps would be wrong if it ran on another thread?

## Next session

**D8-S2 · Aggregation, dynamic routing and best practices.** The patterns are applied to the checkout, and
the routes are made fit for production. After the break the split feed is reassembled by an aggregator into
one summary per feed, with completion by size and by timeout; the checkout gets a preview built twice, as a
routing slip and as a dynamic router; and the routes get what a production route needs: configuration that
is read at the right moment, a stand-alone Camel application beside the Spring Boot one, a logging context
that survives threads, redelivery and a dead-letter folder for the item that cannot be stored, and a test
of a route with its endpoints replaced. Its starter is this session, finished, plus the code Session 2 pre-builds for its own labs.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `cannot find symbol: method when(…)` in the file route | A branch with `unmarshal()` or `bean()` is not closed with `.endChoice()` before the next `when`: Lab 1, step 2. |
| `cannot find symbol: method otherwise()` | An `.end()` inside a branch closed the choice too early. Use `.endChoice()` there; `.end()` comes once, after `otherwise`. |
| catalog-service does not start: `No language could be found for: feed-audit` | A `.log("feed-audit", "…")` with two strings: the first is read as a language. Use `.log(LoggingLevel.INFO, "feed-audit", "…")`. |
| catalog-service does not start: `Failed to create route … MethodNotFoundException: Method with name: … not found on bean` | The name in `method(rules, "…")` does not match the method in `FeedItemRules`. |
| catalog-service does not start: `Failed to start route … because: Multiple consumers for the same endpoint is not allowed: direct://feed` | Two `from(FEED)` in the class: the route of Lab 2 was added twice, or Lab 4's split was added as a new route instead of replacing the importer's call. |
| catalog-service does not start: `Unexpected token` or `does not accept … on the right hand side` | A Simple predicate without spaces around the operator, or with an unquoted literal: `${file:ext} == 'json'`. |
| A dropped file stays in `feeds/inbox/` | Its extension is not in the `include` filter (`.JSON` in capitals, `.txt`), or catalog-service is not the new JAR: restart it. Or it watches another folder: it was started from its module's folder and watches `catalog-service/feeds/inbox`. |
| Every file is imported whole, no `feed-audit` lines | Lab 4, step 1 is missing, or the running JAR is older: restart catalog-service. |
| `No consumers available on endpoint: direct://feed-accepted` | Lab 2's item route is there, Lab 3's multicast is not. Do Lab 3, or wait: nothing sends items before Lab 4. |
| Nothing is ever `REJECTED`: the garden chair and the parasol are `ACCEPTED` (and then rejected by the importer) | The decider never finds an agreement: the header `supplier` is not set (Lab 2, step 1), or `@Header` is missing in `FeedItemRules`, so `supplier` is null or the item's text. A supplier without an agreement may deliver everything. |
| Every item of a supplier is `REJECTED` | Its agreement in `config-repo/catalog-service.yml` does not list the category, or was changed in a Challenge: `./config-repo.sh --reset` and a restart. |
| The radio is imported, no `REVIEW` line | The review branch is after `otherwise` or missing (Lab 4, step 2); or the categories in the configuration contain spaces. |
| A change in `config-repo/catalog-service.yml` has no effect on the running service | `./config-repo.sh --reset` and a restart of catalog-service: `{{…}}` is read when the route is built, and the config server serves `local-config-repo/`. |
| `Item  of northfield imported` with no SKU | A test or a caller sent straight to `direct:feed-import`: the header `sku` is set in `supplier-feed-item`. |
| `PipelineAndMulticastTest` fails with `No consumers available on endpoint: direct://feed-item` | Lab 2, step 3 is missing. |
| Log lines without the request id (`[]`) in the feed's routes | A `parallelProcessing()` was added to the multicast or the split. Take it out. |
| `FeedFileRouteTest` or `UnmarshallingTest` fails with a log line that is not there | A method was enabled in an earlier lab than its annotation says: its expected line is the one of a later lab. Put the `@Disabled` back until that lab. |
| A test fails with `Could not find a valid Docker environment` | The Docker engine is not running, or Testcontainers cannot find it. With Colima, the build from a terminal finds it by itself (a Maven profile in the parent POM); for tests run from the IDE, set `DOCKER_HOST` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` as the comment in that profile says. |
| `./mvnw verify` fails on Windows: `Failed to delete …\target\catalog-service.jar` | The JAR is running. Stop catalog-service first. |
| PowerShell: Maven reports an unknown lifecycle phase such as `.failIfNoSpecifiedTests=false` | The `-D` argument was split at the dot. Put it in double quotes. |
| PowerShell: `curl` prints an object, or fails on `-o` | `curl` is an alias there. Use `curl.exe`, the `http/` file or Postman. |
| `docker compose up`: `port is already allocated` for 3306 | Another MySQL runs on the machine. `MYSQL_PORT=13306` in every terminal you use (PowerShell: `$env:MYSQL_PORT=13306`), then the run script. |
| A service does not start; its log ends with `Could not locate PropertySource and the fail fast property is set` | The config server is not running or was started after the service. `./stop.sh`, then the light start again. |
| Windows: `run.cmd` starts nothing, or `stop.cmd` leaves processes behind | The scripts were not tested on Windows. Use the by-hand way of [Before the session](#before-the-session); `jps -lm` lists what is running and `taskkill /PID <id> /F` ends one. Tell the trainer what the script printed. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the session is in the `solution` folder on the `solution` branch, but parts of it only work once every lab is done. The next session starts from its own starter, so nothing is lost. |

<!-- /portal:hands-on-lab -->
