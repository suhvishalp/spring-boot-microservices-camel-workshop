# D1-S2 · Spring Boot: starters, auto-configuration and configuration

**The Spring application becomes a Spring Boot application.** Day 1 · Session 2 · 110 minutes · about 100 minutes
of labs · runs: the ShopCentral application on port 8080, MySQL 8.4 on port 3306

<!-- portal:study-notes -->

## 1 · Why Spring Boot: the parent, starters and the application class

### What was still ours after the container arrived

A Spring container creates and wires the objects. Everything around it is still the team's work: choosing a
version for every library and keeping the versions compatible, declaring the infrastructure beans (a JSON
mapper, a web server, a connection pool, a transaction manager), reading settings from files and the
environment, configuring logging, and packaging the application so that it can be started.

None of that work is specific to one application. Spring Boot does it, in four parts:

| Part | What it takes over |
|---|---|
| Dependency management | One version number, Boot's own, decides the version of several hundred libraries that were tested together. |
| Starters | One dependency per capability ("web", "data access", "validation") brings the libraries that capability needs. |
| Auto-configuration | Boot declares the infrastructure beans a library needs, when the library is on the classpath and you did not declare them yourself. |
| The build plugin and `SpringApplication` | One executable JAR with an embedded server; one `main` method that reads the configuration, starts logging and creates the container. |

Boot is not a second framework and it generates no code. The container, the annotations and the bean lifecycle
are the Spring Framework's, unchanged. Boot is the set of decisions around them, made once and made
overridable.

### Setting up: the parent POM

A Maven project becomes a Spring Boot project by naming a parent:

```xml
<parent>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-parent</artifactId>
  <version>4.2.0</version>
  <relativePath/>
</parent>
```

The parent gives a project three things:

- **Managed versions.** It inherits from `spring-boot-dependencies`, a bill of materials with a
  `<dependencyManagement>` entry for every library Boot knows: Spring Framework, Jackson, Hibernate, Tomcat,
  the MySQL and Oracle drivers, JUnit, Testcontainers and several hundred more. A dependency in your POM then
  names a group and an artifact and no version.
- **Plugin settings.** The compiler runs with `-parameters` (Spring reads parameter names for injection and
  for binding), sources are UTF-8, the test and packaging plugins have versions, and the Spring Boot plugin
  is set up to repackage the JAR.
- **The `java.version` property**, which sets the compiler's release.

Upgrading Spring Boot is then one edit: the parent's version. A project that already has a company parent
imports `spring-boot-dependencies` in its own `<dependencyManagement>` with `<scope>import</scope>` instead;
it gets the versions and configures the plugins itself.

### Starters

A starter is a POM with no code. It lists the dependencies of one capability, so that an application asks
for the capability instead of for its parts.

| Starter | Brings |
|---|---|
| `spring-boot-starter` | The core: Spring's container, Boot itself and its auto-configuration, logging with Logback behind SLF4J, YAML support. Every other starter includes it. |
| `spring-boot-starter-jackson` | Jackson 3 and the auto-configuration of a `JsonMapper`. |
| `spring-boot-starter-webmvc` | Spring MVC, an embedded Tomcat, JSON. Called `spring-boot-starter-web` before Boot 4; Spring Initializr still lists it as "Spring Web". |
| `spring-boot-starter-validation` | Bean Validation with Hibernate Validator. |
| `spring-boot-starter-data-jpa` | A connection pool (HikariCP), `JdbcTemplate`, transactions, Hibernate and Spring Data JPA. No JDBC driver: the driver says which database. |
| `spring-boot-starter-test` | JUnit, AssertJ, Mockito, Spring's test support and Boot's. Test scope. |

Since Boot 4 each technology also has its own Boot module that holds its auto-configuration
(`spring-boot-jackson`, `spring-boot-webmvc`, `spring-boot-jdbc` and so on), and the starter brings that
module too. An application's classpath therefore holds only the auto-configuration of what it uses.

Run `mvn dependency:tree` to see what a starter brought. It is the fastest way to answer "where does this JAR
come from?".

### @SpringBootApplication taken apart

```java
@SpringBootApplication
public class InvoiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(InvoiceApplication.class, args);
    }
}
```

`@SpringBootApplication` is a composed annotation. It stands for three:

| Annotation | What it does | Without it |
|---|---|---|
| `@SpringBootConfiguration` | Is a `@Configuration`: the class may declare `@Bean` methods, and it is the one configuration class tests look for. | The class is not a source of beans. |
| `@ComponentScan` | Scans the package of this class and every package below it for `@Component`, `@Service`, `@Repository`, `@Controller` and `@Configuration` classes. | Only beans declared by hand exist. |
| `@EnableAutoConfiguration` | Imports Boot's auto-configuration classes, each guarded by conditions. | A plain Spring application with good dependency versions: no `JsonMapper`, no server, no `DataSource` unless you declare them. |

Two consequences follow from the scan rule:

- **The application class belongs in the root package.** `com.shopcentral.ShopCentralApplication` sees
  `com.shopcentral.catalog` and `com.shopcentral.pricing`. Put it in `com.shopcentral.app` and it sees
  neither, and nothing fails: the beans are simply absent.
- A library in another package (`org.acme.audit`) is never found by scanning. It has to be imported, or it
  has to be an auto-configuration. That is what starters of your own are for.

`@EnableAutoConfiguration` does not scan either. It reads a list: every JAR may contain a file
`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` that names configuration
classes, one per line. Boot collects the lists of all JARs on the classpath, and processes those classes
*after* your own configuration, so that their conditions can see what you declared.

### What SpringApplication.run does

`SpringApplication.run(InvoiceApplication.class, args)` is more than `new AnnotationConfigApplicationContext`:

1. It builds the `Environment`: command-line arguments, system properties, environment variables and the
   `application` files, in a fixed order of precedence.
2. It starts the logging system and prints the banner.
3. It chooses the container type from the classpath: a servlet web application if Spring MVC is there, a
   reactive one if only WebFlux is, a plain one otherwise.
4. It registers your class as the first configuration, refreshes the container (create, inject, initialise,
   start lifecycle beans) and registers a shutdown hook.
5. If the start fails, failure analyzers turn the exception into a description and an action, under
   `APPLICATION FAILED TO START`.
6. It calls every `ApplicationRunner` and `CommandLineRunner` bean and logs `Started … in … seconds`.

## 2 · Auto-configuration and opinionated defaults

### Conditions: how Boot decides

An auto-configuration is an ordinary configuration class whose beans are declared *under conditions*. This is
the shape of the one that provides the JSON mapper, reduced to its idea:

```java
@AutoConfiguration
@ConditionalOnClass(JsonMapper.class)                 // only if Jackson is on the classpath
public class JacksonAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean                         // only if the application has no JsonMapper of its own
    JsonMapper jacksonJsonMapper(JsonMapper.Builder builder) {
        return builder.build();
    }
}
```

| Condition | True when |
|---|---|
| `@ConditionalOnClass` / `@ConditionalOnMissingClass` | A class is, or is not, on the classpath. This is how adding a dependency switches a feature on. |
| `@ConditionalOnMissingBean` / `@ConditionalOnBean` | The container has no bean, or has a bean, of a type or name. This is how your own bean switches Boot's off. |
| `@ConditionalOnProperty` | A property has a value, or is absent. This is how a feature gets an on/off switch. |
| `@ConditionalOnWebApplication` / `@ConditionalOnNotWebApplication` | The application is a servlet or reactive web application, or is not. |
| `@ConditionalOnResource`, `@ConditionalOnJava`, `@ConditionalOnExpression` | A file exists, the JVM has a version, an expression is true. Rare in application code. |

The rule that makes this safe is the order: **your configuration is processed first, auto-configuration last.**
When `@ConditionalOnMissingBean` is evaluated, your beans are already known. That is why you never have to
"switch off" Boot's bean before declaring your own.

### Opinionated defaults

A default is a decision Boot made so that an application works before anyone configures it. The ones this
session meets:

| Area | Default | Changed with |
|---|---|---|
| Logging | Logback, console only, level `INFO`, one line format with time, level, process id, application name, thread and logger. | `logging.level.*`, `logging.pattern.*`, or a `logback-spring.xml` |
| JSON | One `JsonMapper`; dates as ISO-8601 text. | `spring.jackson.*` |
| Web server | Tomcat, port 8080, context path `/`, graceful shutdown. | `server.*` |
| Connection pool | HikariCP, at most ten connections. | `spring.datasource.hikari.*` |
| JPA | The dialect is detected from the connection; the schema is not touched on a real database (`ddl-auto` is `none`). | `spring.jpa.*` |

"Opinionated" means the defaults are chosen for a typical production service, not that they are fixed.
Every one of them has a property, and behind every property is a bean you can replace.

### Four ways to change what Boot configured

From the lightest to the heaviest:

1. **A property.** `spring.jackson.serialization.indent-output=true` keeps Boot's mapper and changes one
   feature of it. Prefer this: upgrades keep working.
2. **A customizer bean.** Boot calls every bean of a customizer type while it builds its own bean, for
   example a `JsonMapperBuilderCustomizer`. You change in code what no property covers, and Boot's bean stays.
3. **A bean of your own.** Declare a `JsonMapper` and `@ConditionalOnMissingBean` makes Boot's step back.
   You now own everything about that bean, including what Boot would have applied from `spring.jackson.*`.
4. **An exclusion.** `@SpringBootApplication(exclude = DataSourceAutoConfiguration.class)` or
   `spring.autoconfigure.exclude` removes a whole auto-configuration. Needed rarely: usually when a library
   is on the classpath for another reason and must not be configured.

### The conditions report

Boot records the outcome of every condition. Start an application with `--debug` (or `-Ddebug`, or
`debug=true`) and it prints the record as the `CONDITIONS EVALUATION REPORT`:

| Section | Lists |
|---|---|
| Positive matches | Auto-configurations and beans that were applied, with the condition that let them in. |
| Negative matches | Those that were not, with the condition that kept them out: a missing class, an existing bean, a property. |
| Exclusions | What you excluded. |
| Unconditional classes | Auto-configurations without conditions. |

Two lines of a real report:

```
JacksonAutoConfiguration#jacksonJsonMapper matched:
   - @ConditionalOnMissingBean (types: tools.jackson.databind.json.JsonMapper; SearchStrategy: all) did not find any beans (OnBeanCondition)

JacksonAutoConfiguration.XmlConfiguration:
   Did not match:
      - @ConditionalOnClass did not find required class 'tools.jackson.dataformat.xml.XmlMapper' (OnClassCondition)
```

The report answers the two questions auto-configuration raises: "why do I have this bean?" and "why do I
*not* have it?". Read it before guessing. `--debug` does not set your own loggers to `DEBUG`; it switches
on a selection of Boot's and Spring's.

## 3 · Customising configuration: property sources, profiles and typed properties

### Where a setting can come from

Boot collects settings from many sources into one `Environment`. When two sources have the same key, the
later one in this list wins:

1. Defaults set in code (`SpringApplication.setDefaultProperties`).
2. `application.properties` or `application.yml` inside the JAR.
3. The profile-specific files inside the JAR (`application-dev.yml`).
4. The same two kinds of file *outside* the JAR: in the working directory or its `config/` folder.
5. Environment variables.
6. Java system properties (`-Dserver.port=9000`).
7. Command-line arguments (`--server.port=9000`).
8. In tests: the properties of `@SpringBootTest(properties = …)`.

So a team ships sensible values in the JAR, and each environment overrides what differs, without rebuilding.
The JAR that was tested is the JAR that runs in production.

**Relaxed binding** lets one property be written in the style of its source:

| Source | Written as |
|---|---|
| YAML or properties file | `shopcentral.pricing.bulk.minimum-quantity` |
| Environment variable | `SHOPCENTRAL_PRICING_BULK_MINIMUMQUANTITY`: upper case, dots become underscores, dashes are removed |
| System property or argument | `-Dshopcentral.pricing.bulk.minimum-quantity=2` or `--shopcentral.pricing.bulk.minimum-quantity=2` |

A value may refer to another setting with a default: `jdbc:mysql://${MYSQL_HOST:localhost}:${MYSQL_PORT:3306}/catalog`.

### Properties or YAML

Both formats carry the same information; Boot reads either, and both if both exist (the `.properties` file
wins on a conflict, so do not keep both).

```properties
server.port=8080
shopcentral.pricing.basket.minimum.INR=500000
shopcentral.pricing.basket.minimum.GBP=6000
```

```yaml
server:
  port: 8080
shopcentral:
  pricing:
    basket:
      minimum:
        INR: 500000
        GBP: 6000
```

YAML shows structure and avoids repeating prefixes, which is why most services use it. Its price is that
indentation is syntax: two spaces per level, never tabs, and a key at the wrong depth is silently a
different key.

### Profiles

A profile is a name for "the things that differ in one situation": `dev`, `test`, `prod`, or a feature such
as `sale`. A profile does two things when it is active:

- The file `application-<profile>.yml` is read *in addition to* `application.yml` and wins over it. It
  contains only what differs.
- Beans annotated `@Profile("<profile>")` exist; without the profile they are not created.

Activate profiles from outside: `--spring.profiles.active=dev,sale`, or `SPRING_PROFILES_ACTIVE=dev`. Do not
set `spring.profiles.active` inside `application.yml`: the JAR would then decide where it runs.

Keep profiles few. A profile per environment for *settings* is normal. A profile that changes *which beans
exist* is a second application to test, so use it for a real variation, not for convenience.

### From @Value to @ConfigurationProperties

`@Value("${audit.retention-days}")` injects one setting into one place. It is fine for one or two values.
With more, its weaknesses add up: the key is a string repeated wherever it is needed, a typing mistake is
found at start-up at best, nothing checks the value, and nobody can see the whole configuration of a module
in one place.

`@ConfigurationProperties` binds a whole prefix to one typed object:

```java
@ConfigurationProperties("audit")
@Validated
public record AuditProperties(@Min(1) int retentionDays, @NotBlank String archiveBucket, Duration flushEvery) {
}
```

```yaml
audit:
  retention-days: 30
  archive-bucket: audit-archive
  flush-every: 30s
```

| | `@Value` | `@ConfigurationProperties` |
|---|---|---|
| Binds | One key | A prefix: nested objects, lists, maps |
| Types | Simple conversion | Also `Duration`, `DataSize`, enums, records |
| Relaxed binding | Limited | Full |
| Validation | None | Bean Validation with `@Validated`: an invalid value stops the start and the message names the property |
| Where the keys are written | Everywhere they are used | Once |

The object must be registered: `@EnableConfigurationProperties(AuditProperties.class)` on a configuration
class, or `@ConfigurationPropertiesScan` on the application class. A record is bound through its
constructor, so the object is immutable; `@DefaultValue("30")` on a component gives a default. Validation
needs `spring-boot-starter-validation` on the classpath.

Failing at start-up is the point. A discount of 150 per cent that stops the deployment costs a minute; the
same value found by a customer costs considerably more.

## 4 · Spring Initializr, the Maven build, the web starter and the data starter

### Spring Initializr

Spring Initializr, at `start.spring.io`, generates the skeleton of a Spring Boot project: you choose the
build tool, the language, the Boot version, the coordinates, the packaging, the Java version and the
dependencies, and download a ZIP. IntelliJ IDEA and VS Code offer the same service in their "new project"
dialogs. The **Explore** button shows the result without downloading it.

What it generates, for Maven:

| File | What it is |
|---|---|
| `pom.xml` | The parent `spring-boot-starter-parent`, `java.version`, one starter per chosen dependency with no versions, the matching test starters, the `spring-boot-maven-plugin`. |
| `mvnw`, `mvnw.cmd`, `.mvn/` | The Maven wrapper: the project builds without an installed Maven. |
| `src/main/java/…/DemoApplication.java` | A class with `@SpringBootApplication` and a `main` method, in the root package. |
| `src/main/resources/application.properties` | One line, the application's name. (Or `application.yaml`, if chosen.) |
| `src/test/java/…/DemoApplicationTests.java` | One test, `contextLoads`: the application starts. |
| `.gitignore`, `HELP.md` | Housekeeping. |

That is the whole of "Spring Boot set-up": there is no installation and no generator to keep. A project
created by hand with the same parent and the same starters is the same project. Use Initializr to start, and
to look up the right starter for a technology.

### The Maven build

**One version for everything.** The parent manages versions (topic 1). A project may override one by setting
its property, for example `<jackson.version>`; do that only for a reason, because the tested combination is
what you leave.

**The executable JAR.** `mvn package` first builds the ordinary JAR. The Spring Boot plugin's `repackage`
goal then wraps it:

```
shopcentral.jar
  META-INF/MANIFEST.MF          Main-Class: org.springframework.boot.loader.launch.JarLauncher
                                Start-Class: com.shopcentral.ShopCentralApplication
  org/springframework/boot/loader/…    the launcher
  BOOT-INF/classes/             your classes and resources
  BOOT-INF/lib/                 every dependency, as a JAR inside the JAR
```

`java -jar shopcentral.jar` runs the launcher, which builds a class loader over `BOOT-INF` and calls your
`main`. The web server is one of the libraries in `BOOT-INF/lib`: the application contains its server, not
the other way round. The ordinary JAR is kept beside it as `shopcentral.jar.original`.

| Command | What it does |
|---|---|
| `mvn spring-boot:run` | Compiles and runs the application from the project, without packaging. |
| `mvn package` | Tests, then the executable JAR in `target/`. |
| `mvn verify` | The same, plus integration checks; the command a build server runs. |
| `mvn spring-boot:build-image` | A container image, built without a Dockerfile. |

**A multi-module build.** One repository can hold several Maven modules built together:

```
pom.xml                  packaging pom; lists the modules; inherits Boot's parent
  billing-starter/       pom.xml with <parent> = the POM above; a library
  billing-app/           pom.xml with <parent> = the POM above; the application, depends on billing-starter
```

- The root POM has `<packaging>pom</packaging>` and a `<modules>` list. It builds nothing itself.
- Each module names the root as its `<parent>` and inherits everything: Boot's managed versions, properties,
  plugin settings.
- `mvn verify` in the root builds every module. Maven takes the order from the dependencies between the
  modules (the *reactor*), not from the order of the list.
- The root's `<dependencyManagement>` is where the project's own modules and further bills of materials get
  their versions, so that no module POM contains a version number.
- Only the application module applies the `spring-boot-maven-plugin`: a library must stay an ordinary JAR.

### The web starter

`spring-boot-starter-webmvc` brings Spring MVC, an embedded Tomcat and JSON support. With them on the
classpath Boot auto-configures:

- a Tomcat on `server.port`, started and stopped by a lifecycle bean;
- Spring MVC's `DispatcherServlet`, mapped to `/`, which sends each request to a controller method;
- message converters that turn method results into JSON and request bodies into objects, using the one
  `JsonMapper`;
- error handling, and the registration of every `Filter` bean with the server.

What remains to write is the part that is yours:

```java
@RestController
@RequestMapping("/api/ping")
public class PingController {

    @GetMapping("/{name}")
    public Map<String, String> ping(@PathVariable String name) {
        return Map.of("hello", name);
    }
}
```

`@RestController` makes the class a bean and says that return values are response bodies. `@GetMapping`
binds a method to `GET` and a path; `@PathVariable`, `@RequestParam` and `@RequestBody` bind its parameters.
There is no server to start, no route table and no JSON code. Day 2 looks inside this machinery.

### The data starter on MySQL

`spring-boot-starter-data-jpa` brings HikariCP, Spring's JDBC and transaction support, Hibernate and Spring
Data JPA. It brings **no driver**: the starter is database-neutral, and the driver you add says which
database it is.

```xml
<dependency>
  <groupId>com.mysql</groupId>
  <artifactId>mysql-connector-j</artifactId>
  <scope>runtime</scope>
</dependency>
```

```yaml
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/billing
    username: billing
    password: ${BILLING_DB_PASSWORD}
```

From three properties Boot auto-configures a chain of beans, each on a condition:

| Bean | Condition, in words |
|---|---|
| `DataSource` (a HikariCP pool) | A driver is on the classpath and `spring.datasource.url` is set. The driver class is derived from the URL. |
| `JdbcTemplate` | There is exactly one `DataSource`. |
| `EntityManagerFactory` (Hibernate) | Hibernate is on the classpath and there is a `DataSource`. The dialect is detected from the connection. |
| A transaction manager | There is an `EntityManagerFactory`. |
| Spring Data repositories | Interfaces that extend `Repository` exist below the application's package. |

Three things to know on the first day:

- **The database must be reachable at start-up.** Hibernate asks the connection which database it is talking
  to. An application whose database is down does not start; that is usually what you want.
- **`spring.jpa.open-in-view` is `true` by default**, which keeps a database connection for the whole web
  request, including the time the response is written. Boot logs a warning. Services set it to `false`.
- **`@Repository` classes are proxied** once Spring's transaction support is on the classpath: Spring wraps
  them to translate database exceptions into its own hierarchy. Boot's proxies are subclasses, so a
  `@Repository` class that is `final` fails at start-up: `Could not generate CGLIB subclass`.

A password never belongs in a file in the repository. A placeholder (`${BILLING_DB_PASSWORD}`) and an
environment variable are the minimum; Day 5 covers encrypted configuration.

## 5 · A starter of your own: auto-configuration from the inside

### When a starter is the right tool

Every service of a system needs some of the same things: a request id on each request, the same error
format, the same security set-up. Copying the classes into every service produces five versions within a
year. A shared library that each service must remember to `@Import` is forgotten in the sixth service.

A starter solves it the way Boot's own features are delivered: **add one dependency, get the behaviour**,
with the same guarantees: it applies only where it makes sense, it has a switch, and the application can
replace any part of it.

### The anatomy of a starter

| Part | Purpose |
|---|---|
| The code | The filter, the handler, the client: ordinary classes with no stereotype annotation. |
| A properties class | `@ConfigurationProperties` under the starter's own prefix. |
| An auto-configuration class | `@AutoConfiguration`, conditions on the class, conditional `@Bean` methods. |
| The imports file | `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`, naming the auto-configuration class. |
| The POM | Dependencies the starter needs; `optional` for those it only *supports*. |

```java
@AutoConfiguration
@ConditionalOnClass(MeterRegistry.class)
@ConditionalOnProperty(prefix = "acme.audit", name = "enabled", matchIfMissing = true)
@EnableConfigurationProperties(AuditProperties.class)
public class AuditAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    AuditRecorder auditRecorder(AuditProperties properties) {
        return new AuditRecorder(properties.retentionDays());
    }
}
```

and, in the imports file, one line:

```
org.acme.audit.AuditAutoConfiguration
```

The file is the whole mechanism. The starter's package is not below the application's, so component
scanning never sees it; Boot reads the file from every JAR and imports the classes it names. (Before Boot
2.7 the list lived in `META-INF/spring.factories`; Boot 3 stopped reading it for this purpose.)

By convention Boot's own starters are named `spring-boot-starter-<x>` and everyone else's
`<x>-spring-boot-starter`. Larger starters are split into an `autoconfigure` module with the code and a
`starter` module that is only a POM; a small one is a single module.

### Rules for writing auto-configuration

- **Every bean is `@ConditionalOnMissingBean`.** The application always has the last word.
- **Guard optional technology with `@ConditionalOnClass`** and mark the dependency `<optional>true</optional>`
  in the starter's POM, so that the starter does not force a web server on a batch job.
- **Give it a switch**: `@ConditionalOnProperty(…, matchIfMissing = true)` means "on, unless set to false".
- **No stereotypes, no scanning.** Classes in a starter carry no `@Component`. If an application did scan
  the starter's package, the beans would exist twice, without conditions.
- **Do not annotate the class `@Configuration`.** `@AutoConfiguration` replaces it and gives ordering
  attributes (`after`, `before`) relative to other auto-configurations.

### Testing an auto-configuration

A condition is logic, and logic needs a test. `ApplicationContextRunner` starts a small container in
milliseconds, once per variation:

```java
new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(AuditAutoConfiguration.class))
        .withPropertyValues("acme.audit.enabled=false")
        .run(context -> assertThat(context).doesNotHaveBean(AuditRecorder.class));
```

One test for each: it applies; it stays away without its technology; the switch works; the application's own
bean replaces the starter's. `WebApplicationContextRunner` does the same for a servlet web application.

## 6 · The data starter on Oracle, compared with MySQL

> **Not run in this course.** The course database is MySQL 8.4, and no lab or test uses Oracle. This topic
> is for teams whose services run on Oracle Database: it lists what changes, so that the rest of the course
> can be applied there. Check the details against the versions you use.

### What stays the same

The starter. `spring-boot-starter-data-jpa` is the same dependency, and the auto-configured chain is the
same: a HikariCP `DataSource` from `spring.datasource.*`, a `JdbcTemplate`, Hibernate, a transaction manager,
Spring Data repositories. Entities, repositories and `@Transactional` code do not change. What changes is the
driver, the URL, and everything that is SQL.

### Driver, URL and dialect

| | MySQL 8.4 | Oracle Database (19c, 23ai) |
|---|---|---|
| Driver dependency | `com.mysql:mysql-connector-j` | `com.oracle.database.jdbc:ojdbc11` (or `ojdbc17`) |
| Version | Managed by Boot | Managed by Boot |
| Driver class | `com.mysql.cj.jdbc.Driver`, derived from the URL | `oracle.jdbc.OracleDriver`, derived from the URL |
| URL | `jdbc:mysql://host:3306/catalog` | `jdbc:oracle:thin:@//host:1521/FREEPDB1` (a *service name* after the slash) |
| Older URL form | none | `jdbc:oracle:thin:@host:1521:ORCL` (a *SID* after the colon); still met in existing systems |
| Hibernate dialect | `MySQLDialect`, detected | `OracleDialect`, detected |
| What separates services | One *database* per service on one server | One *schema* per service, and in Oracle a schema is a *user* |

```xml
<dependency>
  <groupId>com.oracle.database.jdbc</groupId>
  <artifactId>ojdbc11</artifactId>
  <scope>runtime</scope>
</dependency>
```

```yaml
spring:
  datasource:
    url: jdbc:oracle:thin:@//${ORACLE_HOST:localhost}:${ORACLE_PORT:1521}/${ORACLE_SERVICE:FREEPDB1}
    username: ${ORACLE_USER:catalog}
    password: ${ORACLE_PASSWORD}
```

Do not set `spring.jpa.database-platform` or `hibernate.dialect`. Hibernate reads the product and version
from the connection and picks the dialect; the version-specific dialect classes that older material names
(`Oracle12cDialect`, `MySQL8Dialect`) no longer exist in current Hibernate.

### Sequences and auto-increment

This is the difference that reaches the entity classes.

| | MySQL | Oracle |
|---|---|---|
| Native key generation | `AUTO_INCREMENT` column | A *sequence*, a separate schema object; since 12c also identity columns (`GENERATED … AS IDENTITY`), which use a sequence underneath |
| JPA mapping | `@GeneratedValue(strategy = IDENTITY)` | `@GeneratedValue(strategy = SEQUENCE)` with a `@SequenceGenerator` |
| When Hibernate knows the id | After the `INSERT` | Before the `INSERT` |
| JDBC batching of inserts | Not possible with `IDENTITY` | Possible: ids are fetched in blocks (`allocationSize`) |

```java
// MySQL
@Id
@GeneratedValue(strategy = GenerationType.IDENTITY)
private Long id;

// Oracle
@Id
@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "product_seq")
@SequenceGenerator(name = "product_seq", sequenceName = "PRODUCT_SEQ", allocationSize = 50)
private Long id;
```

`allocationSize` must equal the sequence's `INCREMENT BY`, or ids collide or jump. MySQL has no sequences:
`SEQUENCE` (and `AUTO`) there make Hibernate imitate one with a table, which is slow and surprising, so name
`IDENTITY` on MySQL explicitly. `IDENTITY` also works on Oracle 12c and later, at the cost of insert
batching.

### SQL differences that surface in migrations and queries

| | MySQL | Oracle |
|---|---|---|
| Text | `VARCHAR(n)`, `TEXT` | `VARCHAR2(n CHAR)`, `CLOB` |
| Numbers | `INT`, `BIGINT`, `DECIMAL(p,s)` | `NUMBER(p,s)` |
| Boolean | `BOOLEAN` (a `TINYINT(1)`) | `NUMBER(1)`; a real `BOOLEAN` only from 23ai |
| Empty string | A value, different from `NULL` | **Is `NULL`**: `''` cannot be stored, and `NOT NULL` rejects it |
| A page of rows | `LIMIT 20 OFFSET 40` | `OFFSET 40 ROWS FETCH NEXT 20 ROWS ONLY` (12c and later) |
| Unquoted names | Case depends on the operating system | Stored in upper case |
| A select without a table | `SELECT 1` | `SELECT 1 FROM DUAL` (optional from 23ai) |

JPQL and Spring Data queries hide the paging and the types; native queries and migration scripts do not.
The empty-string rule is the one that changes behaviour: a `@NotNull String` that is `""` saves on MySQL
and fails on Oracle.

### Flyway differences

- **A database module per database.** Flyway's core does not contain the database support: MySQL needs
  `org.flywaydb:flyway-mysql`, Oracle needs `org.flywaydb:flyway-database-oracle`. Boot manages both versions.
- **The scripts are not portable.** `V1__catalog_schema.sql` for MySQL does not run on Oracle: types,
  identity columns and sequences differ. A system that supports both keeps a folder per database and sets
  `spring.flyway.locations=classpath:db/migration/{vendor}`.
- **Schemas instead of databases.** On Oracle Flyway works in the schema of the user it connects as, and keeps
  its `flyway_schema_history` table there. Creating the users (one per service) is an administrator's task,
  outside the migrations.
- **No transactional DDL on either.** Both databases commit before and after every DDL statement. A migration
  that fails at its third statement leaves the first two applied; write small migrations and repair by a
  new one.
- **PL/SQL.** A block (`BEGIN … END;`) ends with a line holding only `/`. SQL*Plus commands in scripts are
  not supported by the free edition.
- Check the Flyway edition against your Oracle version: support for older Oracle releases has at times been
  limited to the paid editions.

### Running Oracle Database Free in a container

Oracle Database Free is the no-cost edition (limited to 2 CPUs, 2 GB of memory and 12 GB of user data). It
has container images:

```bash
docker run -d --name oracle-free -p 1521:1521 \
  -e ORACLE_PASSWORD=change-me \
  -e APP_USER=catalog -e APP_USER_PASSWORD=catalog \
  gvenzl/oracle-free:23-slim
```

That is the widely used community image; it creates the application user, and the service name is
`FREEPDB1`. Oracle's own image is `container-registry.oracle.com/database/free`, with `ORACLE_PWD` for the
administrator password. Compared with the MySQL container of this course: the image is several times larger,
the first start takes a minute or more, and the container wants about 2 GB of memory. For tests,
Testcontainers has an `oracle-free` module that works with `@ServiceConnection` in the same way as the MySQL
one.

## Interview questions

1. **What does Spring Boot add to the Spring Framework?**
   Managed dependency versions, starters, auto-configuration of infrastructure beans, externalised
   configuration, and an executable JAR with an embedded server. The container itself is unchanged.

2. **What is `@SpringBootApplication`?**
   A composed annotation: `@SpringBootConfiguration` (a `@Configuration`), `@ComponentScan` (the class's
   package and below) and `@EnableAutoConfiguration`.

3. **Why does the application class belong in the root package?**
   Component scanning, and the base package for entities and repositories, start at its package. A class in
   a sibling package is not found, and nothing reports it.

4. **How does Boot find auto-configuration classes?**
   From `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` in every JAR on the
   classpath. They are not scanned. They are processed after the application's own configuration.

5. **What is a starter?**
   A dependency that brings the libraries of one capability, and usually the module with their
   auto-configuration. It contains little or no code.

6. **How do you replace a bean that Boot auto-configured?**
   Declare a bean of the same type: Boot's is `@ConditionalOnMissingBean` and steps back. If a property or a
   customizer is enough, prefer it, because Boot's other settings for that bean keep applying.

7. **A bean you expected is missing. What do you do first?**
   Start with `--debug` and read the conditions report: the negative match names the condition that failed.

8. **Which wins: `application.yml`, an environment variable or a command-line argument?**
   The argument, then system properties, then the environment variable, then files outside the JAR, then
   files inside it. Profile-specific files win over the general file at the same place.

9. **`@Value` or `@ConfigurationProperties`?**
   `@Value` for a single value. `@ConfigurationProperties` for a group: typed, bound once, nested, validated
   at start-up with `@Validated`, with full relaxed binding.

10. **What does a profile change?**
    Which profile-specific property files are read, and which `@Profile` beans exist. It is activated from
    outside, with `spring.profiles.active`.

11. **How is Boot's executable JAR different from an ordinary JAR?**
    It contains the application's classes under `BOOT-INF/classes`, every dependency as a nested JAR under
    `BOOT-INF/lib`, and a launcher that the manifest names as `Main-Class`; `Start-Class` names your class.

12. **Why does `spring-boot-starter-data-jpa` not include a JDBC driver?**
    The starter is the same for every database. The driver on the classpath, together with the URL, decides
    which database is used; the dialect is detected from the connection.

13. **What changes when a service moves from MySQL to Oracle?**
    The driver and the URL; key generation (sequences instead of auto-increment); the migration scripts and
    native SQL (types, paging, empty string is `NULL`); one schema per service instead of one database. The
    starter, the entities' business fields, repositories and transactions stay.

14. **What makes a class an auto-configuration of your own starter?**
    `@AutoConfiguration` on the class, its name in the imports file, conditions on the class and on every
    bean, and no component scanning of the starter's package.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

ShopCentral as a Spring Boot application:

- a build whose versions come from Spring Boot's parent, in two Maven modules, `shopcentral-app` and
  `shopcentral-starter`, producing one executable JAR;
- the hand-written settings reader, logging configuration, JSON mapper bean and HTTP layer **deleted**,
  because Boot provides them;
- typed, validated configuration with two profiles;
- the `/api` served by Spring MVC on an embedded Tomcat, and a proven connection to MySQL;
- a starter of your own that gives every request an id, in the response and on the log lines.

The catalogue, the prices and the orders stay in memory today. The database is connected and asked who it
is; Day 2 moves the catalogue into it.

| When | What |
|---|---|
| 11:40 | Opening: the register of what was built by hand, and the lines this session retires |
| 11:45 | Lab 1 (20) |
| 12:05 | Lab 2 (25) |
| 12:30 | Lab 3, steps 1 to 4 |
| **12:40** | **Break, 15 minutes.** It falls inside Lab 3: stop after step 4, where the build is green. |
| 12:55 | Lab 3, steps 5 and 6, and its Verify |
| 13:05 | Lab 4 (20) |
| 13:25 | Lab 5 (15) |
| 13:40 | Ship it, wrap-up |

In each lab the trainer first teaches the topic from the study notes for a few minutes; the lab minutes
include that.

## Feature brief

**As** the ShopCentral team, **we want** the application to run on Spring Boot, **so that** we stop
maintaining infrastructure code that every application needs and can add a web framework and a database by
adding a dependency.

Acceptance criteria:

1. `./mvnw verify` in the project root builds both modules; 7 tests pass in `shopcentral-starter` and 69 in
   `shopcentral-app`, none skipped.
2. `java -jar shopcentral-app/target/shopcentral.jar` starts the application on port 8080 and logs
   `Tomcat started on port 8080` and `Started ShopCentralApplication`.
3. Every route of the plain backend answers as before; `ShopCentralApiTest` passes with unchanged assertions.
4. `AppConfig`, `logback.xml`, the `jsonMapper` bean, the package `shared/http` and the four `*Routes` classes
   no longer exist.
5. With `--spring.profiles.active=sale` the discount chain has four rules, `saleRule` first. With
   `--shopcentral.pricing.bulk.percent=150` the application refuses to start and names the property.
6. `GET /api/system/database` answers with MySQL, its version, the database `catalog` and the five service
   databases.
7. Every response carries an `X-Request-Id` header, and a request's id is on its log lines.

## Before the session

Do these five steps before the session starts, in the break before it; they take about ten minutes, most of it
downloads. First stop the Session 1 application if it is still running (Ctrl+C in its terminal): it holds
port 8080, which this session needs.

**1. Copy the starter and open it.** Work in a copy, so that `git pull` never conflicts with your changes.
Keep the copy below your home folder and avoid spaces in the path. Then open the copied folder in your IDE as
a Maven project.

macOS and Linux:

```bash
cp -R starter ~/shopcentral-d1s2
cd ~/shopcentral-d1s2
```

Windows (PowerShell):

```powershell
Copy-Item -Recurse starter $HOME\shopcentral-d1s2
cd $HOME\shopcentral-d1s2
```

All commands of this guide are run in that folder. They are written for macOS and Linux; on Windows type
`.\mvnw.cmd` for `./mvnw` and `curl.exe` for `curl`, and where a command differs more than that, the guide
shows both. Instead of `curl` you can send the requests in the `http/` folder from your IDE.

**2. Start MySQL.** The application needs it from Lab 4; starting it now gives it time to create its
databases.

```bash
docker compose up -d --wait
docker compose exec mysql mysql -ushopcentral -pshopcentral -e "show databases"
```

Expected: `Container sbmc-mysql-1  Healthy`, and then a list that contains `catalog`, `inventory`,
`notification`, `orders` and `pricing`.

**3. Build the starter.**

```bash
./mvnw verify
```

Expected, after the downloads of the first run:

```
[INFO] Tests run: 45, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

**4. Download what the labs will add.** Labs 1, 3 and 4 add dependencies. One command fetches them all now,
so that no lab waits for a download:

```bash
./mvnw -f prebuilt/warm-up/pom.xml dependency:go-offline
docker pull testcontainers/ryuk:0.14.0
```

Expected: `BUILD SUCCESS` (allow a few minutes), and the image pulled. The image is a small helper that the
tests of Lab 4 use to remove their own MySQL container.

**5. Run the application once, the way Session 1 left it.**

```bash
./mvnw -q compile exec:java
```

Expected: `ShopCentral is listening on port 8080 with 11 routes`. Open `http://localhost:8080/api/stores`,
then stop the application with Ctrl+C.

**Other ports.** Every port can be changed with an environment variable, set in the terminal before the
command. Use the same value for Compose and for the application.

| Variable | Changes | Default |
|---|---|---|
| `SERVER_PORT` | the application's port | 8080 |
| `MYSQL_PORT` | MySQL's port on your machine: for `docker compose` and for the application | 3306 |
| `MYSQL_HOST`, `MYSQL_USER`, `MYSQL_PASSWORD` | the rest of the connection | `localhost`, `shopcentral`, `shopcentral` |

macOS and Linux: `export MYSQL_PORT=13306`. Windows: `$env:MYSQL_PORT=13306`. The variable lasts as long as
that terminal.

Set `SERVER_PORT` only in the terminal that *runs* the application. In the starter as it is, a `SERVER_PORT`
in the environment also reaches the tests of Session 1, which then all want that one port, and `./mvnw verify`
fails with `Failed to start bean 'httpApiLifecycle'`. From Lab 1 on the tests choose a free port whatever the
environment says.

**How the starter is arranged.** The starter is Session 1, finished: it builds and runs without Spring Boot.
Code that is needed today but is not the lesson is pre-built in `prebuilt/`, outside the source folders, so
that it does not take part in the build until its lab:

| Folder | Contains | Joins the project in |
|---|---|---|
| `prebuilt/lab-1` | The tests rewritten for Spring Boot's test support, the tests of Labs 1 to 3 (disabled), two classes switched from `AppConfig` to Spring's `Environment`, the skeleton of `PricingProperties` | Lab 1, step 2 |
| `prebuilt/lab-4` | The two POMs of the multi-module build, four controllers and the skeleton of the fifth, the exception handler, the database check, the tests on a MySQL container | Lab 4, step 2 |
| `prebuilt/lab-5` | The module `shopcentral-starter` with its filter and the skeleton of its auto-configuration, and its tests | Lab 5, step 1 |
| `prebuilt/warm-up` | The POM used in step 4 above | never |

Each of those labs has one command that *moves* its folder into the project. If the command does not work on
your machine, do the same by hand: open the lab's folder inside `prebuilt` in your file manager, select
everything in it, copy it, paste it into the project's root folder and choose *Replace* (or *Merge*) when
asked, then delete the lab's folder from `prebuilt`. Already in place: `compose.yaml`
with `docker/mysql/01-databases.sql`, `http/system.http`, and `SaleRule`. The five `InMemory…Repository`
classes lost the word `final`; Lab 4 says why.

`TODO(lab-x.y)` markers are in the order of the guide; `x.y` is lab and step.

## Lab 1 · Add Boot: the parent, starters, `@SpringBootApplication` taken apart into `@EnableAutoConfiguration`, `@ComponentScan` and `@Configuration` (20 min)

### Problem

Open `pom.xml`. Nine version properties, each chosen by hand and each a decision to repeat at every upgrade;
three plugins with their versions; a plugin whose only job is to run the `main` method. Open
`docs/handwritten-register.md`: lines 9 and 12 are this POM. And `ShopCentralApplication` still builds the
container itself.

### Concept

Spring Boot's parent POM manages the versions, starters bring the libraries of a capability, and
`@SpringBootApplication` is three annotations in one: a configuration class, a component scan from its
package, and auto-configuration. `SpringApplication.run` builds the `Environment`, starts logging and creates
the container. See
[Study notes §1 · Why Spring Boot](#1--why-spring-boot-the-parent-starters-and-the-application-class).

### Steps

1. **`pom.xml`: replace the whole file.** `TODO(lab-1.1)`. Count what disappears: every version but one.

   ```xml
   <?xml version="1.0" encoding="UTF-8"?>
   <project xmlns="http://maven.apache.org/POM/4.0.0"
            xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
            xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
     <modelVersion>4.0.0</modelVersion>

     <!-- Spring Boot's parent brings a version for every library Boot knows, tested together, and sensible plugin
          settings. From here on a dependency names no version. -->
     <parent>
       <groupId>org.springframework.boot</groupId>
       <artifactId>spring-boot-starter-parent</artifactId>
       <version>4.2.0</version>
       <relativePath/>
     </parent>

     <groupId>com.shopcentral</groupId>
     <artifactId>shopcentral</artifactId>
     <version>0.1.0-SNAPSHOT</version>
     <name>ShopCentral</name>
     <description>ShopCentral as a Spring Boot application.</description>

     <properties>
       <java.version>17</java.version>
       <maven.compiler.release>17</maven.compiler.release>
     </properties>

     <dependencies>
       <!-- The core starter: spring-context, auto-configuration, logging with Logback, YAML. -->
       <dependency>
         <groupId>org.springframework.boot</groupId>
         <artifactId>spring-boot-starter</artifactId>
       </dependency>
       <!-- Jackson 3 and Boot's auto-configured JsonMapper. -->
       <dependency>
         <groupId>org.springframework.boot</groupId>
         <artifactId>spring-boot-starter-jackson</artifactId>
       </dependency>
       <!-- TODO(lab-3.2): the validation starter -->

       <!-- JUnit, AssertJ, Mockito, spring-test and Spring Boot's test support. -->
       <dependency>
         <groupId>org.springframework.boot</groupId>
         <artifactId>spring-boot-starter-test</artifactId>
         <scope>test</scope>
       </dependency>
     </dependencies>

     <build>
       <plugins>
         <!-- ./mvnw spring-boot:run, and an executable JAR from ./mvnw package -->
         <plugin>
           <groupId>org.springframework.boot</groupId>
           <artifactId>spring-boot-maven-plugin</artifactId>
         </plugin>
       </plugins>
     </build>
   </project>
   ```

   Reload the Maven project in your IDE (IntelliJ IDEA: the Maven tool window, *Reload All Maven Projects*).

2. **Move the pre-built files of this lab into the project.**

   macOS and Linux:

   ```bash
   cp -R prebuilt/lab-1/. . && rm -r prebuilt/lab-1
   ```

   Windows:

   ```powershell
   robocopy prebuilt\lab-1 . /E /MOVE
   ```

   What arrived, and why it is not the lesson:
   - `src/test`: the Session 1 tests, now started by `@SpringBootTest` instead of the hand-made
     `TestContext`; the helpers `ShopCentralTest` and `Slices`; and in `src/test/java/com/shopcentral/boot` the
     three tests of Labs 1 to 3, each `@Disabled`.
   - `PricingConfiguration` and `SupplierFeedFile` no longer take an `AppConfig`: they read their settings
     from Spring's `Environment` (`@Value`, and the small record `FeedProperties`). Open
     `PricingConfiguration` and look at the five `@Value` parameters; Lab 3 replaces them.
   - `PricingProperties` (a skeleton for Lab 3) and `application-dev.yml`.

3. **`src/main/java/com/shopcentral/ShopCentralApplication.java`: replace the whole file.** `TODO(lab-1.3)`.

   ```java
   package com.shopcentral;

   import org.springframework.boot.SpringApplication;
   import org.springframework.boot.autoconfigure.SpringBootApplication;

   /**
    * ShopCentral as a Spring Boot application. {@code @SpringBootApplication} is three annotations in one:
    * {@code @SpringBootConfiguration} (a {@code @Configuration}), {@code @ComponentScan} (this package and below)
    * and {@code @EnableAutoConfiguration} (Boot configures what it finds on the classpath, unless we did).
    *
    * <p>Run it: {@code ./mvnw spring-boot:run}
    */
   @SpringBootApplication
   public class ShopCentralApplication {

       public static void main(String[] args) {
           SpringApplication.run(ShopCentralApplication.class, args);
       }
   }
   ```

   In your IDE, hold Ctrl (Cmd on macOS) and click `@SpringBootApplication`: read the three annotations on it.

4. **Start it, and read the failure.**

   ```bash
   ./mvnw spring-boot:run
   ```

   The banner appears, and then:

   ```
   ***************************
   APPLICATION FAILED TO START
   ***************************

   Description:

   Parameter 0 of method httpApi in com.shopcentral.ShopCentralConfiguration required a bean of type 'com.shopcentral.shared.config.AppConfig' that could not be found.

   Action:

   Consider defining a bean of type 'com.shopcentral.shared.config.AppConfig' in your configuration.
   ```

   Session 1 registered the `AppConfig` object by hand (`context.registerBean`). `SpringApplication` has no
   such line, and needs none: it has already read `application.properties` into its `Environment`.

5. **`src/main/java/com/shopcentral/ShopCentralConfiguration.java`: two changes.** `TODO(lab-1.5)`.

   Remove `@ComponentScan` and its import; `@SpringBootApplication` scans now:

   ```java
   @Configuration
   public class ShopCentralConfiguration {
   ```

   Take the port from the `Environment` instead of from `AppConfig`:

   ```java
       @Bean
       HttpApi httpApi(@Value("${server.port}") int port, JsonMapper json) {
           return new HttpApi(port, json);
       }
   ```

   Replace the import of `com.shopcentral.shared.config.AppConfig` with
   `org.springframework.beans.factory.annotation.Value`, and delete the `TODO(lab-1.5)` line.

6. **`src/main/resources/application.properties`: name the application.** Replace the `TODO(lab-1.6)` line
   with:

   ```properties
   spring.application.name=shopcentral
   ```

7. **Start it again.**

   ```bash
   ./mvnw spring-boot:run
   ```

   ```
    :: Spring Boot ::                (v4.2.0)

   … INFO  [main] c.s.ShopCentralApplication : Starting ShopCentralApplication using Java 17…
   … INFO  [main] c.s.c.p.i.InMemoryProductRepository : Loaded 10 products from seed/products.json
   … INFO  [main] c.s.shared.http.HttpApi : ShopCentral is listening on port 8080 with 11 routes
   … INFO  [main] c.s.ShopCentralApplication : Started ShopCentralApplication in 0.9 seconds (process running for 1.2)
   ```

   In a second terminal:

   ```bash
   curl http://localhost:8080/api/stores
   ```

   The two stores answer, from the same plain HTTP layer as before: it is a bean in a Boot application now.
   Stop the application with Ctrl+C.

### Verify

In `src/test/java/com/shopcentral/boot/BootApplicationTest.java` delete the line
`@Disabled("enable in Lab 1")` and its import, then:

```bash
./mvnw verify
```

```
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, … -- in com.shopcentral.boot.BootApplicationTest
[INFO] Tests run: 60, Failures: 0, Errors: 0, Skipped: 12
[INFO] BUILD SUCCESS
```

The twelve skipped tests belong to Labs 2 and 3. Read `springBootApplicationIsThreeAnnotationsInOne` and
`scanningStartsAtThePackageOfTheApplicationClass`: they are this lab in four assertions.

### Watch out

- **The application class must stay in `com.shopcentral`.** Scanning starts at its package. Moved one level
  down, it finds no service and no repository, and the error is about a missing bean, not about scanning.
- `spring-boot:run` on another port: `SERVER_PORT=18080 ./mvnw spring-boot:run` (Windows:
  `$env:SERVER_PORT=18080` first). The variable works because Boot's `Environment` reads environment
  variables, with the same naming rule the hand-written `AppConfig` used.
- The log lines still have the old format. `logback.xml` is still in the project and Boot respects it; Lab 2
  deletes it.
- If the IDE shows the new tests in red after step 2, it has not reloaded the POM yet.

### Challenge

Run `./mvnw dependency:tree` and find, under `spring-boot-starter`, where Logback and SnakeYAML come from, and
which version of `spring-context` Boot chose. Then run `./mvnw package` and start the result:
`java -jar target/shopcentral-0.1.0-SNAPSHOT.jar --server.port=18080`. List the JAR's content
(`jar tf target/shopcentral-0.1.0-SNAPSHOT.jar`) and find `BOOT-INF/lib`.

### In the real world

Nobody types this POM: a new service starts at Spring Initializr (Lab 4), and an existing Spring application
is migrated the way you just did it, parent first. Teams with a company parent POM import
`spring-boot-dependencies` as a bill of materials instead of inheriting from Boot's parent. Either way, the
Boot version is the one number a service chooses, and upgrading it is a planned task with release notes, not
a hunt through a list of properties.

## Lab 2 · Auto-configuration and opinionated defaults: delete what Boot now provides, read the conditions report, override a bean (25 min)

### Problem

The application runs on Boot and still carries its own JSON mapper bean, its own logging configuration and
its own settings reader (register lines 8, 10 and 11). Boot provides all three. As long as ours exist, Boot's
stay away, and we keep maintaining them. Which ones can go, and how do we know what Boot does instead?

### Concept

An auto-configuration declares beans under conditions: a class is on the classpath, a bean is missing, a
property is set. Your configuration is processed first, so your bean always wins. The conditions report,
printed with `--debug`, says for every auto-configuration why it applied or not. See
[Study notes §2 · Auto-configuration and opinionated defaults](#2--auto-configuration-and-opinionated-defaults).

### Steps

1. **`ShopCentralConfiguration.java`: delete the `jsonMapper` bean.** `TODO(lab-2.1)`. Remove these lines and
   the `TODO` line; keep the import of `JsonMapper`, `httpApi` still uses the type.

   ```java
       @Bean
       JsonMapper jsonMapper() {
           return JsonMapper.builder().build();
       }
   ```

   The repositories and the HTTP layer take a `JsonMapper` in their constructors. None of them changes.

2. **Delete `src/main/resources/logback.xml`.** `TODO(lab-2.2)`.

3. **Delete `AppConfig` and the test helper that used it.** `TODO(lab-2.3)`. Nothing has used either since
   Lab 1.

   macOS and Linux:

   ```bash
   rm -r src/main/java/com/shopcentral/shared/config
   rm src/test/java/com/shopcentral/spring/TestContext.java
   ```

   Windows:

   ```powershell
   Remove-Item -Recurse src\main\java\com\shopcentral\shared\config
   Remove-Item src\test\java\com\shopcentral\spring\TestContext.java
   ```

4. **Build the JAR and start it with `--debug`.** `clean` matters here: without it the deleted `logback.xml`
   survives in `target/classes`.

   ```bash
   ./mvnw clean package -DskipTests
   java -jar target/shopcentral-0.1.0-SNAPSHOT.jar --debug
   ```

   The log lines have Boot's format now:

   ```
   2026-12-01T12:10:15.868+05:30  INFO 13111 --- [shopcentral] [           main] com.shopcentral.shared.http.HttpApi      : ShopCentral is listening on port 8080 with 11 routes
   ```

   Scroll up to `CONDITIONS EVALUATION REPORT` and find its four sections: `Positive matches:`,
   `Negative matches:`, `Exclusions:`, `Unconditional classes:`. Under the positive matches find:

   ```
      JacksonAutoConfiguration matched:
         - @ConditionalOnClass found required class 'tools.jackson.databind.json.JsonMapper' (OnClassCondition)

      JacksonAutoConfiguration#jacksonJsonMapper matched:
         - @ConditionalOnMissingBean (types: tools.jackson.databind.json.JsonMapper; SearchStrategy: all) did not find any beans (OnBeanCondition)
   ```

   That is step 1, explained: Jackson is on the classpath, and no `JsonMapper` bean of ours exists any more.
   Under the negative matches find `JacksonAutoConfiguration.XmlConfiguration` and read why it did not match.
   Stop the application.

5. **Change Boot's bean with a property.** No code:

   ```bash
   java -jar target/shopcentral-0.1.0-SNAPSHOT.jar --spring.jackson.serialization.indent-output=true
   ```

   ```bash
   curl http://localhost:8080/api/stores/in
   ```

   ```json
   {
     "key" : "in",
     "name" : "ShopCentral India",
     "countryCode" : "IN",
     "currencyCode" : "INR"
   }
   ```

   Stop the application.

6. **Override the bean, in a test.** Nothing in ShopCentral needs a mapper of its own, so the override is
   proved where it costs nothing. In `src/test/java/com/shopcentral/boot/AutoConfigurationTest.java`, in
   `aBeanOfOurOwnMakesBootsStepBack`, replace the `TODO(lab-2.6)` comment with:

   ```java
           runner.withBean("shopCentralJsonMapper", JsonMapper.class, () -> ours).run(started -> {
               assertThat(started).hasSingleBean(JsonMapper.class);
               assertThat(started.getBean(JsonMapper.class)).isSameAs(ours);
               assertThat(started).doesNotHaveBean("jacksonJsonMapper");
               // ... and the report says so.
               assertThat(outcomesOf(ConditionEvaluationReport.get(started.getBeanFactory()), "jacksonJsonMapper"))
                       .contains("found beans of type 'tools.jackson.databind.json.JsonMapper' shopCentralJsonMapper");
           });
   ```

   `runner` is an `ApplicationContextRunner` that knows only `JacksonAutoConfiguration`: a container that
   starts in milliseconds, once with our bean and, in the test above this one, once without.

### Verify

In `AutoConfigurationTest.java` delete the line `@Disabled("enable in Lab 2")` and its import, then:

```bash
./mvnw verify
```

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, … -- in com.shopcentral.boot.AutoConfigurationTest
[INFO] Tests run: 60, Failures: 0, Errors: 0, Skipped: 6
[INFO] BUILD SUCCESS
```

### Watch out

- **A deleted resource lives on in `target/classes`.** If the log still has the old short format after step
  2, you built without `clean`.
- A bean of your own replaces Boot's completely. A `JsonMapper` declared with `JsonMapper.builder().build()`
  ignores every `spring.jackson.*` property; that was the state of this application until step 1. Prefer the
  property, then a customizer, then your own bean.
- `--debug` prints the report and switches on some of Boot's own debug logging. It does not change the level
  of `com.shopcentral`.
- The report is long. Search it for the class or bean you are asking about instead of reading it from the top.

### Challenge

Put the `jsonMapper` bean back into `ShopCentralConfiguration`, build, start with `--debug` and find
`JacksonAutoConfiguration#jacksonJsonMapper` again: it is under the negative matches now, and the line names
your bean. Remove the bean again afterwards; `AutoConfigurationTest` insists.

### In the real world

Reading the conditions report is a daily skill on Spring Boot projects: "why is there no `DataSource`?" and
"where does this second `ObjectMapper` come from?" are answered there in a minute. The lasting result of this
lab is code that is gone. Each deleted file was correct and tested, and was still a cost: someone had to know
it existed when Jackson or Logback changed.

## Lab 3 · Customising configuration: `application.yml`, profiles, `@ConfigurationProperties` (20 min)

### Problem

Open `PricingConfiguration`. Five `@Value` parameters carry five property names as strings; a typing mistake
in one is found when the application starts, and a wrong *value* is not found at all: set the bulk discount
to 150 per cent and the application starts and gives money away. There is also no way yet to run a
variation, such as a sale, without editing the file.

### Concept

`@ConfigurationProperties` binds a prefix to one typed object, once, and `@Validated` checks it at start-up.
A profile adds a property file (`application-<profile>.yml`) and the beans marked `@Profile`. Settings from
outside (arguments, environment variables) win over the files in the JAR. See
[Study notes §3 · Customising configuration](#3--customising-configuration-property-sources-profiles-and-typed-properties).

### Steps

1. **`application.yml` replaces `application.properties`.** `TODO(lab-3.1)`. Create
   `src/main/resources/application.yml` and delete `src/main/resources/application.properties`.

   ```yaml
   # Every setting can be overridden from outside: SERVER_PORT=18080, --server.port=18080 or -Dserver.port=18080.
   spring:
     application:
       name: shopcentral

   server:
     port: 8080

   shopcentral:
     feed:
       # A supplier feed to import at start-up, for example feeds/northfield.json. Empty: none.
       file: ""
     pricing:
       # The discount chain. Amounts are minor units: 500000 is INR 5,000.00 and 6000 is GBP 60.00.
       bulk:
         minimum-quantity: 3
         percent: 5
       basket:
         percent: 10
         minimum:
           INR: 500000
           GBP: 6000
   ```

2. **`pom.xml`: the validation starter.** Replace the `TODO(lab-3.2)` comment with:

   ```xml
       <!-- Bean Validation, for @Validated configuration properties. -->
       <dependency>
         <groupId>org.springframework.boot</groupId>
         <artifactId>spring-boot-starter-validation</artifactId>
       </dependency>
   ```

   Reload the Maven project in your IDE.

3. **`src/main/java/com/shopcentral/pricing/PricingProperties.java`: bind and validate.** `TODO(lab-3.3)`.
   The record's shape is given; add the annotations. The finished file:

   ```java
   package com.shopcentral.pricing;

   import java.util.Map;

   import jakarta.validation.Valid;
   import jakarta.validation.constraints.Max;
   import jakarta.validation.constraints.Min;
   import jakarta.validation.constraints.NotEmpty;
   import jakarta.validation.constraints.NotNull;
   import org.springframework.boot.context.properties.ConfigurationProperties;
   import org.springframework.validation.annotation.Validated;

   /**
    * {@code shopcentral.pricing.*}, bound once at start-up and checked: a percentage of 150 stops the application
    * with a message that names the property, instead of surfacing in a customer's basket.
    *
    * @param sale only set by the {@code sale} profile
    */
   @ConfigurationProperties("shopcentral.pricing")
   @Validated
   public record PricingProperties(@NotNull @Valid Bulk bulk, @NotNull @Valid Basket basket, @Valid Sale sale) {

       /**
        * @param minimumQuantity units on one line from which the bulk discount applies
        */
       public record Bulk(@Min(2) int minimumQuantity, @Min(1) @Max(100) int percent) {
       }

       /**
        * @param minimum per currency code, the amount in minor units a basket must reach
        */
       public record Basket(@Min(1) @Max(100) int percent, @NotEmpty Map<String, Long> minimum) {
       }

       public record Sale(@Min(1) @Max(90) int percent) {
       }
   }
   ```

   `@Valid` on a component tells the validator to go into the nested record.

4. **`src/main/java/com/shopcentral/pricing/PricingConfiguration.java`: one object instead of five strings.**
   `TODO(lab-3.4)`. The finished file:

   ```java
   package com.shopcentral.pricing;

   import com.shopcentral.pricing.discount.domain.BasketThresholdRule;
   import com.shopcentral.pricing.discount.domain.BulkQuantityRule;
   import com.shopcentral.pricing.discount.domain.DiscountRule;
   import com.shopcentral.pricing.discount.domain.PromotionRule;
   import com.shopcentral.pricing.discount.domain.SaleRule;
   import com.shopcentral.pricing.discount.infrastructure.PromotionSeed;
   import org.springframework.boot.context.properties.EnableConfigurationProperties;
   import org.springframework.context.annotation.Bean;
   import org.springframework.context.annotation.Configuration;
   import org.springframework.context.annotation.Profile;
   import org.springframework.core.annotation.Order;
   import tools.jackson.databind.json.JsonMapper;

   /**
    * The discount rules as beans. The rules are plain domain classes that take settings, so they come from
    * {@code @Bean} methods. Each method name is the bean's name; {@code @Order} is the rule's place in the chain,
    * because a {@code List<DiscountRule>} is injected in that order.
    */
   @Configuration
   @EnableConfigurationProperties(PricingProperties.class)
   public class PricingConfiguration {

       /** Only when the profile {@code sale} is active: a fourth rule, in front of the others. */
       @Bean
       @Profile("sale")
       @Order(0)
       DiscountRule saleRule(PricingProperties properties) {
           return new SaleRule(properties.sale().percent());
       }

       @Bean
       @Order(1)
       DiscountRule promotionRule(JsonMapper json) {
           return new PromotionRule(PromotionSeed.load(json));
       }

       @Bean
       @Order(2)
       DiscountRule bulkQuantityRule(PricingProperties properties) {
           return new BulkQuantityRule(properties.bulk().minimumQuantity(), properties.bulk().percent());
       }

       /** Last: it looks at what remains after the other rules. */
       @Bean
       @Order(3)
       DiscountRule basketThresholdRule(PricingProperties properties) {
           return new BasketThresholdRule(properties.basket().minimum(), properties.basket().percent());
       }
   }
   ```

   The `Map<String, Long>` of minimum amounts is bound from the YAML as it is: a new currency is a new line in
   the file, not a new parameter.

   **The break falls here.** `./mvnw verify` is green at this point (60 tests, 6 skipped).

5. **A profile: a file and a bean.** The bean is `saleRule` from step 4. Create its settings,
   `src/main/resources/application-sale.yml`:

   ```yaml
   # Active with --spring.profiles.active=sale. The profile adds a bean (PricingConfiguration.saleRule) and this
   # file gives it its setting.
   shopcentral:
     pricing:
       sale:
         percent: 20
   ```

   Open the pre-built `application-dev.yml` beside it: a profile that only changes settings.

6. **Run both variations.**

   ```bash
   ./mvnw clean package -DskipTests
   java -jar target/shopcentral-0.1.0-SNAPSHOT.jar --spring.profiles.active=sale
   ```

   The log says `The following 1 profile is active: "sale"`. In a second terminal:

   ```bash
   curl http://localhost:8080/api/pricing/discount-rules
   ```

   Four rules, the first one `{"position":1,"beanName":"saleRule","key":"sale","description":"Sale: 20% off everything"}`.
   Stop the application and start it with a value that must not be accepted:

   ```bash
   java -jar target/shopcentral-0.1.0-SNAPSHOT.jar --shopcentral.pricing.bulk.percent=150
   ```

   ```
   ***************************
   APPLICATION FAILED TO START
   ***************************

   Description:

   Binding to target com.shopcentral.pricing.PricingProperties failed:

       Property: shopcentral.pricing.bulk.percent
       Value: "150"
       Reason: must be less than or equal to 100
   ```

### Verify

In `src/test/java/com/shopcentral/boot/ConfigurationPropertiesTest.java` delete the line
`@Disabled("enable in Lab 3")` and its import, then:

```bash
./mvnw verify
```

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, … -- in com.shopcentral.boot.ConfigurationPropertiesTest
[INFO] Tests run: 60, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

### Watch out

- **YAML indentation is syntax.** Two spaces per level, no tabs. A key one level too far left is a different
  property, and the failure you get is about a missing value, not about indentation.
- Do not keep `application.properties` beside `application.yml`: both are read, and the `.properties` file
  wins.
- `@ConfigurationProperties` alone does nothing. Without `@EnableConfigurationProperties` (step 4) there is
  no `PricingProperties` bean: `No qualifying bean of type 'com.shopcentral.pricing.PricingProperties'`.
- Constraints without `@Validated` on the record are ignored: 150 per cent would be accepted again.
- `properties.sale()` is `null` unless the `sale` profile is active. Only the `saleRule` bean reads it, and
  that bean exists only with the profile. Activating a profile that has a bean but no file would fail at
  start-up with a `NullPointerException`.
- The environment-variable form of `minimum-quantity` is `SHOPCENTRAL_PRICING_BULK_MINIMUMQUANTITY`: the dash
  is removed, not turned into an underscore.

### Challenge

Without editing a file, start the application so that the bulk discount applies from two units: once with a
command-line argument, once with the environment variable named above. Check with
`GET /api/pricing/discount-rules` (`"5% off a line of 3 or more"` becomes `"… of 2 or more"`). Then set both
at once to different values and predict which wins before you look.

### In the real world

Each module of a service gets one properties class under its own prefix, and that class is where a new
colleague reads what can be configured. Add `spring-boot-configuration-processor` as an optional dependency
and the IDE completes and documents your own keys in `application.yml`. Profiles in real systems are mostly
`dev`, `test` and `prod` and carry settings only; a profile that adds beans, like `sale`, is closer to a
feature flag and deserves the tests you just enabled. Secrets are never in these files: Day 5 moves
configuration to a config server and encrypts what must be secret.

## Lab 4 · Spring Initializr and the Maven build: a multi-module project, the web starter and the data starter on MySQL (20 min)

### Problem

Two big hand-built pieces are left in the register: the HTTP server with its routing and JSON handling (lines
13 and 14), about 450 lines in `shared/http` and the `*Routes` classes, and data that lives in maps (line 17). Spring Boot replaces
each with one dependency. And the next lab adds a second artefact, a library, so the single POM has to become
a build of modules. How would a new Boot project with web and database be set up today, and how does ours
get the same structure?

### Concept

Spring Initializr generates a project that is the parent, one starter per capability and an application
class. The web starter brings Spring MVC and an embedded Tomcat; the data starter brings a connection pool,
`JdbcTemplate` and JPA, and the JDBC driver decides the database. In a multi-module build a root POM with
packaging `pom` lists the modules, and each module inherits from it. See
[Study notes §4 · Spring Initializr, the Maven build, the web starter and the data starter](#4--spring-initializr-the-maven-build-the-web-starter-and-the-data-starter).

### Steps

1. **Look at what Spring Initializr produces** (three minutes; nothing is downloaded into the project). Open
   `https://start.spring.io` and choose:

   | Option | Value |
   |---|---|
   | Project | **Maven** (the default is Gradle) |
   | Language | Java |
   | Spring Boot | 4.2.0 (or the newest 4.x without `SNAPSHOT`) |
   | Group / Artifact | `com.shopcentral` / `shopcentral-app` |
   | Packaging | Jar |
   | Configuration | YAML |
   | Java | 17 |
   | Dependencies | **Spring Web**, **Spring Data JPA**, **MySQL Driver**, **Validation** |

   Click **EXPLORE** and read `pom.xml`: Boot's parent, `java.version`, the starters
   `spring-boot-starter-webmvc`, `spring-boot-starter-data-jpa` and `spring-boot-starter-validation` without
   versions, `mysql-connector-j` with scope `runtime`, a test starter for each, and the
   `spring-boot-maven-plugin`. Open the application class: it is the class you wrote in Lab 1. The remaining
   steps give our project that structure, as a module. You may click **GENERATE** to keep the ZIP for
   reference; the lab does not use it.

2. **Make the application a module, and move the pre-built files in.** The application's sources go into a
   folder of their own; its POM comes back, extended, from `prebuilt/lab-4`.

   macOS and Linux:

   ```bash
   mkdir shopcentral-app
   mv src shopcentral-app/
   rm pom.xml
   cp -R prebuilt/lab-4/. . && rm -r prebuilt/lab-4
   ```

   Windows:

   ```powershell
   mkdir shopcentral-app
   Move-Item src shopcentral-app
   Remove-Item pom.xml
   robocopy prebuilt\lab-4 . /E /MOVE
   ```

   What arrived:
   - `pom.xml`: the new root POM, with packaging `pom`. It inherits Boot's parent; the modules will inherit
     from it. Read its `<dependencyManagement>`: two more bills of materials for later days.
   - `shopcentral-app/pom.xml`: your POM of Lab 3 with a new `<parent>`, no versions or properties of its
     own, the JAR name `shopcentral`, and test dependencies for a MySQL container. Compare it with the POM
     Initializr showed you.
   - In `shopcentral-app/src/main`: `ProductController`, `CategoryController`, `PricingController`,
     `OrderController`, the skeleton of `StoreController`, `ApiExceptionHandler`, and the database check
     (`DatabaseInfo`, `SystemController`).
   - In `shopcentral-app/src/test`: the tests on a real web server and a MySQL container, and
     `WebAndDataStarterTest`, disabled.

3. **`pom.xml` (root): name the module.** Replace the `TODO(lab-4.3)` comment with:

   ```xml
       <module>shopcentral-app</module>
   ```

4. **`shopcentral-app/pom.xml`: the web starter, the data starter, the driver.** Replace the `TODO(lab-4.4)`
   comment (two lines) with the web starter:

   ```xml
       <!-- The web starter: Spring MVC, embedded Tomcat, JSON with Jackson. -->
       <dependency>
         <groupId>org.springframework.boot</groupId>
         <artifactId>spring-boot-starter-webmvc</artifactId>
       </dependency>
   ```

   and add, directly below the validation starter:

   ```xml
       <!-- The data starter: a connection pool (HikariCP), JdbcTemplate, transactions, Hibernate, Spring Data JPA. -->
       <dependency>
         <groupId>org.springframework.boot</groupId>
         <artifactId>spring-boot-starter-data-jpa</artifactId>
       </dependency>
       <!-- The starter is database-neutral; the driver says which database. -->
       <dependency>
         <groupId>com.mysql</groupId>
         <artifactId>mysql-connector-j</artifactId>
         <scope>runtime</scope>
       </dependency>
   ```

   Reload the Maven project in your IDE; it now shows the root and one module.

5. **Delete the plain HTTP layer.** The package `shared/http` (seven classes), the four `*Routes` classes
   and the `httpApi` bean.

   macOS and Linux:

   ```bash
   cd shopcentral-app/src/main/java/com/shopcentral
   rm -r shared/http
   rm catalog/product/api/ProductRoutes.java catalog/store/api/StoreRoutes.java
   rm order/order/api/OrderRoutes.java pricing/discount/api/PricingRoutes.java
   cd -
   ```

   Windows:

   ```powershell
   cd shopcentral-app\src\main\java\com\shopcentral
   Remove-Item -Recurse shared\http
   Remove-Item catalog\product\api\ProductRoutes.java, catalog\store\api\StoreRoutes.java
   Remove-Item order\order\api\OrderRoutes.java, pricing\discount\api\PricingRoutes.java
   cd ..\..\..\..\..\..
   ```

   Then `shopcentral-app/src/main/java/com/shopcentral/ShopCentralConfiguration.java`, the whole file:

   ```java
   package com.shopcentral;

   import java.time.Clock;

   import org.springframework.context.annotation.Bean;
   import org.springframework.context.annotation.Configuration;

   /**
    * The beans that are still ours to declare: one. The {@code JsonMapper}, the web server, the connection pool and
    * the {@code JdbcTemplate} are auto-configured by Spring Boot, and scanning is done by
    * {@code @SpringBootApplication}.
    */
   @Configuration
   public class ShopCentralConfiguration {

       @Bean
       Clock clock() {
           return Clock.systemUTC();
       }
   }
   ```

6. **Write one controller: `StoreController`.** `TODO(lab-4.6)`, in
   `shopcentral-app/src/main/java/com/shopcentral/catalog/store/api/StoreController.java`. The two lines of
   the deleted `StoreRoutes` are in its comment. The finished file:

   ```java
   package com.shopcentral.catalog.store.api;

   import java.util.List;

   import com.shopcentral.catalog.store.application.StoreService;
   import com.shopcentral.catalog.store.domain.Store;
   import org.springframework.web.bind.annotation.GetMapping;
   import org.springframework.web.bind.annotation.PathVariable;
   import org.springframework.web.bind.annotation.RequestMapping;
   import org.springframework.web.bind.annotation.RestController;

   @RestController
   @RequestMapping("/api/stores")
   public class StoreController {

       private final StoreService stores;

       public StoreController(StoreService stores) {
           this.stores = stores;
       }

       @GetMapping
       public List<Store> list() {
           return stores.list();
       }

       @GetMapping("/{key}")
       public Store get(@PathVariable String key) {
           return stores.get(key);
       }
   }
   ```

   Open `ProductController` and `OrderController` beside it: the other four follow the same pattern.
   `StoreService` did not change, and neither did any other service.

7. **`shopcentral-app/src/main/resources/application.yml`: the connection.** Replace the `spring:` block at
   the top with:

   ```yaml
   spring:
     application:
       name: shopcentral
     datasource:
       # The catalogue's database, from compose.yaml. MYSQL_HOST, MYSQL_PORT, MYSQL_USER and MYSQL_PASSWORD
       # override the parts; SPRING_DATASOURCE_URL overrides the whole URL.
       url: jdbc:mysql://${MYSQL_HOST:localhost}:${MYSQL_PORT:3306}/catalog
       username: ${MYSQL_USER:shopcentral}
       password: ${MYSQL_PASSWORD:shopcentral}
     jpa:
       # No database connection is held while a response is written.
       open-in-view: false
     mvc:
       problemdetails:
         # Spring MVC's own errors (404, 405, 400 for a malformed body) as application/problem+json too.
         enabled: true
   ```

   No `DataSource` bean, no pool, no driver class name: three properties.

8. **`AutoConfigurationTest.java`: one more setting in the `Environment`.** The tests moved with `src`; the
   file is now in `shopcentral-app/src/test/java/com/shopcentral/boot/`. Replace the `TODO(lab-4.8)` comment
   with:

   ```java
           assertThat(environment.getProperty("spring.datasource.username")).isEqualTo("shopcentral");
   ```

9. **Build both POMs from the root, and run the JAR.** MySQL from "Before the session" must be running
   (`docker compose ps`).

   ```bash
   ./mvnw clean verify -DskipTests
   java -jar shopcentral-app/target/shopcentral.jar
   ```

   In the log, find these three lines:

   ```
   … com.zaxxer.hikari.HikariDataSource       : HikariPool-1 - Start completed.
   … o.s.boot.tomcat.TomcatWebServer          : Tomcat started on port 8080 (http) with context path '/'
   … com.shopcentral.ShopCentralApplication   : Started ShopCentralApplication in 3.3 seconds (process running for 3.8)
   ```

   In a second terminal:

   ```bash
   curl http://localhost:8080/api/stores/in
   curl http://localhost:8080/api/system/database
   ```

   ```json
   {"key":"in","name":"ShopCentral India","countryCode":"IN","currencyCode":"INR"}
   {"product":"MySQL","version":"8.4.13","database":"catalog","visibleDatabases":["catalog","inventory","notification","orders","pricing"]}
   ```

   (The last digits of the version may differ.) Stop the application.

### Verify

In `shopcentral-app/src/test/java/com/shopcentral/boot/WebAndDataStarterTest.java` delete the line
`@Disabled("enable in Lab 4")` and its import, then, with Docker running:

```bash
./mvnw clean verify
```

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, … -- in com.shopcentral.boot.WebAndDataStarterTest
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0, … -- in com.shopcentral.ShopCentralApiTest
[INFO] Tests run: 65, Failures: 0, Errors: 0, Skipped: 0
[INFO] Reactor Summary for ShopCentral 0.1.0-SNAPSHOT:
[INFO] ShopCentral ........................................ SUCCESS
[INFO] ShopCentral application ............................ SUCCESS
[INFO] BUILD SUCCESS
```

The tests start their own MySQL 8.4 in a container (Testcontainers), on a free port, set up by the same script
as `compose.yaml`; they do not use the MySQL on 3306. `ShopCentralApiTest` has the assertions it had on the
first morning, and now asks Tomcat.

### Watch out

- **The application does not start without its database**: `Communications link failure`. Hibernate asks the
  connection which database it is. Check `docker compose ps`; with another port, set `MYSQL_PORT` in the
  terminal that starts the application too.
- **`Could not generate CGLIB subclass of class …InMemoryStoreRepository: Common causes of this problem
  include using a final class`** is what the first start with the data starter would have said: with
  Spring's transaction support on the classpath, Boot wraps every `@Repository` in a proxy that translates
  database exceptions, and a proxy is a subclass. Nothing in the repositories changed, and still they had to
  lose `final`; the starter did that for you.
- From the root, run the JAR, not `spring-boot:run`: the plugin belongs to the module, and relative paths
  such as `feeds/northfield.json` are meant from the root.
- An unknown route now answers `{"detail":"No static resource api/nothing.","status":404,"title":"Not Found"}`,
  without the `instance` that our own two exceptions carry. One error contract for both is Day 2.
- `Could not find a valid Docker environment` in the tests: Docker is not running, or see Troubleshooting for
  Colima.
- A `target` folder is left in the root from Labs 1 to 3; `./mvnw clean` removes it.

### Challenge

Add `final` back to `InMemoryStoreRepository`, build with `-DskipTests`, start the JAR and read the failure.
Then start the application with `--debug` and find, in the conditions report, why `DataSourceAutoConfiguration`
matched and which class made `DispatcherServletAutoConfiguration` match. Remove the `final` again.

### In the real world

This is the normal shape of a Spring Boot service repository: a root POM, an application module, and library
modules beside it. Controllers stay as thin as `StoreController`: bind the request, call an application
service, return its result. The 450 deleted lines are the argument for a framework in one number; what
replaced them is maintained by a few hundred people and used by most Java services. Passwords in
`application.yml` are acceptable for a local container only, which is why even here they are placeholders
with defaults.

## Lab 5 · A starter of your own (15 min)

### Problem

Support asks "what happened to *this* request?" and the log cannot say: lines of different requests are
mixed, and nothing connects a response to its lines. A request id solves it. By Day 4 there will be five
services, and each needs the same filter, the same header and the same log pattern. Copying a class into five
services is how five versions come to exist.

### Concept

A starter delivers behaviour the way Boot does: an `@AutoConfiguration` class with conditional beans, found
through the imports file in `META-INF/spring`, not by scanning. An application adds the dependency and gets
the behaviour, can switch it off with a property, and can replace any bean. See
[Study notes §5 · A starter of your own](#5--a-starter-of-your-own-auto-configuration-from-the-inside).

### Steps

1. **Move the pre-built module in, and name it in the root POM.**

   macOS and Linux:

   ```bash
   cp -R prebuilt/lab-5/. . && rm -r prebuilt/lab-5
   ```

   Windows:

   ```powershell
   robocopy prebuilt\lab-5 . /E /MOVE
   ```

   In the root `pom.xml` replace the `TODO(lab-5.1)` comment with:

   ```xml
       <module>shopcentral-starter</module>
   ```

   Reload the Maven project. In `shopcentral-starter` read `pom.xml` (the web starter is `optional`),
   `RequestIdFilter` (a servlet filter: it is not the lesson), `RequestIdGenerator` and `RequestIdProperties`.
   None of them carries `@Component`.

2. **`shopcentral-starter/src/main/java/com/shopcentral/starter/ShopCentralAutoConfiguration.java`.**
   `TODO(lab-5.2)`. The finished file:

   ```java
   package com.shopcentral.starter;

   import java.util.UUID;

   import org.springframework.boot.autoconfigure.AutoConfiguration;
   import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
   import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
   import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
   import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
   import org.springframework.boot.context.properties.EnableConfigurationProperties;
   import org.springframework.context.annotation.Bean;
   import org.springframework.web.filter.OncePerRequestFilter;

   /**
    * What an application gets by having {@code shopcentral-starter} on its classpath. Spring Boot finds this class
    * through {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}; it is never
    * scanned and never imported by hand.
    *
    * <p>It is written the way Boot's own auto-configurations are: every bean is conditional, so the application
    * always has the last word.
    */
   @AutoConfiguration
   @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
   @ConditionalOnClass(OncePerRequestFilter.class)
   @ConditionalOnProperty(prefix = "shopcentral.request-id", name = "enabled", matchIfMissing = true)
   @EnableConfigurationProperties(RequestIdProperties.class)
   public class ShopCentralAutoConfiguration {

       /** A random UUID, unless the application declares its own generator. */
       @Bean
       @ConditionalOnMissingBean
       RequestIdGenerator requestIdGenerator() {
           return () -> UUID.randomUUID().toString();
       }

       /** A servlet {@code Filter} bean is registered with the embedded server by Spring Boot, for every URL. */
       @Bean
       @ConditionalOnMissingBean
       RequestIdFilter requestIdFilter(RequestIdProperties properties, RequestIdGenerator generator) {
           return new RequestIdFilter(properties.header(), generator);
       }
   }
   ```

3. **The imports file.** Create the folder `shopcentral-starter/src/main/resources/META-INF/spring` and in it
   the file `org.springframework.boot.autoconfigure.AutoConfiguration.imports` with one line:

   ```
   com.shopcentral.starter.ShopCentralAutoConfiguration
   ```

   macOS and Linux:

   ```bash
   mkdir -p shopcentral-starter/src/main/resources/META-INF/spring
   echo "com.shopcentral.starter.ShopCentralAutoConfiguration" > shopcentral-starter/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
   ```

   On Windows create the folder and the file in your IDE (a file written by PowerShell's `>` may get an
   encoding Boot does not read).

4. **`shopcentral-app/pom.xml`: use the starter.** Replace the `TODO(lab-5.4)` comment with:

   ```xml
       <!-- Our own starter: the request id on every request. -->
       <dependency>
         <groupId>com.shopcentral</groupId>
         <artifactId>shopcentral-starter</artifactId>
       </dependency>
   ```

   No version: the root POM's `<dependencyManagement>` has it. Reload the Maven project.

5. **`shopcentral-app/src/main/resources/application.yml`: show the id on the log lines.** Add this block
   between `server:` and `shopcentral:`:

   ```yaml
   logging:
     pattern:
       # The request id of shopcentral-starter, in front of every log line of a request.
       correlation: "[%X{requestId:-}] "
   ```

   The application gets no other change: no `@Import`, no scan, no bean.

6. **Build and try it.**

   ```bash
   ./mvnw clean verify -DskipTests
   java -jar shopcentral-app/target/shopcentral.jar
   ```

   ```bash
   curl -i http://localhost:8080/api/stores
   ```

   ```
   HTTP/1.1 200
   X-Request-Id: 3d152fc1-40ca-4193-b0f2-b9bc29aac1af
   Content-Type: application/json
   ```

   Now a request that brings its own id (it is also the last request of `http/system.http`):

   ```bash
   curl -i -X POST http://localhost:8080/api/orders -H "Content-Type: application/json" -H "X-Request-Id: checkout-42" -d '{"storeKey": "uk", "email": "sam@example.com", "lines": [{"sku": "BOOK-JAVA-PB", "quantity": 1}]}'
   ```

   The answer is `201` with `X-Request-Id: checkout-42`, and the application's log has:

   ```
   … INFO 21560 --- [shopcentral] [io-8080-exec-3] [checkout-42] order-events                             : OrderPlaced orderNumber=SC-1001 store=uk email=sam@example.com total=999 GBP
   ```

   (In Windows PowerShell the quoting of `-d` differs; send the request from `http/system.http` instead.)
   Stop the application.

### Verify

Delete the line `@Disabled("enable in Lab 5")` and its import in two tests:
`shopcentral-starter/src/test/java/com/shopcentral/starter/ShopCentralAutoConfigurationTest.java` and
`shopcentral-app/src/test/java/com/shopcentral/boot/RequestIdTest.java`. Then:

```bash
./mvnw clean verify
```

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
…
[INFO] Tests run: 69, Failures: 0, Errors: 0, Skipped: 0
[INFO] Reactor Summary for ShopCentral 0.1.0-SNAPSHOT:
[INFO] ShopCentral ........................................ SUCCESS
[INFO] ShopCentral starter ................................ SUCCESS
[INFO] ShopCentral application ............................ SUCCESS
[INFO] BUILD SUCCESS
```

Read the seven tests of the starter: each condition of step 2 has one.

### Watch out

- **The imports file's name and place must be exact**:
  `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`, one class name per line.
  A typing mistake gives no error: the starter is simply not there, and the first sign is a missing header.
  `bootFindsTheAutoConfigurationThroughTheImportsFile` guards it.
- The starter's package `com.shopcentral.starter` is below `com.shopcentral`, so the application's component
  scan does look there. It finds nothing, because nothing in the starter carries a stereotype. Annotate the
  auto-configuration with `@Configuration` instead of `@AutoConfiguration` and it would be scanned: applied
  once by the scan, without its place in the order, and in a service with another root package not at all.
- The module order in the root POM does not decide the build order; the dependency does. Maven builds the
  starter first because the application depends on it.
- If the application module does not compile in the IDE after step 4 (`package com.shopcentral.starter does
  not exist`), reload the Maven project.

### Challenge

Three ways for the application to have the last word; try at least two. Start the JAR with
`--shopcentral.request-id.enabled=false` and check that the header is gone. Start it with
`--shopcentral.request-id.header=X-Correlation-Id`. And declare a `RequestIdGenerator` bean in
`ShopCentralConfiguration` that answers ids such as `sc-1`, `sc-2`; with `--debug`, find in the conditions
report why `ShopCentralAutoConfiguration#requestIdGenerator` no longer matches. Remove the bean afterwards.

### In the real world

Most organisations with more than a handful of Spring Boot services have such a starter, often called a
"platform" or "chassis" library: logging, tracing, error format, security defaults, health checks. Its
conditions and its switch are what make it acceptable to the teams who must take it. It is versioned and
released like any library; here it lives beside the application so that you can see both sides. On Day 4
this starter will also pass the request id on to the next service.

## Ship it

1. **The whole build, from clean:**

   ```bash
   ./mvnw clean verify
   ```

   7 tests in `shopcentral-starter`, 69 in `shopcentral-app`, `Skipped: 0` in both, `BUILD SUCCESS`.

2. **No `TODO(lab-` left**, and what should be gone is gone:

   macOS and Linux:

   ```bash
   grep -rn "TODO(lab-" pom.xml shopcentral-app shopcentral-starter
   ls shopcentral-app/src/main/java/com/shopcentral/shared
   ```

   The first command prints nothing; the second prints `api`, `domain` and `infrastructure`: no `config`, no
   `http`. (Windows: `Get-ChildItem -Recurse pom.xml, shopcentral-app, shopcentral-starter | Select-String "TODO\(lab-"`.)

3. **The acceptance criteria**, with the application running (`java -jar shopcentral-app/target/shopcentral.jar`):
   send the requests of `http/system.http`, `http/catalog.http`, `http/pricing.http` and `http/orders.http`.
   Then once with `--spring.profiles.active=sale,dev`: four discount rules, `DEBUG` lines from
   `com.shopcentral`, and the supplier feed imported at start-up.

4. **Tidy up.** Delete the `prebuilt` folder; only `warm-up` is left in it. Stop MySQL and keep its data:
   `docker compose down`. (`docker compose down -v` also deletes the data; nothing is stored there yet.)

5. **Engineering practice.** If you keep your work in Git: one commit per lab reads well in a review, and the
   commit of Lab 2 is the interesting one, because it only deletes. In a pull request for this session a
   reviewer should ask: is anything left that Boot provides? Is every setting overridable from outside? Does
   a wrong setting stop the start?

## Wrap-up: what you can now do

- Turn a Spring application into a Spring Boot application: the parent, starters, `@SpringBootApplication`,
  and say what each of its three annotations contributes.
- Explain auto-configuration as conditional bean declarations, read the conditions report, and change Boot's
  behaviour with a property or a bean of your own.
- Move configuration into `application.yml`, bind it to a typed and validated object, vary it with profiles,
  and override any setting from outside.
- Set up a project with Spring Initializr, and structure a multi-module Maven build that produces an
  executable JAR.
- Add a web layer and a database connection with a starter each, and say which beans arrived with them.
- Write a starter with an auto-configuration, conditions and the imports file, and test its conditions.
- Say what changes, and what does not, when the database is Oracle instead of MySQL.

In the register of what was built by hand, lines 8 to 14 are retired. Lines 15 to 17 are Day 2.

## Next session

**D2-S1 · REST APIs with Spring MVC.** The controllers that arrived pre-built today are taken apart: how the
`DispatcherServlet` finds a method, how a body becomes an object and back, how resources, methods and status
codes are designed. The product resource gets create, replace and delete, requests are validated, and the two
error shapes you saw in Lab 4 become one contract. Its starter is this session, finished.

Reading for tomorrow: the study notes of topic 4 again, the web starter part, and `OrderController` in your
project.

## Troubleshooting

| What you see | Cause and fix |
|---|---|
| `Bind for 127.0.0.1:3306 failed: port is already allocated`, or `address already in use`, at `docker compose up` | Something else uses 3306, often a local MySQL or the container of the set-up check. Stop it, or use another port: `export MYSQL_PORT=13306` (Windows: `$env:MYSQL_PORT=13306`), then `docker compose up -d --wait`. Start the application from a terminal with the same variable. |
| `Cannot connect to the Docker daemon` | The Docker engine is not running. Start Docker Desktop or Rancher Desktop, or run `colima start`, wait until `docker version` shows a Server section, and repeat the command. |
| `Communications link failure` when the application starts | MySQL is not running or is on another port. `docker compose ps` must show `healthy`; if you set `MYSQL_PORT` for Compose, set it for the application too. |
| `Access denied for user 'shopcentral'@'%' to database 'catalog'` | MySQL started without the script that creates the databases. Either the data volume is from an earlier run, or (Colima) the project folder is outside your home folder, which Colima does not share with containers. Move the project below your home folder if needed, then `docker compose down -v` and `docker compose up -d --wait`. |
| `Could not find a valid Docker environment` in `./mvnw verify` (Lab 4 on) | Testcontainers cannot find Docker. If Docker is running through **Colima**: the `colima` profile in `shopcentral-app/pom.xml` switches itself on when `~/.colima/default/docker.sock` exists and sets `DOCKER_HOST` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` for the tests, so `./mvnw verify` needs nothing more; check with `colima status` that Colima is up and uses the `default` profile. To run a test **from the IDE** on Colima, the two `export` lines of the set-up guide (Step 3, Option C) must be in your shell profile, or set as environment variables in the IDE's run configuration. Rancher Desktop: choose the *dockerd (moby)* engine. |
| The first test run of Lab 4 hangs at `Pulling image`, or `toomanyrequests` | `mysql:8.4` or `testcontainers/ryuk` is being pulled. Pull them beforehand (`docker pull mysql:8.4`, `docker pull testcontainers/ryuk:0.14.0`); on a shared network run `docker login` first. |
| Maven: `Could not transfer artifact … repo.maven.apache.org`, or the build hangs at `Downloading` | A proxy. Add it to `~/.m2/settings.xml` in a `<proxies>` entry (host, port, and `nonProxyHosts`), as in the set-up guide. A company repository manager configured there is used as it is. |
| Maven: `PKIX path building failed` | HTTPS inspection: import your company's root certificate into the JDK (`keytool -importcert -cacerts -file company-root.crt -alias company-root`). |
| `Port 8080 was already in use` (Lab 4 on), or `Address already in use` (before) | Another program, or the application still running in another terminal. Stop it, or set `SERVER_PORT=18080` (Windows: `$env:SERVER_PORT=18080`) and use that port in the requests. |
| `./mvnw: Permission denied` | `chmod +x mvnw` |
| After Lab 2 the log still has the short old format | `logback.xml` survives in `target/classes`: `./mvnw clean package -DskipTests`. |
| `No qualifying bean of type 'com.shopcentral.pricing.PricingProperties'` | `@EnableConfigurationProperties(PricingProperties.class)` is missing on `PricingConfiguration` (Lab 3, step 4). |
| `Binding to target … PricingProperties failed` with a reason such as `must not be null` | A value is missing where the record expects one, usually an indentation mistake in `application.yml`: compare it with the block in Lab 3, step 1. |
| Lab 4: `package com.shopcentral.shared.http does not exist` when compiling | A `*Routes` class or the `httpApi` bean is still there (step 5). |
| Lab 4: `BUILD SUCCESS` in a second, and no `shopcentral-app/target` | The module line is missing in the root POM (step 3): the root alone builds nothing. |
| Lab 5: no `X-Request-Id` header, tests of `RequestIdTest` fail with `No qualifying bean of type 'com.shopcentral.starter.RequestIdFilter'` | The imports file has a wrong name or folder, or is empty (step 3). |
| The IDE shows errors that `./mvnw verify` does not | The IDE has not reloaded the POM. Reload the Maven project; in IntelliJ IDEA, if that does not help, *File → Invalidate Caches*. |
| `robocopy` ends with exit code 1 | That is success for `robocopy`: 1 means files were copied. |

<!-- /portal:hands-on-lab -->
