# D1-S1 · The plain-Java backend and the Spring container

**The hand-written wiring becomes a Spring application.** Day 1 · Session 1 · 120 minutes · about 105 minutes
of labs · runs: the ShopCentral backend on port 8080

<!-- portal:study-notes -->

## 1 · The plain-Java backend and its wiring

### What the Spring Framework is

The Spring Framework is a Java library whose centre is a **container**: an object that creates the objects of
your application, hands each one the objects it needs, and manages their lives from start-up to shutdown.
Everything else in Spring (web MVC, data access, transactions, messaging) is built as objects that live in that
container, which is why the container is the first thing to understand.

Two terms describe what the container does.

| Term | Meaning |
|---|---|
| **Dependency injection (DI)** | A class does not look up or create what it needs. It declares it, usually as constructor parameters, and somebody outside the class passes it in. |
| **Inversion of control (IoC)** | The general idea behind DI: the framework calls your code and decides when objects are created, instead of your code calling `new` and deciding. |

Spring is not Spring Boot. The Framework is the container and the libraries around it. Spring Boot sits on top:
it chooses versions, configures the Framework for you from what is on the classpath, and runs an embedded server.
This session uses the Framework alone, with one dependency (`spring-context`), so that nothing is hidden. The
next session adds Boot, and you will know exactly what it does on your behalf.

The modules you meet first:

| Module | Gives you |
|---|---|
| `spring-core`, `spring-beans` | Bean definitions, the `BeanFactory`, injection |
| `spring-context` | The `ApplicationContext`, annotations, component scanning, events, lifecycle |
| `spring-aop` | Proxies, the mechanism behind `@Transactional` and friends |
| `spring-web`, `spring-webmvc` | HTTP and Spring MVC (Day 2) |
| `spring-jdbc`, `spring-tx`, `spring-orm` | Data access and transactions (Days 2 and 3) |

### Dependency injection without a framework

Dependency injection needs no framework. A class written like this is already doing it:

```java
public final class InvoiceService {

    private final CustomerDirectory customers;
    private final TaxTable taxes;

    public InvoiceService(CustomerDirectory customers, TaxTable taxes) {
        this.customers = customers;
        this.taxes = taxes;
    }
}
```

`InvoiceService` does not know which `CustomerDirectory` it gets: one backed by a database, one backed by a map
in a test. That is the whole benefit. A class that wrote `new JdbcCustomerDirectory(...)` inside itself could
only ever be tested with a database.

### The composition root

If no class creates its own dependencies, something else must. The **composition root** is the one place in an
application where every object is created and passed to the objects that need it. In a plain-Java application
it is a method full of `new`, usually called from `main`:

```java
CustomerDirectory customers = new InMemoryCustomerDirectory();
TaxTable taxes = new TaxTable(config.get("tax.country"));
InvoiceService invoices = new InvoiceService(customers, taxes);   // after the two it needs
InvoiceRoutes routes = new InvoiceRoutes(invoices);               // after the service
```

A composition root is honest: you can read the whole application in it. It also has costs, and they grow with
the application.

| What the composition root does by hand | What goes wrong as the code grows |
|---|---|
| Creates every object in dependency order | Adding one constructor parameter means finding the right line and the right place for it |
| Passes each object to every consumer | The same object is threaded through many calls; a missed one is a compile error at best |
| Chooses the implementation of each interface | The choice is buried in the middle of a long method |
| Assembles lists of collaborators (rules, handlers) | A new rule is two edits: the class, and the list |
| Calls `load()` or `start()` at the right moment | Forgetting the call compiles and starts; it fails at the first request |
| Stops things in the right order on shutdown | A hook per resource, each written by hand |

### What a container would do for us

A container takes over exactly these jobs. You stop writing *how* the objects are built and write *what* exists:
this class is a component, this method produces an object, this one needs that one. The container works out the
order, creates each object once, injects it wherever it is asked for, calls the lifecycle methods, and stops
everything in reverse order.

The rule to keep from the plain-Java version: **classes declare what they need in their constructor and know
nothing about who provides it.** A class written that way moves into a container with one annotation and can
still be created with `new` in a unit test. Classes that fetch their dependencies from a static registry, or
from the container itself, cannot.

## 2 · The container: configuration classes and component scanning

### Beans, bean definitions and the application context

| Term | Meaning |
|---|---|
| **Bean** | An object that the container created and manages. Nothing more: any class can be a bean. |
| **Bean definition** | The recipe for a bean: its class or factory method, its name, its scope, its dependencies. The container reads all definitions first and creates beans afterwards. |
| **`BeanFactory`** | The basic container interface: `getBean(...)`. |
| **`ApplicationContext`** | A `BeanFactory` plus what applications need: annotation processing, events, resource loading, lifecycle. This is the one you use. |

`AnnotationConfigApplicationContext` is the implementation that reads Java classes and annotations. Its life has
two phases, and many errors make sense once you know them:

```java
AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
context.register(ReportingConfiguration.class);   // phase 1: collect bean definitions
context.refresh();                                // phase 2: create every singleton, inject, initialise
ReportService reports = context.getBean(ReportService.class);
context.close();                                  // destroy the beans, in reverse order
```

`refresh()` either produces a complete application or throws. There is no half-started container: if one bean
cannot be created, the beans made so far are destroyed and the exception tells you which bean failed, and for
which dependency. Passing classes to the constructor (`new AnnotationConfigApplicationContext(A.class)`) does
`register` and `refresh` in one step.

There are two ways to give the container a bean definition, and an application uses both.

### Configuration classes and factory methods

A class annotated `@Configuration` is a source of bean definitions. Each method annotated `@Bean` is a
**factory method**: the container calls it once and keeps the result as a bean.

```java
@Configuration
public class ReportingConfiguration {

    @Bean
    ZoneId reportingZone() {                 // bean name: "reportingZone", type: ZoneId
        return ZoneId.of("Europe/London");
    }

    @Bean
    ReportClock reportClock(ZoneId zone) {   // parameters are injected like constructor parameters
        return new ReportClock(zone);
    }
}
```

- The bean's **name** is the method name, unless you give one: `@Bean("clock")`.
- The method's **parameters** are dependencies; the container resolves them by type.
- The body is plain Java. Anything you could write in a composition root, you can write here.
- `@Bean(initMethod = "open", destroyMethod = "shutdown")` names methods of the returned object to call after
  creation and at shutdown. It is how you give a lifecycle to a class you cannot annotate.

A `@Configuration` class is itself a bean, and the container subclasses it at run time (with CGLIB). The reason
is this pattern:

```java
@Bean ReportClock reportClock() { return new ReportClock(reportingZone()); }
```

Read as plain Java, `reportingZone()` would make a second `ZoneId`. The generated subclass intercepts the call
and returns the existing bean. Two consequences: a `@Configuration` class and its `@Bean` methods must not be
`final` or `private`, and the safer style is the one shown first, a method parameter, which needs no trick.

### Stereotypes and component scanning

The second way: annotate the class itself and let the container find it.

| Annotation | Says | Extra behaviour |
|---|---|---|
| `@Component` | This class is a bean | none |
| `@Service` | A component holding a use case | none; it documents the role |
| `@Repository` | A component that reaches a data store | persistence exceptions can be translated to Spring's `DataAccessException` hierarchy |
| `@Controller`, `@RestController` | A component handling web requests | picked up by Spring MVC (Day 2) |
| `@Configuration` | A component that holds `@Bean` methods | see above |

The last four are `@Component` with a more precise name: each is annotated with `@Component` itself, which is
how the scanner recognises them.

`@ComponentScan` on a configuration class tells the container to search a package and everything below it for
these annotations. With no argument, it searches the package of the class that carries it, which is why that
class normally sits in the root package of the application.

```java
@Configuration
@ComponentScan                      // this package and every package below it
public class ReportingConfiguration { }
```

A scanned bean's name is its simple class name with the first letter in lower case: `ReportService` becomes
`reportService`. Its dependencies are the parameters of its constructor.

### Which one to use

| Use a stereotype and scanning when | Use a `@Bean` method when |
|---|---|
| The class is yours | The class is not yours: a JSON mapper, a `Clock`, a client from a library |
| It has one obvious way to be built | It needs a value computed from configuration, or a choice between builders |
| One instance of the class is enough | You need two beans of the same class, configured differently |
| You are happy for the class to carry a Spring annotation | The class must stay free of framework annotations, such as a domain rule |

The rule: **scanning for the many ordinary classes, factory methods for the few that need a decision.** Both
produce the same thing, a bean definition, and beans from either source can depend on beans from the other.

### An object you already have

Sometimes the object exists before the container does: settings read from the command line, a connection handed
in by a test. `registerBean` offers it to the container as a bean:

```java
context.registerBean(Settings.class, () -> settingsReadEarlier);
```

## 3 · Injection: constructors, fields, qualifiers and collections

### How the container resolves a dependency

For each injection point (a constructor parameter, a `@Bean` method parameter, an `@Autowired` field or setter),
the container looks for beans **by type**. Auto-wiring is this lookup: you do not name the bean, you declare the
type you need.

```
candidates = every bean assignable to the declared type
   0 candidates  ->  fail: "No qualifying bean of type …"     (unless the point is optional)
   1 candidate   ->  inject it
   2 or more     ->  a @Qualifier on the point selects by name            -> inject
                     else exactly one candidate is @Primary               -> inject
                     else the parameter or field name equals a bean name  -> inject
                     else fail: "expected single matching bean but found 2: a,b"
```

Both failures happen at start-up, during `refresh()`, and the message names the bean being created, the
parameter, the type and the candidates. A Spring application that starts has a complete object graph.

### Constructor, setter and field injection

| Style | Looks like | Can the field be `final`? | Works with `new` in a test? |
|---|---|---|---|
| Constructor | parameters of the constructor | yes | yes: the compiler demands every dependency |
| Setter | `@Autowired void setX(X x)` | no | yes, if you remember to call it |
| Field | `@Autowired private X x;` | no | no: only reflection can set it |

```java
@Service
public class ShippingService {

    private final CarrierDirectory carriers;      // final: set once, safe to share between threads

    public ShippingService(CarrierDirectory carriers) {
        this.carriers = carriers;
    }
}
```

**Use constructor injection.** The reasons are practical:

- The object is complete when the constructor returns. There is no moment at which a dependency is `null`.
- The dependencies are visible in one place, and a constructor with eight parameters is a design smell you can
  see. Eight `@Autowired` fields look tidy and hide the same problem.
- The class works without Spring: a unit test writes `new ShippingService(fakeCarriers)`.
- A dependency cycle (A needs B, B needs A) fails at start-up with a clear message instead of half-working.

Field injection is shorter to type, and that is its only advantage. Created with `new`, the field stays `null`
and nothing warns you until the first call. You will read it in older code and in test classes; do not write it
in application code. Setter injection is for dependencies that are truly optional or need to be replaced later,
which is rare.

### When `@Autowired` is needed

- A class with **one constructor** needs no annotation: the container uses that constructor.
- A class with **several constructors** must mark the one the container should use with `@Autowired`. Without
  it the container looks for a no-argument constructor and fails with `No default constructor found`.
- Fields and setters are only injected if they carry `@Autowired`.
- `@Autowired(required = false)`, or a parameter of type `Optional<X>`, makes a dependency optional.

### Two beans of one type: `@Primary` and `@Qualifier`

When an interface has two implementations in the container, an injection point that asks for the interface is
ambiguous. There are two tools, used from opposite ends.

```java
@Component
@Primary                                   // the default answer for "a MessageSender"
class EmailSender implements MessageSender { }

@Component
class SmsSender implements MessageSender { }

@Service
class ReminderService {
    ReminderService(MessageSender sender,                               // EmailSender: it is @Primary
                    @Qualifier("smsSender") MessageSender urgent) { }   // by bean name
}
```

| Tool | Where it goes | Says |
|---|---|---|
| `@Primary` | on the bean | "When nobody says otherwise, use me." One decision for the whole application. |
| `@Qualifier("name")` | on the injection point | "Here, I want this one." A bean's name is its default qualifier. |

`@Qualifier` wins over `@Primary`. Use `@Primary` when one implementation is the normal one and the other is
special; use `@Qualifier` when each consumer genuinely needs a particular one. A third fallback exists: if the
parameter's name equals a bean's name, that bean is chosen. It works, and it breaks silently when somebody
renames the parameter, so say it with `@Qualifier`.

A bean is left out of the candidates for its own dependencies. A decorator that implements `MessageSender` and
takes a `MessageSender` does not receive itself while another candidate exists.

### Auto-wiring collections: a `List` and a `Map` of beans

Ask for a collection of a type, and the container injects **every** bean of that type.

```java
@Service
class ExportService {

    ExportService(List<ExportFormat> formats,              // every ExportFormat bean, ordered
                  Map<String, ExportFormat> byBeanName) {  // the same beans, keyed by bean name
    }
}
```

| Injection point | Receives | Order |
|---|---|---|
| `List<T>`, `T[]` | every bean of type `T` | by `@Order` (lower first) or the `Ordered` interface; beans without an order come last, in registration order |
| `Set<T>` | every bean of type `T` | not meaningful |
| `Map<String, T>` | every bean of type `T`, the key is the **bean name** | registration order; `@Order` does not apply |
| a constructor parameter, no bean of type `T` | an empty collection | |

This turns a list in the composition root into an **extension point**: a new implementation becomes a bean and
appears in every list and map of its type, with no edit to the class that consumes them. Strategy lookups
(`byBeanName.get(requestedFormat)`), chains of rules, validators and handlers are all built this way, and so is
much of Spring itself.

`@Order` goes on the class of a scanned component or on the `@Bean` method. It orders injected lists. It does
not change which bean is created first, and it does not choose between candidates for a single-bean injection.

`@Primary` and collections do not interact: a `List<T>` contains all the beans, primary or not.

## 4 · Scopes, and the stateful singleton

### What a scope is

A bean's **scope** answers one question: when somebody asks the container for this bean, do they get the object
somebody else already has, or a new one?

| Scope | One instance per | Available |
|---|---|---|
| `singleton` (the default) | container | always |
| `prototype` | request to the container: every `getBean` and every injection point | always |
| `request` | HTTP request | web applications |
| `session` | HTTP session | web applications |
| `application` | `ServletContext` | web applications |
| `websocket` | WebSocket session | web applications |

```java
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)     // the constant for "prototype"
class CsvReportBuilder { }
```

"Singleton" here means one per container, not the design pattern with a static field. Two containers in one JVM
(as in tests) have two instances.

### Why singletons must be stateless

A singleton bean is shared by every thread that handles a request. If it keeps data about the current piece of
work in a field, two requests write to the same field.

```java
@Service
class LabelPrinter {
    private final List<String> lines = new ArrayList<>();    // state of ONE job, in a shared object

    String print(Parcel parcel) {
        lines.add(parcel.address());      // request 2 arrives here while request 1 is still printing,
        return String.join("\n", lines);  // and even one request at a time, the list never empties
    }
}
```

The rule: **a singleton's fields hold its dependencies and its configuration, set once in the constructor.
State that belongs to one request lives in local variables, method parameters, or an object created for that
request.** Fields that are `final` and refer to other stateless singletons are safe. A mutable field in a
singleton needs a reason and a thread-safe type (a cache, a counter).

This bug does not show in a test that makes one call, and it does not throw. It produces wrong answers under
load, for somebody else's request.

### A prototype inside a singleton

Making the stateful class a prototype is half a fix. Injection happens **once**, when the consumer is created.
A singleton that takes a prototype bean as a constructor parameter receives one instance and keeps it for its
whole life: the prototype has become a singleton in all but name.

To get a new instance per use, the singleton must ask the container each time. There are four ways.

| Way | Looks like | Notes |
|---|---|---|
| `ObjectProvider<T>` | inject `ObjectProvider<CsvReportBuilder>`, call `getObject()` per use | the usual choice; explicit, easy to fake in a test |
| `jakarta.inject.Provider<T>` | the same idea from the standard API | needs the `jakarta.inject` dependency |
| `@Lookup` method | an abstract method the container implements | the class must be subclassable |
| Scoped proxy | `@Scope(value = "…", proxyMode = ScopedProxyMode.TARGET_CLASS)` | the container injects a proxy that finds the real instance per call; standard for `request` and `session` beans |

```java
@Service
class ReportService {
    private final ObjectProvider<CsvReportBuilder> builders;

    ReportService(ObjectProvider<CsvReportBuilder> builders) {
        this.builders = builders;
    }

    String monthly() {
        CsvReportBuilder builder = builders.getObject();   // a new prototype instance, every call
        return builder.header().rows().build();
    }
}
```

Often the honest answer is a fifth one: the stateful object does not need to be a bean. If it has no
dependencies of its own, `new CsvReportBuilder()` in a local variable is simpler than any of the above. Reach
for a prototype bean when the short-lived object itself needs injected collaborators.

One more difference: the container creates a prototype and hands it over. It does not keep a reference, so it
never calls the prototype's destroy callbacks.

## 5 · The bean lifecycle: callbacks, post-processors and what runs when

### The life of one bean

```
 container start-up (refresh)
 ─────────────────────────────────────────────────────────────────────────────
  1  read all bean definitions            (scanning, @Bean methods)
  2  for each singleton, dependencies first:
       a  constructor or factory method   dependencies are injected here
       b  @Autowired fields and setters
       c  BeanPostProcessor … BeforeInitialization
       d  @PostConstruct                  then InitializingBean.afterPropertiesSet,
                                          then @Bean(initMethod = …)
       e  BeanPostProcessor … AfterInitialization     (proxies are created here)
  3  every singleton exists
  4  SmartLifecycle.start()               lowest phase first
  5  ContextRefreshedEvent                the application is up

 container shutdown (close, or the JVM shutdown hook)
 ─────────────────────────────────────────────────────────────────────────────
  6  ContextClosedEvent
  7  SmartLifecycle.stop()                highest phase first
  8  for each singleton, in reverse order of creation (dependants before their dependencies):
       @PreDestroy, then DisposableBean.destroy, then @Bean(destroyMethod = …)
```

### Initialisation and destruction callbacks

An **initialisation callback** is for work that needs the injected dependencies but should not be in the
constructor: loading a cache, validating configuration, opening a file. A **destruction callback** releases what
the bean holds.

| Mechanism | Initialise | Destroy | Use when |
|---|---|---|---|
| Annotations | `@PostConstruct` | `@PreDestroy` | the class is yours; this is the default choice |
| `@Bean` attributes | `initMethod = "…"` | `destroyMethod = "…"` | the class is not yours |
| Spring interfaces | `InitializingBean` | `DisposableBean` | framework code; avoid in application classes |

`@PostConstruct` and `@PreDestroy` are in the package `jakarta.annotation`, from the artifact
`jakarta.annotation-api`; they are not part of the JDK.

```java
@Component
class ExchangeRates {
    private final RateClient client;
    private Map<String, BigDecimal> rates = Map.of();

    ExchangeRates(RateClient client) { this.client = client; }

    @PostConstruct
    void load() { rates = client.fetchAll(); }      // dependencies are present; nobody has this bean yet

    @PreDestroy
    void report() { /* flush, close, log */ }
}
```

Two guarantees make this safe. A bean is fully initialised **before** it is injected into another bean, so a
consumer never sees it without its `@PostConstruct` having run. And beans are destroyed in reverse order, so a
bean's `@PreDestroy` runs while its own dependencies are still alive.

For `@Bean` methods, the container also infers a destroy method: a public `close()` or `shutdown()` on the
returned object is called at shutdown without being named. A method with any other name is not.

### Starting and stopping: `SmartLifecycle`

`@PostConstruct` runs in the middle of start-up, while other beans are still being created. It is the wrong
place to begin accepting work: opening a port, starting a message listener, scheduling a job. A request could
arrive at an application that is only half built.

`SmartLifecycle` is for exactly that. Its `start()` runs once every singleton exists, and its `stop()` runs at
shutdown before any bean is destroyed.

```java
@Component
class InboxPoller implements SmartLifecycle {
    private volatile boolean running;

    @Override public void start() { running = true;  /* begin polling */ }
    @Override public void stop()  { running = false; /* stop polling, finish the current item */ }
    @Override public boolean isRunning() { return running; }
}
```

`getPhase()` orders several lifecycle beans: lower phases start earlier and stop later. The embedded web server
of Spring Boot, message listener containers and schedulers are all `SmartLifecycle` beans.

The rule: **prepare in `@PostConstruct`, accept work in `start()`, stop accepting work in `stop()`, release in
`@PreDestroy`.**

### Bean post-processors

A `BeanPostProcessor` is a bean that is shown every other bean, once before its initialisation callbacks and
once after, and may return the bean or a replacement.

```java
class TimingPostProcessor implements BeanPostProcessor {
    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        return bean;          // or a proxy that wraps it
    }
}
```

You will rarely write one. You use them constantly: `@Autowired`, `@PostConstruct` and `@PreDestroy` are each
implemented by a post-processor that the annotation-based context registers, and the proxies behind
`@Transactional`, `@Async` and `@Cacheable` are created in `postProcessAfterInitialization`. That last point
explains a classic surprise: the object injected into your class may be a proxy around the class you wrote.

Post-processors are created before ordinary beans, because they must be ready to process them. Keep their own
dependencies few.

### Closing the container

Destruction callbacks run only if the container is closed. `context.close()` does it; so does
`context.registerShutdownHook()`, which registers a JVM shutdown hook that closes the context when the process
receives a normal termination signal (Ctrl+C, `kill`, a container orchestrator stopping the process). A process
that is killed hard runs nothing, which is why `@PreDestroy` is for tidiness and never for correctness.

## Interview questions

1. **What is dependency injection, and what problem does it solve?**
   A class declares what it needs and receives it from outside instead of creating it. The class can then be
   tested with a fake, and the choice of implementation is made in one place.

2. **What is the difference between a `BeanFactory` and an `ApplicationContext`?**
   `BeanFactory` creates and looks up beans. `ApplicationContext` extends it with annotation processing,
   events, resource loading, lifecycle management and eager creation of singletons. Applications use the context.

3. **`@Component` or `@Bean`: when do you use each?**
   `@Component` (or `@Service`, `@Repository`) on classes you own, found by scanning. `@Bean` in a
   `@Configuration` class for classes you do not own, for objects that need configuration values or logic to
   build, and when you want two beans of one class.

4. **Why is a `@Configuration` class proxied, and what follows from it?**
   So that one `@Bean` method calling another receives the existing singleton instead of a new object. The class
   and its `@Bean` methods therefore cannot be `final` or `private`.

5. **Why is constructor injection preferred over field injection?**
   Dependencies can be `final`, the object is never half-initialised, the class can be built with `new` in a
   test, the dependency list is visible, and cycles fail at start-up.

6. **When is `@Autowired` required on a constructor?**
   Only when the class has more than one. With a single constructor the container uses it without the annotation.

7. **Two beans implement the same interface. What happens, and how do you fix it?**
   An injection point for the interface fails at start-up with `NoUniqueBeanDefinitionException` ("expected
   single matching bean but found 2"). Mark one bean `@Primary`, or put `@Qualifier("beanName")` on the injection
   point. `@Qualifier` wins when both are present.

8. **How do you inject every implementation of an interface?**
   Declare a `List<T>` (ordered by `@Order`) or a `Map<String, T>` (keyed by bean name). A new implementation
   joins without changing the consumer.

9. **What is the default scope, and what does it require of the class?**
   Singleton: one instance per container, shared by all threads. The class must hold no per-request state in
   its fields.

10. **You inject a prototype bean into a singleton. How many instances exist?**
    One per injection point, created when the singleton is created. To get a new one per use, inject an
    `ObjectProvider<T>` and call `getObject()`, or use `@Lookup` or a scoped proxy.

11. **In what order do the initialisation callbacks of a bean run?**
    Constructor, injection of fields and setters, post-processors before initialisation, `@PostConstruct`,
    `afterPropertiesSet`, the `initMethod`, post-processors after initialisation. `SmartLifecycle.start()` runs
    later, after all singletons exist.

12. **Why not open a server port in `@PostConstruct`?**
    Other beans are still being created at that moment. Use `SmartLifecycle.start()`, which runs when the whole
    container is ready, and `stop()`, which runs before beans are destroyed.

13. **What is a `BeanPostProcessor`? Name something implemented with one.**
    A bean that can inspect or replace every other bean around its initialisation. `@Autowired` and
    `@PostConstruct` processing, and the proxies for `@Transactional`.

14. **Is `@PreDestroy` called for prototype beans?**
    No. The container does not keep references to prototype instances, so it cannot destroy them.

15. **What does `registerShutdownHook()` do?**
    It closes the context when the JVM shuts down normally, so `stop()` and `@PreDestroy` callbacks run.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

The ShopCentral backend, with the same eleven tests green as when you opened it, and with its 60-line
composition root replaced by a Spring container:

- `ShopCentralApplication.start` is five lines; the objects are created by Spring from two configuration classes
  and twenty-one annotated classes.
- The discount chain is an injected `List<DiscountRule>`; a new rule joins by becoming a bean.
  `GET /api/pricing/discount-rules` shows the chain with its bean names.
- A stateful-singleton bug, made on purpose, seen in the API and fixed.
- The port opens after every bean is ready and closes first on shutdown.
- `docs/handwritten-register.md`: your list of everything this backend does by hand. Today retires the first
  seven lines; the rest of the course retires the others.

No route changes its behaviour today. That is the point: the application is the same, and who builds it is not.

## Feature brief

**As** the team that maintains ShopCentral, **we want** the objects of the backend created, wired and managed by
the Spring container, **so that** adding a class, a discount rule or a start-up step no longer means editing a
hand-written composition root, and so that Spring Boot can take over the remaining plumbing in the next session.

Acceptance criteria:

1. `./mvnw verify` is green with **45 tests and none skipped**.
2. The eleven tests of `ShopCentralApiTest` that were green at the start are unchanged and still green. Only the
   lines that start and stop the application differ.
3. `ShopCentralApplication` contains no `new` of an application class.
4. `GET /api/pricing/discount-rules` answers with `promotionRule`, `bulkQuantityRule`, `basketThresholdRule`, in
   that order.
5. The same quote posted twice gives the same total twice.
6. On Ctrl+C the log shows `ShopCentral stopped listening on port …` and then
   `… order events were published in this run`.
7. No class uses field injection, and no class asks the container for its dependencies.

How you work: one branch or one copy of the starter for the session, a green build after every lab, and a
commit after every lab if you use Git. Lab 4 breaks the application on purpose; you leave it fixed.

## Before the session

**You need** JDK 17 or newer and your IDE, as installed with the course's set-up guide. No Docker today.

**Open the starter.** Copy this session's `starter/` folder to a place of your own and open the copy in your IDE
as a Maven project (IntelliJ IDEA: *File → Open*, choose the folder; VS Code: *File → Open Folder*). Working in
a copy keeps `git pull` free of conflicts.

**Run the first build** in a terminal, in the folder that holds `pom.xml`:

| | macOS, Linux | Windows (PowerShell) |
|---|---|---|
| Build and test | `./mvnw verify` | `.\mvnw.cmd verify` |
| Run the application | `./mvnw -q compile exec:java` | `.\mvnw.cmd -q compile exec:java` |
| Run on another port | `./mvnw -q compile exec:java -Dserver.port=18080` | `.\mvnw.cmd -q compile exec:java "-Dserver.port=18080"` |
| Run one test class | `./mvnw test -Dtest=ContainerTest` | `.\mvnw.cmd test "-Dtest=ContainerTest"` |

In PowerShell, put every `-D…` argument in double quotes; without them PowerShell splits the argument at the dot.

The first build downloads Maven and the libraries, a few minutes on a slow connection. Expected at the end:

```
[INFO] Tests run: 45, Failures: 0, Errors: 0, Skipped: 22
[INFO] BUILD SUCCESS
```

The 22 skipped tests are today's work: four test classes in `src/test/java/com/shopcentral/spring/` and one
test in `ShopCentralApiTest` carry `@Disabled("enable in Lab N")`. Each lab's Verify step removes one.

**The port.** The application listens on 8080. If something else on your machine holds 8080, use
`-Dserver.port=18080` on the `exec:java` command only, as in the table, and change the `@host` line of the files
in `http/` to `@host = http://localhost:18080`. Do not set `SERVER_PORT` in your terminal and do not add
`-Dserver.port` to `./mvnw test` or `./mvnw verify`: the tests choose a free port themselves, and either setting
overrides that, so three tests fail with `Failed to start bean 'httpApiLifecycle'`.

**Finding your way.** The starter has `TODO(lab-x.y)` comments, x the lab and y the step. Your IDE lists them
(IntelliJ IDEA: *View → Tool Windows → TODO*; VS Code: search for `TODO(lab-`).

**For the trainer: the clock.** Lab minutes include the few minutes of teaching from the study notes that open
each lab.

| Time | Block |
|---|---|
| 09:10 | Opening: the system, the day, the feature brief (5) |
| 09:15 | Lab 1 (15) |
| 09:30 | Lab 2 (25) |
| 09:55 | Lab 3, first half: study notes §3, then steps 1 and 2, the two publishers (15) |
| 10:10 | **Break**, with the application green after Lab 3 step 2 |
| 10:25 | Lab 3, second half: steps 3 to 6 and Verify (15) |
| 10:40 | Lab 4 (15) |
| 10:55 | Lab 5 (20) |
| 11:15 | Ship it and wrap-up (10) |

The break falls inside Lab 3, at a point where everything compiles and runs. If the room is behind at 09:55,
take the break straight after Lab 2 and do Lab 3 in one piece after it.

## Lab 1 · The plain-Java backend: run it, read the composition root, write the register of what was built by hand (15 min)

### Problem

You have inherited a backend with no framework in it. Before changing how it is wired, you need to know what it
does and what its authors had to build themselves, because each of those things is something a framework will
offer to take over, today or later in the course.

### Concept

The starter is a plain-Java application: classes that take their dependencies as constructor parameters, and
one method, the composition root, that creates all of them in order. Recap in
[Study notes §1 · The plain-Java backend and its wiring](#1--the-plain-java-backend-and-its-wiring).

### Steps

1. **Run it.** In a terminal, in the starter folder:

   ```
   ./mvnw -q compile exec:java            (Windows: .\mvnw.cmd -q compile exec:java)
   ```

   Two log lines appear and the command keeps running:

   ```
   … InMemoryProductRepository : Loaded 10 products from seed/products.json
   … HttpApi : ShopCentral is listening on port 8080 with 10 routes
   ```

2. **Use it.** Send these requests from the files in `http/` (IntelliJ IDEA Ultimate and the VS Code REST Client
   run them in place), from Postman, or with curl (`curl.exe` in PowerShell):

   | Request | Where | Look for |
   |---|---|---|
   | `GET /api/stores` | `http/catalog.http` | two stores, `in` and `uk` |
   | `GET /api/products/cotton-kurta` | `http/catalog.http` | three variants |
   | `GET /api/products/no-such-product` | `http/catalog.http` | `404`, `application/problem+json` |
   | `POST /api/pricing/quotes` (the first quote) | `http/pricing.http` | three discounts, `"total":{"currencyCode":"INR","centAmount":789412}` |
   | `POST /api/orders` | `http/orders.http` | `201`, `Location: /api/orders/SC-1001` |

   After the order, the terminal shows:

   ```
   … order-events : OrderPlaced orderNumber=SC-1001 store=in email=asha@example.com total=789412 INR
   ```

   Stop the application with Ctrl+C.

3. **Read the composition root.** Open `src/main/java/com/shopcentral/ShopCentralApplication.java` and read
   `start`, top to bottom. Answer these as you go, aloud with your neighbour:

   - Why is `productRepository.load()` where it is? What happens if that line is deleted?
   - `orderEvents` is passed to `OrderService` twice. Why, and what are the two parameter types?
   - Where is it decided that the promotion rule runs before the basket-threshold rule?
   - `QuoteCalculator::new` is passed where an object might be expected. What does the comment say?
   - What must have happened before `api.start()`, and who makes sure of it?

4. **Write the register.** Open `docs/handwritten-register.md`. Three lines are filled in. Add at least nine
   more: things this code does by hand that you would expect a framework to do. Leave the last column empty.
   Look beyond `start`: `pom.xml`, `logback.xml`, and the packages `shared/config` and `shared/http`.

### Verify

Run the safety net for the whole session:

```
./mvnw test -Dtest=ShopCentralApiTest          (Windows: .\mvnw.cmd test "-Dtest=ShopCentralApiTest")
```

```
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 1
[INFO] BUILD SUCCESS
```

Eleven tests exercise the application over HTTP on a free port. They must stay green after every lab. Your
register has twelve or more lines; compare with your neighbour and add what you missed.

### Watch out

- `exec:java` runs the application inside Maven's own JVM, so Ctrl+C ends both. On Windows the terminal then
  asks `Terminate batch job (Y/N)?`; answer `Y`.
- The application keeps everything in memory. Order numbers start again at `SC-1001` on every run.
- Amounts are minor units: `789412` is INR 7,894.12.

### Challenge

In `start`, move the line `productRepository.load();` to just before `return api;`. Predict what compiles, what
starts and what the first request returns, then run `ShopCentralApiTest`. Put the line back. Which line of your
register does this demonstrate?

### In the real world

Applications without a container exist and are fine while they are small: command-line tools, AWS Lambda
functions, libraries. The composition root is a recognised pattern, and Spring does not replace the idea; it
automates it. What you wrote in the register is the list of reasons teams adopt a framework, and it is also a
checklist for judging one: for each line, do you know what the framework does instead, and can you find out
what it did when something goes wrong?

## Lab 2 · The container: `ApplicationContext`, `@Configuration` and `@Bean`, `@Component` and scanning (25 min)

### Problem

Every new class means editing `start`: find its dependencies, find the right line, pass the object on. The
method is the most-edited and most-conflicted in the code base, and its order is a constraint that only a reader
of all 60 lines can check.

### Concept

A Spring `ApplicationContext` builds the same objects from descriptions: `@Bean` factory methods in a
`@Configuration` class, and classes marked with `@Component`, `@Service` or `@Repository` that `@ComponentScan`
finds. It works out the order itself. Recap in
[Study notes §2 · The container](#2--the-container-configuration-classes-and-component-scanning).

### Steps

The plan: most classes become scanned components. Four things are not ready for that yet, because each needs
something a later lab teaches, so they are parked in `@Bean` methods, which can hold any plain Java:

| Parked in a `@Bean` method | Why it cannot simply be scanned | Retired in |
|---|---|---|
| the two order-event publishers | two beans of one type | Lab 3 |
| the pricing service and its chain | a list of rules, a calculator per quote | Labs 3 and 4 |
| the product repository | somebody must call `load()` | Lab 5 |
| starting and stopping the HTTP layer | must happen last, and first on shutdown | Lab 5 |

1. **`TODO(lab-2.1)`** In `src/main/java/com/shopcentral/ShopCentralConfiguration.java`, annotate the class.
   The imports are already in the file.

   ```java
   @Configuration
   @ComponentScan
   public class ShopCentralConfiguration {
   ```

2. **`TODO(lab-2.2)`** In the same class, add three factory methods:

   ```java
       @Bean
       JsonMapper jsonMapper() {
           return JsonMapper.builder().build();
       }

       @Bean
       Clock clock() {
           return Clock.systemUTC();
       }

       @Bean(initMethod = "start", destroyMethod = "stop")
       HttpApi httpApi(AppConfig config, JsonMapper json, List<Routes> routes) {
           HttpApi api = new HttpApi(config.getInt("server.port"), json);
           routes.forEach(group -> group.register(api));
           return api;
       }
   ```

   `JsonMapper` and `Clock` are not our classes, so they cannot carry a stereotype. `HttpApi` needs a value from
   the configuration. The `List<Routes>` parameter receives every bean that implements `Routes`; Lab 3 looks at
   that closely. `initMethod` and `destroyMethod` name the methods of `HttpApi` that the container calls after
   creating the bean and at shutdown.

3. **`TODO(lab-2.3)`** The two parked methods at the bottom of the class are written. Replace each TODO comment
   with the annotation it names:

   ```java
       // Parked here until Lab 5, which deletes this method again.
       @Bean(initMethod = "load")
       InMemoryProductRepository productRepository(JsonMapper json) {
           return new InMemoryProductRepository(json);
       }

       // Parked here until Lab 3, which deletes this method again.
       @Bean
       OutboxOrderEventPublisher orderEvents() {
           return new OutboxOrderEventPublisher(new LoggingOrderEventPublisher());
       }
   ```

4. **`TODO(lab-2.4)`** In `src/main/java/com/shopcentral/pricing/PricingConfiguration.java`, annotate the class
   and add one factory method. Its body is the pricing block of `ShopCentralApplication.start`: cut it from
   there and paste it here.

   ```java
   @Configuration
   public class PricingConfiguration {

       @Bean
       PricingService pricingService(PriceRepository prices, JsonMapper json, AppConfig config) {
           List<DiscountRule> discountChain = List.of(
                   new PromotionRule(PromotionSeed.load(json)),
                   new BulkQuantityRule(
                           config.getInt("shopcentral.pricing.bulk.minimum-quantity"),
                           config.getInt("shopcentral.pricing.bulk.percent")),
                   new BasketThresholdRule(
                           Map.of("INR", config.getLong("shopcentral.pricing.basket.minimum.INR"),
                                   "GBP", config.getLong("shopcentral.pricing.basket.minimum.GBP")),
                           config.getInt("shopcentral.pricing.basket.percent")));
           return new PricingService(prices, discountChain, QuoteCalculator::new);
       }
   ```

   Leave the `TODO(lab-3.3)` comment and the closing `}` below it as they are.

5. **`TODO(lab-2.5)`** Replace `ShopCentralApplication`. The whole file is now:

   ```java
   package com.shopcentral;

   import java.nio.file.Path;

   import com.shopcentral.catalog.feed.infrastructure.SupplierFeedFile;
   import com.shopcentral.shared.config.AppConfig;
   import org.springframework.context.annotation.AnnotationConfigApplicationContext;

   /**
    * ShopCentral on the Spring container. The composition root is gone: this class says where the description of the
    * application is ({@link ShopCentralConfiguration}) and Spring creates the objects, in the right order.
    *
    * <p>Run it: {@code ./mvnw -q compile exec:java}
    */
   public final class ShopCentralApplication {

       private ShopCentralApplication() {
       }

       public static void main(String[] args) {
           // The container closes itself when the JVM is asked to stop.
           start(AppConfig.load()).registerShutdownHook();
       }

       /** Builds and starts the container; {@code close()} on the result ends the application. */
       public static AnnotationConfigApplicationContext start(AppConfig config) {
           AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
           context.registerBean(AppConfig.class, () -> config);     // an object we already have, offered as a bean
           context.register(ShopCentralConfiguration.class);
           context.refresh();                                        // create, inject, initialise

           // Still by hand, until Lab 5: a supplier feed named in the configuration is imported once.
           String feedFile = config.get("shopcentral.feed.file");
           if (!feedFile.isBlank()) {
               context.getBean(SupplierFeedFile.class).importFile(Path.of(feedFile));
           }
           return context;
       }
   }
   ```

   `PricingConfiguration` is not registered here. It is in a package below `com.shopcentral`, and
   `@ComponentScan` finds `@Configuration` classes too.

6. **`TODO(lab-2.6)`** `start` now returns the container, so the safety net no longer compiles. In
   `src/test/java/com/shopcentral/ShopCentralApiTest.java`, change the field and the two methods that start and
   stop the application, and add the import. No assertion changes.

   ```java
   import org.springframework.context.ConfigurableApplicationContext;
   ```

   ```java
       static ConfigurableApplicationContext context;
       static Http http;

       @BeforeAll
       static void start() {
           context = ShopCentralApplication.start(AppConfig.load().with("server.port", "0"));
           http = new Http(context.getBean(HttpApi.class).port());
       }

       @AfterAll
       static void stop() {
           context.close();
       }
   ```

7. **Run it, and read the failure.** Start the application (`./mvnw -q compile exec:java`). It does not start.
   Find this in the first long line of the output:

   ```
   UnsatisfiedDependencyException: Error creating bean with name 'pricingService' defined in class path resource
   [com/shopcentral/pricing/PricingConfiguration.class]: Unsatisfied dependency expressed through method
   'pricingService' parameter 0: No qualifying bean of type 'com.shopcentral.pricing.price.domain.PriceRepository'
   available: expected at least 1 bean which qualifies as autowire candidate.
   ```

   The container tells you the bean it was creating, the parameter, and the type nobody provides. On your
   machine it may name a different bean first; the form is the same. Nothing implements `PriceRepository` as far
   as the container knows, because no class has a stereotype yet.

8. **`TODO(lab-2.7)`** Thirteen classes carry a comment `// TODO(lab-2.7): @Repository`, `@Service` or
   `@Component`. Replace each comment with the annotation it names and import it from
   `org.springframework.stereotype`.

   | Annotation | Classes |
   |---|---|
   | `@Repository` | `InMemoryStoreRepository`, `InMemoryCategoryRepository`, `InMemoryPriceRepository`, `InMemoryOrderRepository` |
   | `@Service` | `StoreService`, `ProductService`, `SupplierFeedImporter`, `OrderService` |
   | `@Component` | `StoreRoutes`, `ProductRoutes`, `PricingRoutes`, `OrderRoutes`, `SupplierFeedFile` |

   For example, in `catalog/store/application/StoreService.java`:

   ```java
   import org.springframework.stereotype.Service;

   @Service
   public final class StoreService {
   ```

   Not one constructor changes. These classes already declared what they need.

9. **Run it again.** The application starts, and `GET /api/products` answers as it did in Lab 1:

   ```
   … InMemoryProductRepository : Loaded 10 products from seed/products.json
   … HttpApi : ShopCentral is listening on port 8080 with 10 routes
   ```

   Stop it with Ctrl+C and read the last line. Nobody wrote a shutdown hook for it:

   ```
   … [SpringContextShutdownHook] c.s.shared.http.HttpApi : ShopCentral stopped listening on port 8080
   ```

### Verify

In `src/test/java/com/shopcentral/spring/ContainerTest.java`, delete the line `@Disabled("enable in Lab 2")`.
Read the six test names, then run it with the safety net:

```
./mvnw test -Dtest=ContainerTest,ShopCentralApiTest
(Windows: .\mvnw.cmd test "-Dtest=ContainerTest,ShopCentralApiTest")
```

```
[WARNING] Tests run: 12, Failures: 0, Errors: 0, Skipped: 1 … in com.shopcentral.ShopCentralApiTest
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0 … in com.shopcentral.spring.ContainerTest
[INFO] Tests run: 18, Failures: 0, Errors: 0, Skipped: 1
[INFO] BUILD SUCCESS
```

In your register, fill in the last column of line 1: *D1-S1 Lab 2: the container, scanning, `@Bean`*.

### Watch out

- **A missing stereotype is a start-up failure, not a compile error.** `No qualifying bean of type X` means:
  no class that implements `X` is a bean. Check the annotation, then check that the class is in a package below
  `com.shopcentral`.
- **`@ComponentScan` scans the test classes too** when tests run, because they are also under `com.shopcentral`.
  A helper class in a test that carried `@Component` would join the application in every test. The helper
  classes in today's tests carry no annotation and are registered by hand for that reason.
- **A `@Configuration` class cannot be `final`**: the container subclasses it. The scanned classes stay `final`;
  nothing subclasses them.
- `HttpApi` has `start()` and `stop()`. For `@Bean` methods Spring calls a `close()` or `shutdown()` method
  without being told, and no other. Without `destroyMethod = "stop"` the port would stay open until the JVM ends.
- With `-q`, Maven prints the stack trace of a failed start. The first line is the one to read; it is long, and
  the useful part is at its end.

### Challenge

In `ContainerTest`, add a test that prints `context.getBeanDefinitionNames()`. How many beans are there, which
ones did you not define, and what do you think the ones named `org.springframework.context.annotation.internal…`
do? (Study notes §5 has the answer.)

### In the real world

Spring Boot applications are built from exactly these parts: `@SpringBootApplication` contains
`@Configuration` and `@ComponentScan`, and Boot's auto-configuration is a large set of `@Configuration` classes
with `@Bean` methods for the classes that are not yours, such as the JSON mapper you just declared yourself.
Teams differ on how much to scan: some keep domain classes free of Spring annotations and declare them in
`@Bean` methods, as you did for the discount rules, and scan only the outer layers.

## Lab 3 · Injection: constructor or field `@Autowired`, `@Primary` and `@Qualifier`, a `List` and a `Map` of beans for the discount-rule chain (30 min)

### Problem

Two things in the configuration are still written by hand. The two publishers are nested in one factory method,
so the container knows only the outer one. And the discount chain is a list inside a factory method: a new rule
means editing that list, and nothing outside it can see which rules exist.

### Concept

The container injects by type. Two candidates for one injection point stop the start-up until `@Primary` or
`@Qualifier` decides; a `List<T>` or `Map<String, T>` parameter receives every bean of the type. With two
constructors, `@Autowired` marks the one to use. Recap in
[Study notes §3 · Injection](#3--injection-constructors-fields-qualifiers-and-collections).

### Steps

**The two publishers**

1. **`TODO(lab-3.1)`** Make both publishers beans of their own.
   - In `ShopCentralConfiguration`, delete the method `orderEvents()` with its comment, and the two imports it
     used.
   - In `order/order/infrastructure/LoggingOrderEventPublisher.java` and
     `order/order/infrastructure/OutboxOrderEventPublisher.java`, replace the TODO comment with `@Component`
     (import `org.springframework.stereotype.Component`).

   Start the application. It fails; read the end of the first line:

   ```
   … Error creating bean with name 'orderService' …: Unsatisfied dependency expressed through constructor
   parameter 4: No qualifying bean of type 'com.shopcentral.order.order.domain.OrderEventPublisher' available:
   expected single matching bean but found 2: loggingOrderEventPublisher,outboxOrderEventPublisher
   ```

   `OrderService` asks for an `OrderEventPublisher`, and there are two.

2. **`TODO(lab-3.2)`** Decide. In `OutboxOrderEventPublisher`:

   ```java
   import org.springframework.beans.factory.annotation.Qualifier;
   import org.springframework.context.annotation.Primary;
   import org.springframework.stereotype.Component;

   /** Keeps every event, then passes it on to the next publisher. */
   @Component
   @Primary
   public final class OutboxOrderEventPublisher implements OrderEventPublisher, OrderEventLog {

       private final OrderEventPublisher next;
       private final List<OrderPlaced> published = new CopyOnWriteArrayList<>();

       public OutboxOrderEventPublisher(@Qualifier("loggingOrderEventPublisher") OrderEventPublisher next) {
           this.next = next;
       }
   ```

   `@Primary` answers everybody who asks for "the" publisher. `@Qualifier` says which one this class wraps, by
   bean name. Start the application: it runs again. Run `ShopCentralApiTest` from your IDE: green.

> **Trainer:** the break (10:10 to 10:25) falls here. Everything compiles and the application runs.

**The discount chain**

3. **`TODO(lab-3.3)`** In `PricingConfiguration`, replace the method `pricingService(...)` by one factory method
   per rule. The class is now:

   ```java
   @Configuration
   public class PricingConfiguration {

       @Bean
       @Order(1)
       DiscountRule promotionRule(JsonMapper json) {
           return new PromotionRule(PromotionSeed.load(json));
       }

       @Bean
       @Order(2)
       DiscountRule bulkQuantityRule(AppConfig config) {
           return new BulkQuantityRule(
                   config.getInt("shopcentral.pricing.bulk.minimum-quantity"),
                   config.getInt("shopcentral.pricing.bulk.percent"));
       }

       /** Last: it looks at what remains after the other rules. */
       @Bean
       @Order(3)
       DiscountRule basketThresholdRule(AppConfig config) {
           return new BasketThresholdRule(
                   Map.of("INR", config.getLong("shopcentral.pricing.basket.minimum.INR"),
                           "GBP", config.getLong("shopcentral.pricing.basket.minimum.GBP")),
                   config.getInt("shopcentral.pricing.basket.percent"));
       }
   }
   ```

   Remove the imports that are now unused (`List`, `PricingService`, `QuoteCalculator`, `PriceRepository`). The
   rules stay plain domain classes with no Spring annotation; the method names are the bean names.

4. **`TODO(lab-3.4)`** `PricingService` is no longer made by a factory method, so it becomes a scanned bean. In
   `pricing/discount/application/PricingService.java`, annotate the class and add a second constructor above the
   existing one:

   ```java
   import org.springframework.beans.factory.annotation.Autowired;
   import org.springframework.stereotype.Service;

   /** Pricing's use cases, and the only way another module asks for a price. */
   @Service
   public final class PricingService {

       private final PriceRepository prices;
       private final List<DiscountRule> chain;
       private final Supplier<QuoteCalculator> calculators;

       /** The constructor Spring uses. The {@code List} holds every {@link DiscountRule} bean, in {@code @Order}. */
       @Autowired
       public PricingService(PriceRepository prices, List<DiscountRule> chain) {
           this(prices, chain, QuoteCalculator::new);
       }
   ```

   Keep the existing three-parameter constructor: the plain-Java tests use it. Leave the two `TODO(lab-4…)`
   comments for the next lab.

5. **`TODO(lab-3.5)`** In `pricing/discount/application/DiscountRuleDirectory.java`, annotate the class and
   replace the placeholder constructor:

   ```java
   import org.springframework.stereotype.Service;

   @Service
   public final class DiscountRuleDirectory {
   ```

   ```java
       public DiscountRuleDirectory(Map<String, DiscountRule> rulesByBeanName, PricingService pricing) {
           this.rulesByBeanName = rulesByBeanName;
           this.pricing = pricing;
       }
   ```

   The map arrives filled: every `DiscountRule` bean under its bean name.

6. **`TODO(lab-3.6)`** Show the chain. In `pricing/discount/api/PricingRoutes.java`:

   ```java
   import com.shopcentral.pricing.discount.application.DiscountRuleDirectory;
   ```

   ```java
       private final PricingService pricing;
       private final DiscountRuleDirectory rules;

       public PricingRoutes(PricingService pricing, DiscountRuleDirectory rules) {
           this.pricing = pricing;
           this.rules = rules;
       }
   ```

   and in `register`, in place of the TODO comment:

   ```java
           api.get("/api/pricing/discount-rules", request -> Response.ok(rules.inChainOrder()));
   ```

   You changed a constructor and edited no wiring code. The container reads the new parameter.

### Verify

Delete `@Disabled("enable in Lab 3")` in two places: on the class in
`src/test/java/com/shopcentral/spring/InjectionTest.java`, and on the test
`theDiscountRulesAreListedInChainOrderWithTheirBeanNames` in `ShopCentralApiTest.java`. Then:

```
./mvnw test -Dtest=InjectionTest,ShopCentralApiTest
(Windows: .\mvnw.cmd test "-Dtest=InjectionTest,ShopCentralApiTest")
```

```
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0 … in com.shopcentral.ShopCentralApiTest
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0 … in com.shopcentral.spring.InjectionTest
[INFO] Tests run: 18, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

Start the application and send `GET /api/pricing/discount-rules` (it is in `http/pricing.http`). The log now
says `11 routes`, and the answer is:

```json
[{"position":1,"beanName":"promotionRule","key":"promotion","description":"2 SKUs on promotion"},
 {"position":2,"beanName":"bulkQuantityRule","key":"bulk-quantity","description":"5% off a line of 3 or more"},
 {"position":3,"beanName":"basketThresholdRule","key":"basket-threshold","description":"10% off a basket that reaches the minimum"}]
```

Read two tests in `InjectionTest` before moving on: `aNewRuleBeanJoinsTheChainWithoutAnyClassBeingEdited`, and
`fieldInjectionWorksInTheContainerAndLeavesNullOutsideIt`, which is the case against field injection in six
lines. In your register, fill in the last column for the lines about passing objects on, choosing between two
implementations and assembling the chain.

### Watch out

- **Two constructors and no `@Autowired`**: the container does not guess. It looks for a constructor without
  parameters and fails with `Failed to instantiate [….PricingService]: No default constructor found`.
- **`@Order` orders the injected `List`. It does not order the `Map`**, and it does not change which bean is
  created first. `DiscountRuleDirectory` takes its order from the service's list for that reason.
- **A rule bean without `@Order` goes to the end of the chain**, behind the threshold rule that is meant to be
  last. Give every rule an order.
- This application would start without the `@Qualifier`: a bean is left out of the candidates for its own
  dependencies, so only the logging publisher remains for `next`. Keep it. On Day 7 a third publisher arrives,
  and the explicit name is what keeps this class wired to the right one.
- The key of the injected map is the **bean name** (`bulkQuantityRule`), not the rule's own key
  (`bulk-quantity`). Do not confuse the two when you look a rule up.

### Challenge

In `PricingConfiguration`, swap `@Order(2)` and `@Order(3)`. Post the first quote of `http/pricing.http` again.
The total was `789412`; what is it now, and which rule gave a different discount? (You should see `787164`.)
Then run `ShopCentralApiTest` and see which tests notice. Swap the numbers back.

### In the real world

Injected collections are how Spring applications stay open for extension: Spring MVC collects every
`HandlerInterceptor` and message converter this way, Spring Security its filters, and Camel, later in this
course, its routes. In your own code the pattern fits rule chains, validators, exporters keyed by format and
payment methods keyed by name. The trade-off is that the composition is no longer written down anywhere, which
is why an endpoint or a log line that shows the assembled chain, like `/api/pricing/discount-rules`, earns its
keep in production.

## Lab 4 · Scopes, and the stateful-singleton bug (15 min)

### Problem

`PricingService` still writes `QuoteCalculator::new`. A colleague tidies it: "everything else is a bean and
arrives through the constructor; the calculator should too." The change compiles, the application starts, the
first quote is right. You are going to make that change, see what it does, and fix it properly.

### Concept

Beans are singletons unless they say otherwise: one object, shared by every request. `QuoteCalculator` keeps the
lines of a quote in its fields, so it must not be shared. Prototype scope gives a new instance per request to
the container, but injection happens once; a singleton has to ask each time. Recap in
[Study notes §4 · Scopes](#4--scopes-and-the-stateful-singleton).

### Steps

1. **`TODO(lab-4.1)` Make the bug.** In `pricing/discount/application/QuoteCalculator.java`, replace the first
   TODO comment with `@Component` (import `org.springframework.stereotype.Component`). In `PricingService`,
   change the `@Autowired` constructor to take the calculator:

   ```java
       @Autowired
       public PricingService(PriceRepository prices, List<DiscountRule> chain, QuoteCalculator calculator) {
           this(prices, chain, () -> calculator);
       }
   ```

   Start the application. Send the **last** request of `http/pricing.http`, one book in GBP, **twice**:

   ```
   POST /api/pricing/quotes     {"currencyCode": "GBP", "lines": [{"sku": "BOOK-JAVA-PB", "quantity": 1}]}
   ```

   | | `lines` | `total.centAmount` |
   |---|---|---|
   | first answer | 1 | `999` |
   | second answer | 2 | `1998` |

   The second shopper is charged for the first shopper's book. Nothing was logged and nothing threw. Stop the
   application and run `ShopCentralApiTest`: at least one test fails, with a total that is too large.

2. **`TODO(lab-4.2)` Try the obvious fix.** In `QuoteCalculator`, replace the second TODO comment:

   ```java
   import org.springframework.beans.factory.config.ConfigurableBeanFactory;
   import org.springframework.context.annotation.Scope;
   import org.springframework.stereotype.Component;

   @Component
   @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
   public final class QuoteCalculator {
   ```

   Start the application and send the same request twice. The answers are the same as before: `999`, then
   `1998`. The calculator is a prototype, and `PricingService`, a singleton, was given one instance when it was
   created and has kept it.

3. **`TODO(lab-4.3)` Ask each time.** In `PricingService`, change the `@Autowired` constructor once more:

   ```java
   import org.springframework.beans.factory.ObjectProvider;
   ```

   ```java
       @Autowired
       public PricingService(PriceRepository prices, List<DiscountRule> chain,
                             ObjectProvider<QuoteCalculator> calculators) {
           this(prices, chain, (Supplier<QuoteCalculator>) calculators::getObject);
       }
   ```

   `quote(...)` already calls `calculators.get()` once per quote; that call now asks the container, and a
   prototype bean is created new for each request to the container.

### Verify

Delete `@Disabled("enable in Lab 4")` in `src/test/java/com/shopcentral/spring/ScopesTest.java`, then:

```
./mvnw test -Dtest=ScopesTest,ShopCentralApiTest
(Windows: .\mvnw.cmd test "-Dtest=ScopesTest,ShopCentralApiTest")
```

```
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0 … in com.shopcentral.ShopCentralApiTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0 … in com.shopcentral.spring.ScopesTest
[INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

Start the application and send the one-book quote twice: one line and `999` both times. In your register, fill
in the line about giving every quote its own calculator.

### Watch out

- **`@Scope("prototype")` alone changes nothing here.** It decides what the container does when asked; it does
  not make anyone ask more than once. `ScopesTest.aPrototypeInjectedIntoASingletonIsCreatedOnceForThatSingleton`
  shows it in a few lines.
- `ObjectProvider` is not a `java.util.function.Supplier`. `calculators::getObject` adapts it. Passing
  `calculators` straight on does not compile (`recursive constructor invocation`), because `this(calculators)`
  then calls the very constructor it is in.
- The bug is invisible to a test that asks for one quote. `QuoteCalculatorTest` has shown it since the starter,
  in plain Java, with one shared calculator: it was never a Spring problem, Spring's default just makes it easy.
- A request that fails half-way, after `addLine` and before `toQuote`, leaves its lines behind in a shared
  calculator. Stateful singletons fail in more ways than the obvious one.

### Challenge

Remove the bean altogether: no `@Component` and no `@Scope` on `QuoteCalculator`, and the `@Autowired`
constructor back to two parameters with `QuoteCalculator::new`. Which tests still pass, and which two fail and
why? Decide which version you would keep in your own project and be ready to say why, then restore step 3: the
next session starts from it.

### In the real world

The stateful singleton is one of the most common production defects in Spring applications: a "current user", a
"current request", a date formatter or a builder kept in a field of a `@Service`. It passes every test that runs
one request at a time and corrupts data under load. Code review is the defence: a non-final field in a singleton
bean needs a reason. Request-scoped and session-scoped beans, with scoped proxies, are how web applications
hold per-user state inside a container; for a short-lived helper with no dependencies, a local variable beats
any scope.

## Lab 5 · The bean lifecycle: callbacks, post-processors and what runs when (20 min)

### Problem

Three things still depend on somebody remembering them. The product repository is made in a factory method only
so that `load()` gets called. The supplier feed is imported by hand after `refresh()`, when the port is already
open. And the port is opened by the `initMethod` of one bean, at whatever moment the container happens to create
that bean, while others may still be on their way.

### Concept

The container calls a bean back at fixed moments: `@PostConstruct` when its dependencies are in place,
`SmartLifecycle.start()` when every singleton exists, `stop()` first at shutdown, then `@PreDestroy`. A
`BeanPostProcessor` is shown every bean as it becomes ready. Recap in
[Study notes §5 · The bean lifecycle](#5--the-bean-lifecycle-callbacks-post-processors-and-what-runs-when).

### Steps

1. **`TODO(lab-5.1)` `load()` becomes a callback.** In
   `catalog/product/infrastructure/InMemoryProductRepository.java`, replace the two TODO comments:

   ```java
   import jakarta.annotation.PostConstruct;
   import org.springframework.stereotype.Repository;
   ```

   ```java
   @Repository
   public final class InMemoryProductRepository implements ProductRepository {
   ```

   ```java
       @PostConstruct
       public void load() {
   ```

   In `ShopCentralConfiguration`, delete the method `productRepository(...)` with its comment, and its import.
   The class is found by scanning now, and nobody has to remember `load()`.

2. **`TODO(lab-5.2)` The feed import becomes a callback.** In
   `catalog/feed/infrastructure/SupplierFeedFile.java`, the method `importConfiguredFile()` is written. Replace
   its TODO comment with `@PostConstruct` (import `jakarta.annotation.PostConstruct`):

   ```java
       @PostConstruct
       void importConfiguredFile() {
   ```

   In `ShopCentralApplication.start`, delete the hand-written import of the feed, and at the top of the file
   the two `import` lines it needed (`Path`, `SupplierFeedFile`). The method is now:

   ```java
       public static AnnotationConfigApplicationContext start(AppConfig config) {
           AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
           context.registerBean(AppConfig.class, () -> config);     // an object we already have, offered as a bean
           context.register(ShopCentralConfiguration.class);
           context.refresh();                                        // create, inject, initialise, start
           return context;
       }
   ```

   The feed file needs the products to be loaded first. Nobody orders the two callbacks: `SupplierFeedFile`
   depends on the importer, which depends on the product repository, and a bean is initialised before it is
   handed to another.

3. **`TODO(lab-5.3)` The port opens last and closes first.** Complete
   `shared/http/HttpApiLifecycle.java`. The fields, the constructor and the imports are there:

   ```java
   @Component
   public class HttpApiLifecycle implements SmartLifecycle {

       private final HttpApi api;
       private final List<Routes> routes;

       public HttpApiLifecycle(HttpApi api, List<Routes> routes) {
           this.api = api;
           this.routes = routes;
       }

       @Override
       public void start() {
           routes.forEach(group -> group.register(api));
           api.start();
       }

       @Override
       public void stop() {
           api.stop();
       }

       @Override
       public boolean isRunning() {
           return api.isRunning();
       }
   }
   ```

   Then, in `ShopCentralConfiguration`, reduce the `httpApi` method to creating the object, and remove the
   imports of `List` and `Routes`:

   ```java
       /** The HTTP layer, not started yet: {@code HttpApiLifecycle} opens the port when every bean exists. */
       @Bean
       HttpApi httpApi(AppConfig config, JsonMapper json) {
           return new HttpApi(config.getInt("server.port"), json);
       }
   ```

4. **`TODO(lab-5.4)` A word on the way out.** In `OutboxOrderEventPublisher`, add a logger and, in place of the
   TODO comment, a destruction callback:

   ```java
   import jakarta.annotation.PreDestroy;
   import org.slf4j.Logger;
   import org.slf4j.LoggerFactory;
   ```

   ```java
       private static final Logger log = LoggerFactory.getLogger(OutboxOrderEventPublisher.class);
   ```

   ```java
       /** Called by the container on shutdown, before the publisher this one depends on is destroyed. */
       @PreDestroy
       void reportOnShutdown() {
           log.info("{} order events were published in this run", published.size());
       }
   ```

5. **`TODO(lab-5.5)` Watch the container work.** `shared/infrastructure/BeanInitializationLogger.java` is a
   `BeanPostProcessor` that is already written. Read it, then replace its TODO comment with `@Component`
   (import `org.springframework.stereotype.Component`). To see its output, add one line to
   `src/main/resources/logback.xml`, above `<root level="INFO">`:

   ```xml
     <logger name="com.shopcentral.shared.infrastructure" level="DEBUG"/>
   ```

   Start the application. Each bean of ours is reported as it becomes ready, dependencies before dependants, and
   the port opens after the last one:

   ```
   … BeanInitializationLogger : 1. appConfig is ready (AppConfig)
   … BeanInitializationLogger : 2. shopCentralConfiguration is ready (ShopCentralConfiguration$$SpringCGLIB$$0)
   … InMemoryProductRepository : Loaded 10 products from seed/products.json
   … BeanInitializationLogger : 3. inMemoryProductRepository is ready (InMemoryProductRepository)
   …
   … BeanInitializationLogger : 25. httpApi is ready (HttpApi)
   … BeanInitializationLogger : 26. httpApiLifecycle is ready (HttpApiLifecycle)
   … HttpApi : ShopCentral is listening on port 8080 with 11 routes
   ```

   Your numbers may differ in the middle: the order of scanning depends on the file system. What holds on every
   machine: `inMemoryProductRepository` before `productService`, `loggingOrderEventPublisher` before
   `outboxOrderEventPublisher`, and the `listening` line after the last `is ready`. Note line 2: the
   configuration class is a bean, and it is a generated subclass of the one you wrote.

   When you have read it, delete the `<logger …/>` line again; the next session does not want the noise.

### Verify

Delete `@Disabled("enable in Lab 5")` in `src/test/java/com/shopcentral/spring/BeanLifecycleTest.java`. Read
`theCallbacksOfOneBeanRunInAFixedOrder`: it is the lifecycle diagram of the study notes as a test. Then run:

```
./mvnw test -Dtest=BeanLifecycleTest           (Windows: .\mvnw.cmd test "-Dtest=BeanLifecycleTest")
```

```
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

Then the shutdown, in a terminal. Start the application, wait for the `listening` line, press Ctrl+C. The last
two lines, in this order:

```
… [SpringContextShutdownHook] c.s.shared.http.HttpApi : ShopCentral stopped listening on port 8080
… [SpringContextShutdownHook] c.s.o.o.i.OutboxOrderEventPublisher : 0 order events were published in this run
```

`stop()` first, so no new request arrives; then the destruction callbacks. In your register, fill in the lines
about calling `load()` and about starting last and stopping first.

### Watch out

- **`@PostConstruct` is `jakarta.annotation.PostConstruct`.** If your IDE offers a `javax.annotation` one from
  some other library, it is the wrong one for this Spring version. A callback that is not recognised is not an
  error: the method is simply never called.
- **Do not open the port in `@PostConstruct` or an `initMethod`.** It runs when that one bean is ready, not when
  the application is. You had exactly that between Lab 2 and now.
- A `BeanPostProcessor` sees a bean after its `@PostConstruct`, and only beans created after the post-processor
  itself. `BeanInitializationLogger` filters on the package, so `jsonMapper` and `clock` are not in its list;
  `quoteCalculator` is not either, because a prototype is not created at start-up.
- The destruction callbacks need a normal shutdown. Ctrl+C in a terminal is one. The stop button of an IDE may
  kill the process, and then neither line appears; use the terminal for this check.
- `@PreDestroy` is not called for prototype beans. A `@PreDestroy` on `QuoteCalculator` would never run.

### Challenge

Start the application with a feed file:

```
./mvnw -q compile exec:java -Dshopcentral.feed.file=feeds/northfield.json
(Windows: .\mvnw.cmd -q compile exec:java "-Dshopcentral.feed.file=feeds/northfield.json")
```

Find the line `Supplier feed from northfield: 5 received, 1 created, 2 updated, 1 unchanged, 1 rejected` in the
log, and check that `GET /api/products` now answers with eleven products. Is the feed line before or after the
`listening` line, and what guarantees that? Then override `getPhase()` in `HttpApiLifecycle` and find out from
the Javadoc of `SmartLifecycle` what its default is and why a server should start late.

### In the real world

Spring Boot's embedded web server, every message listener (JMS, Kafka) and every scheduler is a
`SmartLifecycle` bean, and graceful shutdown ("stop accepting requests, finish the ones in flight, then close
the connection pool") is this same ordering with a timeout. In a container platform the sequence starts with
the SIGTERM that Kubernetes or Docker sends, which is the JVM shutdown hook you registered. Keep
`@PostConstruct` methods fast and free of network calls where you can: they run during start-up, and a slow one
delays readiness for the whole application.

## Ship it

1. **The whole build**, with nothing skipped:

   ```
   ./mvnw verify                                  (Windows: .\mvnw.cmd verify)
   ```

   ```
   [INFO] Tests run: 45, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

2. **No leftovers.** Search the project for `@Disabled`: none should be found. Search for `TODO(lab-`: the only
   ones left are `lab-2.6` in `ShopCentralApiTest` and `lab-4.1` and `lab-4.3` in `PricingService`, which you
   left in place as the steps said; delete those comments now. Check that
   the `<logger …/>` line is gone from `logback.xml`.

3. **The acceptance criteria.** Walk the seven of the [feature brief](#feature-brief) with your neighbour as
   reviewer; open `ShopCentralApplication` and `ShopCentralConfiguration` side by side and count what is left.

4. **The register.** Lines 1 to 7 should now have an entry in the last column. The reference list, to compare
   with yours and to complete it; you will fill in the remaining lines as the course goes on:

   | # | Built by hand | Where | Handed over in |
   |---|---|---|---|
   | 1 | Creating every object, in dependency order | `ShopCentralApplication.start`: about 25 `new` | D1-S1 Lab 2: the container, scanning, `@Bean` |
   | 2 | Passing each object to the objects that need it | constructor arguments in `start` | D1-S1 Lab 3: constructor injection |
   | 3 | Choosing between two implementations of one interface | `new OutboxOrderEventPublisher(new LoggingOrderEventPublisher())` | D1-S1 Lab 3: `@Primary`, `@Qualifier` |
   | 4 | Assembling the discount chain and its order | `List.of(new PromotionRule(…), …)` | D1-S1 Lab 3: an injected `List`, `@Order` |
   | 5 | Giving every quote its own calculator | `QuoteCalculator::new` | D1-S1 Lab 4: prototype scope, `ObjectProvider` |
   | 6 | Calling `load()` before first use | `productRepository.load()` | D1-S1 Lab 5: `@PostConstruct` |
   | 7 | Starting last, stopping first | `api.start()`, the shutdown hook | D1-S1 Lab 5: `SmartLifecycle`, `@PreDestroy` |
   | 8 | Reading settings: file, system property, environment | `shared/config/AppConfig` | D1-S2 |
   | 9 | Choosing and aligning library versions | `pom.xml` properties | D1-S2 |
   | 10 | Creating the JSON mapper | `JsonMapper.builder().build()` | D1-S2 |
   | 11 | Configuring logging | `logback.xml` | D1-S2 |
   | 12 | Running it | `exec-maven-plugin` | D1-S2 |
   | 13 | The HTTP server, routing, path and query parameters | `shared/http/HttpApi`, `Request`, `Response` | D1-S2 |
   | 14 | JSON in and out of a handler | `Request.body`, `HttpApi.write` | D1-S2, D2-S1 |
   | 15 | Errors as problem documents | `shared/http/ProblemTranslator` | D2-S1 |
   | 16 | Checking a request body field by field | `if` statements in `OrderService`, `PricingService` | D2-S1 |
   | 17 | Keeping data | maps in the `InMemory*Repository` classes, `seed/*.json` | D2-S2 |
   | 18 | Importing a supplier feed | `SupplierFeedFile`, called once at start-up | Day 7 |
   | 19 | Telling others that an order was placed | `OrderEventPublisher`, a log line | Day 7 |

5. **Commit**, if you work in Git: one commit per lab is ideal, one for the session is fine.

## Wrap-up: what you can now do

- Explain dependency injection and a composition root without mentioning a framework, and say what a container
  adds.
- Start a Spring `ApplicationContext` by hand and read its start-up failures: which bean, which parameter,
  which type.
- Choose between a stereotype with scanning and a `@Bean` method, and say why.
- Use constructor injection by default, and say when `@Autowired` is required.
- Resolve two beans of one type with `@Primary` and `@Qualifier`, and inject every bean of a type as a `List`
  or a `Map`.
- Recognise a stateful singleton in review, and give a singleton a new collaborator per use with
  `ObjectProvider`.
- Put start-up and shutdown work in the right callback: `@PostConstruct`, `SmartLifecycle`, `@PreDestroy`.

Three questions to take into the break: Which lines of your register are still open? Which of today's
annotations changed what a class *does*, and which only told the container about it? And where in your own
project is there a mutable field in a singleton?

## Next session

**D1-S2 · Spring Boot: starters, auto-configuration and configuration.** The Spring application becomes a
Spring Boot application. Boot's parent and starters replace the version list in `pom.xml`;
`@SpringBootApplication` is taken apart into `@EnableAutoConfiguration`, `@ComponentScan` and `@Configuration`,
two of which you now know; auto-configuration provides beans you declared yourself today, and you delete them;
`application.yml`, profiles and `@ConfigurationProperties` replace `AppConfig`; and the application gets the web
starter and a MySQL connection. Its starter is this session, finished. Docker is needed from then on.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `./mvnw: Permission denied` (macOS, Linux) | The execute bit was lost in copying. `chmod +x mvnw`, or run `sh mvnw verify`. |
| The first build cannot download (`Could not transfer artifact`, `PKIX path building failed`) | A company proxy or HTTPS inspection. Follow *Company networks and proxies* in the course's [set-up guide](../../SETUP.md): the proxy goes in `~/.m2/settings.xml`, the company's root certificate into the JDK. |
| `Port 8080 cannot be opened` / `Address already in use` | Another process holds the port, often an earlier run that is still going. Stop it, or run with `-Dserver.port=18080` and change `@host` in the `http/` files. |
| PowerShell: Maven reports an unknown lifecycle phase such as `.port=18080` | The `-D` argument was split at the dot. Put it in double quotes: `"-Dserver.port=18080"`. |
| PowerShell: `curl` prints an object, or fails on `-H` | `curl` is an alias there. Use `curl.exe`, or the `http/` files, or Postman. |
| `No qualifying bean of type '…X' available: expected at least 1 bean` | No bean implements `X`. The class lacks its stereotype, is outside `com.shopcentral`, or its `@Bean` method lacks `@Bean`. |
| `expected single matching bean but found 2: a,b` | Two candidates. `@Primary` on one, or `@Qualifier("a")` at the injection point (Lab 3 step 2). |
| `Failed to instantiate […]: No default constructor found` | The class has two constructors and neither has `@Autowired` (Lab 3 step 4). |
| The application starts but `GET /api/products` answers `[]` | `load()` was not called: the factory method lost `initMethod = "load"` (Labs 2 to 4), or `load()` lacks `@PostConstruct`, or the import is `javax.annotation` (Lab 5). |
| No `listening` line appears, and the command may return at once | Nothing starts the HTTP layer: `httpApi` lost `initMethod = "start"` (Labs 2 to 4), or `HttpApiLifecycle` lacks `@Component` or `implements SmartLifecycle` (Lab 5). |
| `ShopCentralApiTest` fails with totals that are too large | The calculator is shared: you are between steps 1 and 3 of Lab 4. Finish step 3. |
| A test is reported as skipped that you meant to run | Its `@Disabled` line is still there. |
| The IDE marks `org.springframework…` imports red | The Maven project was not loaded. IntelliJ IDEA: *Maven → Reload All Maven Projects*; VS Code: *Java: Clean Java Language Server Workspace*. The terminal build is the truth. |
| No shutdown lines after stopping from the IDE | The IDE killed the process. Run from a terminal and press Ctrl+C. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the whole session is in the `solution` branch, but parts of it only work once every lab is done. The next session starts from its own starter, which is this session finished, so nothing is lost. |

<!-- /portal:hands-on-lab -->
