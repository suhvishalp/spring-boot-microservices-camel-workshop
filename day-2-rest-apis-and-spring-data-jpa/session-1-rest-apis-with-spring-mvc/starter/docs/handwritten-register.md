# The register of what was built by hand

Written in D1-S1 Lab 1 from the plain-Java backend. Each line is something `ShopCentralApplication` or the
`shared` package does itself, and where the course hands it to a framework.

| # | Built by hand in the plain-Java backend | Where | Handed over in |
|---|---|---|---|
| 1 | Creating every object, in dependency order | `ShopCentralApplication.start`: about 25 `new` | D1-S1 Lab 2: the container, scanning, `@Bean` |
| 2 | Passing each object to the objects that need it | constructor arguments in `start` | D1-S1 Lab 3: constructor injection |
| 3 | Choosing between two implementations of one interface | `new OutboxOrderEventPublisher(new LoggingOrderEventPublisher())` | D1-S1 Lab 3: `@Primary`, `@Qualifier` |
| 4 | Assembling the discount chain and its order | `List.of(new PromotionRule(…), …)` | D1-S1 Lab 3: an injected `List`, `@Order` |
| 5 | Giving every quote its own calculator | `QuoteCalculator::new` | D1-S1 Lab 4: prototype scope, `ObjectProvider` |
| 6 | Calling `load()` before first use | `productRepository.load()` | D1-S1 Lab 5: `@PostConstruct` |
| 7 | Starting last, stopping first | `api.start()`, the shutdown hook | D1-S1 Lab 5: `SmartLifecycle`, `@PreDestroy` |
| 8 | Reading settings: file, system property, environment | `shared/config/AppConfig` | D1-S2 Labs 2 and 3: the `Environment`, `@ConfigurationProperties` |
| 9 | Choosing and aligning library versions | `pom.xml` properties | D1-S2 Lab 1: Boot's parent and starters |
| 10 | Creating the JSON mapper | `JsonMapper.builder().build()` | D1-S2 Lab 2: Boot's auto-configured `JsonMapper` |
| 11 | Configuring logging | `logback.xml` | D1-S2 Lab 2: Boot's logging defaults |
| 12 | Running it | `exec-maven-plugin` | D1-S2 Lab 1: `spring-boot-maven-plugin`, the executable JAR |
| 13 | The HTTP server, routing, path and query parameters | `shared/http/HttpApi`, `Request`, `Response` | D1-S2 Lab 4: the web starter, Spring MVC |
| 14 | JSON in and out of a handler | `Request.body`, `HttpApi.write` | D1-S2 Lab 4, D2-S1 Lab 1: message converters |
| 15 | Errors as problem documents | `shared/http/ProblemTranslator` | D2-S1 Lab 4: `ProblemDetail`, one `@RestControllerAdvice` |
| 16 | Checking a request body field by field | `if` statements in `OrderService`, `PricingService` | D2-S1 Lab 4: Bean Validation |
| 17 | Keeping data | maps in the `InMemory*Repository` classes, `seed/*.json` | D2-S2: MySQL, Flyway, Spring Data JPA |
| 18 | Importing a supplier feed | `SupplierFeedFile`, called once at start-up | D7: a Camel file route |
| 19 | Telling others that an order was placed | `OrderEventPublisher`, a log line | D7: Camel to ActiveMQ and Kafka |
