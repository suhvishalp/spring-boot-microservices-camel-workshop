# D3-S1 · Relationships and Actuator

**The data model is completed and the application reports on itself.** Day 3 · Session 1 · 120 minutes · about
100 minutes of labs · runs: the ShopCentral application on port 8080, MySQL 8.4 in a container on port 3306

<!-- portal:study-notes -->

## 1 · Relationships: many-to-many, the owning side, cascade and orphan removal

### The four relationship annotations

JPA has four annotations for a relationship between two entities. Each one answers the same three questions:
where is the key in the database, which Java field does Hibernate believe when it writes that key, and when
is the other end loaded.

| Annotation | In the database | Owning side | Default fetch |
|---|---|---|---|
| `@ManyToOne` | A foreign-key column in this entity's table | This side, always. It carries `@JoinColumn` | `EAGER` |
| `@OneToMany` | The same foreign key, seen from the parent | The other side. This one says `mappedBy` | `LAZY` |
| `@OneToOne` | A foreign key with a unique constraint, in one of the two tables | The side whose table has the column | `EAGER` |
| `@ManyToMany` | A third table with two foreign keys, the **join table** | The side you choose: the one with `@JoinTable` | `LAZY` |

`@ManyToOne` and `@OneToMany` are two views of one foreign key. `@ManyToMany` is different in kind: no column
in either table can express it, because each row on one side belongs to many rows on the other.

### A third table for a many-to-many

An article has several tags, and a tag is on many articles. `articles` cannot hold "the tag id", and `tags`
cannot hold "the article id". The pairs get a table of their own:

```
articles              article_tags                    tags
┌────┬───────────┐    ┌────────────┬────────┐         ┌────┬──────────┐
│ id │ title     │    │ article_id │ tag_id │         │ id │ name     │
├────┼───────────┤    ├────────────┼────────┤         ├────┼──────────┤
│  1 │ Paging    │◄───│     1      │   10   │────────►│ 10 │ jpa      │
│    │           │◄───│     1      │   11   │───┐     │    │          │
│  2 │ Indexes   │◄───│     2      │   11   │───┴────►│ 11 │ mysql    │
└────┴───────────┘    └────────────┴────────┘         └────┴──────────┘
```

The primary key of the join table is the pair, so a pair exists once. Each column is a foreign key.

```java
@Entity
public class Article {

    @ManyToMany
    @JoinTable(name = "article_tags",
            joinColumns = @JoinColumn(name = "article_id"),          // the column that points at THIS entity
            inverseJoinColumns = @JoinColumn(name = "tag_id"))       // the column that points at the other one
    private Set<Tag> tags = new LinkedHashSet<>();
}
```

The join table has no entity class and no repository. Hibernate writes it: adding a tag to the set is an
`insert into article_tags`, taking one out is a `delete from article_tags`. Neither touches `tags`.

Without `@JoinTable` Hibernate invents the names (`article_tags` with columns `article_id` and `tags_id`,
from the entity and field names). With a schema owned by migrations, write the names out; then the mapping
and the migration can be compared line by line.

### The owning side of a many-to-many and `mappedBy`

A many-to-many can be mapped from both entities. Then there are two Java collections for one set of rows, and
as with one-to-many, Hibernate believes exactly one of them: the **owning side**.

```java
@Entity
public class Tag {

    @ManyToMany(mappedBy = "tags")          // "tags" is the FIELD of Article that carries @JoinTable
    private Set<Article> articles = new LinkedHashSet<>();
}
```

- The owning side is the one with `@JoinTable`. In a one-to-many the database decides which side that is; in
  a many-to-many you do. Choose the side from which the relationship is edited: an editor tags an article,
  nobody "articles a tag".
- The other side is the **inverse side**. It says `mappedBy` and is a read-only view.

| You do | Hibernate sends |
|---|---|
| `article.getTags().add(tag)` (owning side) | `insert into article_tags …` |
| `tag.getArticles().add(article)` (inverse side only) | nothing |
| `articleRepository.delete(article)` | `delete from article_tags where article_id=?`, then the article |
| `tagRepository.delete(tag)` while articles still carry it | the delete of the tag, which the foreign key refuses |

The last row surprises people. Deleting an entity on the owning side removes its rows of the join table,
because that side owns them. Deleting an entity on the inverse side does not: you have to take it out of
every owner's set first, or delete the rows with a query.

Forgetting `mappedBy` on the second side does not fail at compile time. Hibernate then sees two independent
many-to-many relationships and expects two join tables.

### Cascade types, one by one

A cascade passes an `EntityManager` operation from one entity to the entities it references. Nothing cascades
by default.

| `CascadeType` | The operation that is passed on | Typical use |
|---|---|---|
| `PERSIST` | `persist`: a new parent saves the new objects it references | A parent created together with its parts |
| `MERGE` | `merge`: a detached parent is copied back with what it references | The same, for detached objects |
| `REMOVE` | `remove`: deleting the parent deletes what it references | Parts that cannot exist alone |
| `REFRESH` | `refresh`: re-reading the parent re-reads them | Rare |
| `DETACH` | `detach`: evicting the parent evicts them | Rare |
| `ALL` | All five | A parent that owns its children completely |

The rule: cascade in the direction of **ownership of the data**, parent to part, and never towards something
shared.

| Relationship | Reasonable cascade | Why |
|---|---|---|
| `@OneToMany` parent to parts (order to lines) | `ALL`, with orphan removal | The lines are the order |
| `@ManyToOne` child to parent | none | Deleting one line must not delete the order |
| `@ManyToMany` | none, or `PERSIST` and `MERGE` at most | Both ends are shared |

`CascadeType.REMOVE` (and so `ALL`) on a `@ManyToMany` is the classic accident: deleting one article deletes
its tags, and with them the tag of every other article, or fails on their rows of the join table. The rows of
the join table need no cascade at all. They are not entities; the owning side deletes them by itself.

### Orphan removal and how it differs from cascade REMOVE

`orphanRemoval = true` exists on `@OneToMany` and `@OneToOne` only. It says: a child that is no longer
referenced by its parent is deleted.

| Event | `cascade = REMOVE` | `orphanRemoval = true` |
|---|---|---|
| The parent is deleted | children deleted | children deleted |
| A child is taken out of the parent's collection | nothing: the child stays, still pointing at the parent | the child is deleted |

Without orphan removal, removing an element from a `mappedBy` collection changes nothing in the database at
all: the collection is the inverse side, and the child's own foreign key was not touched.

There is no orphan removal for `@ManyToMany`, and none is wanted: a tag taken off its last article is still a
tag. What is removed there is the row of the join table, and that always happens.

### Fetch types for every relationship

A relationship is loaded with its owner (`EAGER`) or on first use (`LAZY`).

| | `LAZY` | `EAGER` |
|---|---|---|
| To-one (`@ManyToOne`, `@OneToOne`) | A proxy that knows only the id; one `select` when another field is read | Joined into the owner's `select`, or a second `select` right after it |
| To-many (`@OneToMany`, `@ManyToMany`) | A collection wrapper; one `select` when it is first iterated or sized | Loaded with every owner, wanted or not |

`fetch` on the annotation is a static default for every use of the entity. `EAGER` cannot be switched off for
one query; `LAZY` can be overridden for one query with a fetch join or an entity graph. So the workable
arrangement is `LAZY` everywhere (written out on the to-one side, whose default is `EAGER`) and an explicit
instruction in the queries that need more. The next topic is about those instructions.

### Sets, lists and entity equality

- **Use a `Set` for a many-to-many.** Hibernate treats a `List` without an order column as a *bag*. It cannot
  address one row of a bag, so removing one element deletes every row of that owner in the join table and
  inserts the remaining ones again. With a `Set` it deletes one row.
- A `Set` needs `equals` and `hashCode`. Inside one persistence context an entity is one object per row, so
  the identity-based defaults work. Across contexts they do not; then base both methods on a business key
  that never changes, never on a generated id.
- Change the collection, do not replace it. `retainAll` and `addAll` on the existing set let Hibernate see
  which rows to delete and insert. Assigning a new `HashSet` to the field of a managed entity loses that.

### When the join table needs a column

The day someone asks "since when is this article tagged, and by whom", the join table gets columns, and
`@ManyToMany` cannot map them. The pair becomes an entity of its own with two `@ManyToOne`:

```java
@Entity
@Table(name = "article_tags")
public class ArticleTag {
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "article_id") private Article article;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "tag_id")     private Tag tag;
    private Instant taggedAt;
}
```

Many teams map every many-to-many this way from the start. `@ManyToMany` is the right tool while the
relationship is a pure pair.

## 2 · The N+1 problem and its fixes

### One query for the list and one more per row

A page shows twenty invoices with their line items. The code loads the invoices and then reads each one's
lines:

```java
List<Invoice> invoices = invoiceRepository.findByCustomerId(customerId);     // 1 statement
for (Invoice invoice : invoices) {
    total += invoice.getLines().size();                                      // 1 statement per invoice
}
```

`lines` is lazy, so each `getLines()` sends `select … from invoice_lines where invoice_id = ?`. One statement
for the list and N for the rows: **N+1**. With a second lazy collection on the entity it is 2N+1.

Nothing is wrong with any single statement, and with ten rows of test data the page is fast. The cost is the
round trips: each is a network hop and a wait for a connection's turn, and their number grows with the data.
A list that takes 21 statements for a page of twenty takes 201 for a report of two hundred.

It hides well. The loop is often not a loop you wrote: it is a mapper turning entities into response objects,
a JSON serializer walking the object, or a template.

### Seeing it in the SQL log

N+1 cannot be found by reading the Java code. It is found by reading what was sent.

| Tool | Setting | What you get |
|---|---|---|
| The SQL log | `logging.level.org.hibernate.SQL=DEBUG` | One line per statement, through the logging system |
| The parameters | `logging.level.org.hibernate.orm.jdbc.bind=TRACE` | The value bound to each `?` |
| Statistics | `spring.jpa.properties.hibernate.generate_statistics=true` | Counters per session and in total: statements prepared, entities and collections loaded |

Prefer the loggers to `spring.jpa.show-sql=true`, which prints to standard output past the logging system
and cannot show parameters.

The signature in the log is unmistakable once seen: one statement on the parent table, then the same
statement on the child table again and again, differing only in the bound id.

```
select i1_0.id,… from invoices i1_0 where i1_0.customer_id=?
select l1_0.invoice_id,… from invoice_lines l1_0 where l1_0.invoice_id=?        <- [101]
select l1_0.invoice_id,… from invoice_lines l1_0 where l1_0.invoice_id=?        <- [102]
select l1_0.invoice_id,… from invoice_lines l1_0 where l1_0.invoice_id=?        <- [103]
…
```

The log is for finding it. To keep it from coming back, count in a test: Hibernate's `Statistics` has
`getPrepareStatementCount()`, and a test that asserts "this use case costs four statements, for two rows and
for ten" fails on the day somebody adds a lazy collection to the response.

```java
Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
statistics.clear();
invoiceService.listFor(customerId);
assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
```

### Why EAGER is not the fix

Making the collection `EAGER` looks like the obvious answer and is the wrong one.

- For a query (`findBy…`, JPQL) Hibernate still runs the query as written and then loads each eager
  collection with a statement of its own. The N+1 is still there; it only moved from your loop into
  Hibernate.
- It applies to every use of the entity, including the many that never look at the collection.
- It cannot be switched off for one query.

The fixes below all keep the mapping `LAZY` and say, per use case, what to load together.

### JOIN FETCH

A fetch join is a JPQL join that also fills the relationship:

```java
@Query("select i from Invoice i left join fetch i.lines where i.customer.id = :customerId")
List<Invoice> findWithLinesByCustomerId(@Param("customerId") Long customerId);
```

One statement with a SQL join; every invoice comes back with `lines` initialised, and reading them sends
nothing. `left join fetch` keeps invoices without lines; a plain `join fetch` is an inner join and drops
them.

The join returns one row per line, so the invoice columns repeat. Hibernate 6 and later return each parent
once anyway; `select distinct` in the JPQL says the same thing to a reader and is harmless.

### @EntityGraph

An entity graph says the same without writing the query. It can sit on a derived query, which a fetch join
cannot:

```java
@EntityGraph(attributePaths = "lines")
List<Invoice> findByCustomerId(Long customerId);

@EntityGraph(attributePaths = {"lines", "customer"})
Optional<Invoice> findByNumber(String number);
```

Spring Data turns `attributePaths` into a JPA entity graph and passes it as a hint; Hibernate adds the left
joins. The SQL is the same as for a fetch join, and so are the limits below. A graph that is used in several
places can be declared once on the entity with `@NamedEntityGraph` and referred to by name.

### Batch fetching

Batch fetching leaves the queries alone and changes how a lazy relationship is loaded: when one collection is
needed, Hibernate loads it for a batch of the owners it already holds.

```java
@OneToMany(mappedBy = "invoice")
@BatchSize(size = 20)                    // org.hibernate.annotations, not JPA
private List<InvoiceLine> lines;
```

```yaml
spring:
  jpa:
    properties:
      hibernate:
        default_batch_fetch_size: 20     # the same for every lazy relationship
```

The first `getLines()` sends `… where invoice_id in (?,?,…)` for up to twenty invoices. N+1 becomes
N/20 + 1. It is one line, it works with paging and with any number of collections, and it needs no change in
any query. It is a Hibernate feature, and the number of statements still grows with N, slowly.

### Two traps of fetching collections

**A collection fetch together with paging.** `limit` in SQL counts rows, and the join has one row per child.
Hibernate cannot translate "the first twenty invoices" into SQL when lines are joined in, so it reads
**every** matching row and cuts the page in memory. It warns with
`HHH90003004: firstResult/maxResults specified with collection fetch; applying in memory`. On a large table
that is an outage. This applies to `join fetch` and to `@EntityGraph` alike.

**Two collections in one query.** Joining lines and payments multiplies them: an invoice with ten lines and
three payments comes back as thirty rows. With two `List` collections Hibernate refuses outright with
`MultipleBagFetchException: cannot simultaneously fetch multiple bags`; with `Set`s it works and still ships
the product of the two.

The way out of both is the same: **page the parents alone, then fetch each collection for those parents in a
statement of its own.**

```java
Page<Invoice> page = invoiceRepository.findByCustomerId(customerId, pageable);   // 1 (+1 to count)
invoiceRepository.fetchLinesOf(page.getContent());                               // 1: … where i in :invoices
invoiceRepository.fetchPaymentsOf(page.getContent());                            // 1
```

The second and third statements return the same invoice objects, already in the persistence context, and fill
in their collections. Four statements, whatever the page size.

### Choosing a fix

| Situation | Use |
|---|---|
| One entity, or a list without paging, one collection | `join fetch` or `@EntityGraph` |
| A derived query that should stay derived | `@EntityGraph` |
| A paged list with collections | Page first, then one fetch statement per collection; or batch fetching |
| Several collections | One statement per collection; never one join over all |
| A safety net for everything nobody tuned | `default_batch_fetch_size` |
| Only a few columns are shown | A projection: no entities, no lazy loading, no N+1 |

To-one relationships have the same problem (twenty lines, twenty `select`s for their products) and the same
fixes.

## 3 · Spring Boot Actuator: endpoints, exposure and configuration

### What Actuator is

A running application has two audiences. Its users call the API. The people and machines that run it ask
other questions: is it alive, can it take traffic, which version is this, how many requests fail, why is this
one logger so quiet. Spring Boot Actuator is the module that answers the second audience, with one dependency
and no code:

```xml
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>
```

It brings a set of **endpoints** (each a named piece of information or control: `health`, `info`, `metrics`,
`loggers`), a way to publish them over HTTP under `/actuator` and over JMX, and Micrometer, the library that
measures. Like everything in Boot it is auto-configured from what is on the classpath: a `DataSource` bean
brings a database health check and connection-pool metrics, a web server brings request metrics.

### The built-in endpoints

| Endpoint | What it answers | Note |
|---|---|---|
| `health` | Is the application, and what it depends on, working | The only one exposed over HTTP by default |
| `info` | Free-form facts: name, version, build, Git commit, JVM | Empty until contributors are switched on |
| `metrics` | Every measurement, by name and tag | Reading, not scraping; see topic 5 |
| `loggers` | Log levels, readable and **changeable** while running | Accepts `POST` |
| `mappings` | Every route and the method that serves it | Shows your internals |
| `env` | Every property and where its value came from | Sensitive; values are masked by default |
| `configprops` | Every `@ConfigurationProperties` bean and its values | Sensitive |
| `beans` | Every bean and its dependencies | Large |
| `conditions` | Why each auto-configuration did or did not apply | The conditions report, over HTTP |
| `threaddump`, `heapdump` | The threads; a heap dump file | `heapdump` contains everything in memory |
| `scheduledtasks`, `caches`, `flyway`, `liquibase` | What their names say | Only when the feature is present |
| `prometheus` | All metrics in the Prometheus text format | Needs the Prometheus registry on the classpath |
| `shutdown` | Stops the application | Switched off by default |

`GET /actuator` itself is the index: links to every endpoint that is exposed.

### Available, exposed and secured are three decisions

An endpoint answers over HTTP only when three independent things allow it.

| Decision | Property | Default |
|---|---|---|
| **Access**: may the endpoint be used at all | `management.endpoint.<id>.access`: `none`, `read-only` or `unrestricted`; `management.endpoints.access.default` for all | `unrestricted` for all but `shutdown` (`none`) |
| **Exposure**: over which technology is it published | `management.endpoints.web.exposure.include` / `exclude`, and the same under `jmx` | Web: `health` only |
| **Security**: who may call it | Spring Security, when it is on the classpath | Without Spring Security, anyone who reaches the port |

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics       # a list; "*" means everything
        exclude: env                       # exclude wins over include
  endpoint:
    loggers:
      access: read-only                    # levels can be read, not changed
```

An endpoint that is not exposed does not answer `403`. It is simply not there: `404`. Older code and most
articles use `management.endpoint.<id>.enabled`; the `access` property replaced it and adds the `read-only`
level.

In YAML, `"*"` needs its quotes; a bare `*` starts an alias and the file does not parse.

### Configuring the endpoints

Where they live:

| Property | Effect |
|---|---|
| `management.endpoints.web.base-path` | `/actuator` by default; `/manage` moves them all |
| `management.endpoints.web.path-mapping.health` | Renames one: `healthcheck` gives `/actuator/healthcheck` |
| `management.server.port` | Serves Actuator on **another port**, with a web server of its own. The public port then has no `/actuator` at all |
| `management.server.address` | Binds that port to one interface, for example `127.0.0.1` |
| `management.endpoint.<id>.cache.time-to-live` | Caches the answer of a read operation without parameters |

Each endpoint also has settings of its own under `management.endpoint.<id>.*`. The ones met most often:

| Property | Effect |
|---|---|
| `management.endpoint.health.show-details` | `never` (default), `when-authorized`, `always` |
| `management.endpoint.health.show-components` | The same choice for the list of components without their details |
| `management.endpoint.health.roles` | Who counts as authorized for `when-authorized` |
| `management.endpoint.health.probes.enabled` | The `liveness` and `readiness` groups |
| `management.endpoint.health.group.<name>.include` | A health group of your own |
| `management.endpoint.env.show-values`, `…configprops.show-values` | `never`, `when-authorized`, `always`: whether values are shown or masked |
| `management.health.<indicator>.enabled` | Switches one built-in health indicator off, for example `diskspace` |
| `management.info.<contributor>.enabled` | Switches one info contributor on or off |

### Health: indicators, statuses and details

`/actuator/health` is not one check. It asks every **health indicator** in the application context and
combines the answers.

| Indicator (component name) | Present when | Checks |
|---|---|---|
| `db` | a `DataSource` bean | A connection can be obtained and is valid |
| `diskSpace` | always | Free space above a threshold (10 MB by default) |
| `ping` | always | Nothing; it is `UP` when the application answers |
| `redis`, `mongo`, `rabbit`, `jms`, `mail`, … | their client is configured | The connection |
| `livenessState`, `readinessState` | probes are enabled | The application's own availability state |

Each answers with a **status** and optional details. The overall status is the worst one, in this order:
`DOWN`, `OUT_OF_SERVICE`, `UP`, `UNKNOWN`. The HTTP status follows it: `200` for `UP` and `UNKNOWN`, `503`
for `DOWN` and `OUT_OF_SERVICE`. That mapping is what a load balancer reads; it never parses the body.

With the default `show-details: never` the body is `{"status":"UP"}` and nothing else, on purpose: the
details name your database product, your disk path and whatever your own indicators add. `when-authorized`
shows them to authenticated callers with the right role; `always` is for a laptop and for a management port
that only operators can reach.

### Health groups, liveness and readiness

A **group** is a named subset of the indicators with an address of its own, `/actuator/health/<group>`, and
its own overall status. Groups exist because different askers need different answers.

An orchestrator such as Kubernetes asks two questions, and acts differently on each:

| Probe | Question | On failure | Must include | Must not include |
|---|---|---|---|---|
| **Liveness** | Is this process broken beyond repair? | The container is **restarted** | Only the application's own state | The database, other services |
| **Readiness** | Can this instance take traffic now? | It is taken **out of the load balancer**, not restarted | What a request needs: the database | Things a request can do without |

The reason for the two "must not" cells is the action. If liveness included the database, a database outage
would restart every instance of every service, over and over, and none of those restarts would repair the
database. Readiness is the right place: stop sending traffic, wait.

Boot provides both groups. Out of the box `liveness` contains `livenessState` and `readiness` contains
`readinessState`, the application's own view of itself (it reports "not ready" while starting and while
shutting down). Add what your service needs to be ready:

```yaml
management:
  endpoint:
    health:
      group:
        readiness:
          include: readinessState,db
        payments:                          # a group of your own: /actuator/health/payments
          include: db,paymentProvider
          show-details: always             # a group can have its own settings
```

A group that names an indicator which does not exist stops the application at start-up, with a message that
says which group and which name. That is deliberate: a readiness probe that silently checks nothing is worse
than no start.

### The info endpoint and its contributors

`/actuator/info` is assembled from **info contributors**. Most are off until asked for, which is why a fresh
`/actuator/info` answers `{}`.

| Contributor | Switch | Shows |
|---|---|---|
| `env` | `management.info.env.enabled=true` | Every property that starts with `info.` |
| `build` | on when `META-INF/build-info.properties` exists | Artifact, version, build time. The file is written by the `build-info` goal of the Spring Boot Maven plugin |
| `git` | on when `git.properties` exists | Branch, commit id and time. Written by a Git commit-id plugin |
| `java` | `management.info.java.enabled=true` | JVM vendor and version |
| `os` | `management.info.os.enabled=true` | Operating system name, version, architecture |
| `process` | `management.info.process.enabled=true` | Process id, CPUs, memory |

```yaml
info:                        # top level: these ARE the facts
  team: payments
  contact: payments@example.com
management:
  info:
    env:
      enabled: true          # … and this is the switch that shows them
```

`build` and `git` answer the question asked in every incident: which version is actually running.

### Changing log levels at runtime with loggers

`GET /actuator/loggers/<name>` shows a logger's configured and effective level.
`POST /actuator/loggers/<name>` with the body `{"configuredLevel": "DEBUG"}` changes it in the running
application, with no restart and no redeploy; `{"configuredLevel": null}` hands it back to its parent. The
change is in memory and gone after a restart. It is the tool for "it only happens in production": switch one
package to `DEBUG`, reproduce, switch it back.

It is also a write operation on a production system, and `DEBUG` logs may contain personal data. Treat it
like any other administrative access.

### What production does

- Expose a short, explicit list. Never `"*"`.
- `show-details: when-authorized`, or keep details on a management port that is not routed from outside.
- A separate `management.server.port`, reachable by the orchestrator and the monitoring system only. This is
  the most effective single measure: the public port serves the API and nothing else.
- With Spring Security on the classpath, a security rule for the endpoints
  (`EndpointRequest.toAnyEndpoint()`), usually: `health` open to the probes, the rest for an operator role.
- `env`, `configprops`, `heapdump` and `threaddump` are exposed only where someone needs them, and never
  without authentication.

## 4 · Customising Actuator: health indicators and endpoints of your own

### Writing a health indicator

The built-in indicators know about infrastructure. Only you know what your service needs to be healthy: a
folder it must be able to write to, a provider it cannot work without, a migration that must have run. A
health indicator is a bean with one method.

```java
@Component
public class FeedFolderHealthIndicator implements HealthIndicator {

    private final Path folder;

    public FeedFolderHealthIndicator(@Value("${feeds.folder}") Path folder) {
        this.folder = folder;
    }

    @Override
    public Health health() {
        if (!Files.isDirectory(folder)) {
            return Health.down().withDetail("folder", folder.toString()).withDetail("reason", "missing").build();
        }
        return (Files.isWritable(folder) ? Health.up() : Health.outOfService())
                .withDetail("folder", folder.toString())
                .build();
    }
}
```

- **The name** of the component in `/actuator/health` is the bean name without the suffix `HealthIndicator`:
  this one is `feedFolder`, at `/actuator/health/feedFolder`. That name is what a group's `include` refers to.
- **`Health`** is built with `Health.up()`, `down()`, `outOfService()`, `unknown()` or `status("…")`, any
  number of `withDetail(key, value)`, and `build()`. `Health.down(exception)` adds the exception as the
  detail `error`.
- In Spring Boot 4 the types are in `org.springframework.boot.health.contributor`; in Boot 3 and older they
  are in `org.springframework.boot.actuate.health`. The code is the same.
- `AbstractHealthIndicator` is a base class that wraps the check in a try/catch and reports `DOWN` on any
  exception; `ReactiveHealthIndicator` is the variant for reactive applications.

### Rules for an indicator

- **Cheap.** It runs on every health request, and probes ask every few seconds, from every load balancer.
  One trivial query is fine; a scan or a remote call with a long timeout is not.
- **Never throw.** Catch, and answer `DOWN` with the reason. An indicator that hangs makes the health
  endpoint hang, and the orchestrator reads that as a dead instance.
- **Think about which group it joins.** A check of a dependency belongs in readiness at most, never in
  liveness. A dependency that only some requests need (a recommendation service) usually belongs in neither:
  degrade instead of leaving the load balancer.
- **Details are for operators.** No secrets, no connection strings with passwords.

### Custom statuses and their HTTP codes

A status is a name. You may add your own, and say where it ranks and which HTTP code it answers with:

```yaml
management:
  endpoint:
    health:
      status:
        order: down,out-of-service,degraded,up,unknown
        http-mapping:
          degraded: 200          # visible in the body, but the instance stays in the load balancer
```

### An endpoint of your own

When a question does not fit `health`, `info` or `metrics`, write an endpoint.

```java
@Component
@Endpoint(id = "features")
public class FeaturesEndpoint {

    private final Map<String, Boolean> features = new ConcurrentHashMap<>();

    @ReadOperation
    public Map<String, Boolean> all() {                       // GET /actuator/features
        return features;
    }

    @ReadOperation
    public Boolean one(@Selector String name) {               // GET /actuator/features/{name}
        return features.get(name);                            // null answers 404
    }

    @WriteOperation
    public void set(@Selector String name, boolean enabled) { // POST /actuator/features/{name}  {"enabled": true}
        features.put(name, enabled);
    }

    @DeleteOperation
    public void remove(@Selector String name) {               // DELETE /actuator/features/{name}
        features.remove(name);
    }
}
```

| Annotation | HTTP | Parameters come from |
|---|---|---|
| `@ReadOperation` | `GET` | the query string |
| `@WriteOperation` | `POST` | the JSON body, one property per parameter |
| `@DeleteOperation` | `DELETE` | the query string |
| `@Selector` on a parameter | | a path segment |

`@Endpoint` is technology-neutral: the same class is published over HTTP and over JMX, and takes part in
everything Actuator offers: the exposure list (by its `id`), the `access` property, the base path, the
management port, the index at `/actuator`. `@WebEndpoint` and `@JmxEndpoint` restrict a class to one
technology. A parameter is converted for you (a `String` path segment into an enum, for example), and a value
that cannot be converted answers `400`.

Like every endpoint except `health`, an endpoint of your own is **not exposed over HTTP until its id is in
the exposure list**.

### Adding to info with an InfoContributor

For a fact that has to be computed, implement `InfoContributor`:

```java
@Component
public class RegionInfoContributor implements InfoContributor {
    @Override
    public void contribute(Info.Builder builder) {
        builder.withDetail("region", Map.of("name", System.getenv().getOrDefault("REGION", "local")));
    }
}
```

### Endpoint or controller

| | Actuator endpoint | `@RestController` |
|---|---|---|
| Audience | Operators, probes, monitoring | Clients of the product |
| Address | Under the management base path, on the management port if there is one | In the API |
| Switching and exposing | Configuration: exposure list, `access` | Code |
| Security | One rule for all management endpoints | The API's rules |
| Also over JMX | Yes | No |
| Versioning, validation, error contract | Minimal | Yours |

Operational questions asked through the public API tend to stay unprotected and undocumented. That is the
reason to move them.

## 5 · Metrics with Micrometer

### Meters, names and tags

Actuator measures with **Micrometer**, a facade for monitoring systems in the way SLF4J is one for logging:
the code records against one API, and a registry on the classpath decides where the numbers go.

| Meter | Measures | Example |
|---|---|---|
| `Counter` | A number that only goes up | Orders placed |
| `Gauge` | A value that goes up and down, read when asked | Active connections, heap in use |
| `Timer` | How many times and how long | HTTP requests, a query |
| `DistributionSummary` | How many and how large | Payload sizes |

A meter has a **name** (`http.server.requests`) and **tags**, key-value pairs that split it into series
(`method=GET`, `status=200`, `uri=/api/products/{key}`). One name, many series; you ask for all of them or
narrow down by tag.

Tags must have **few possible values**. The `uri` tag of the request timer is the route's pattern, not the
address that was called: a thousand products are one series, not a thousand. A tag with a user id or an
order number would create a series per user and exhaust the monitoring system. That is the cardinality rule,
and it is the most common mistake with metrics.

### What Boot measures without being asked

| Name | From |
|---|---|
| `http.server.requests` | Every request served by Spring MVC: count, total time, maximum, by method, URI pattern, status, outcome, exception |
| `jvm.memory.used`, `jvm.gc.pause`, `jvm.threads.live` | The JVM |
| `process.cpu.usage`, `process.uptime`, `system.cpu.usage` | The process and the machine |
| `hikaricp.connections.active`, `…pending`, `…acquire` | The connection pool |
| `tomcat.sessions.*`, `logback.events`, `disk.free` | The server, the log events by level, the disk |

`hikaricp.connections.pending` above zero means requests are waiting for a database connection. Together
with the request timer it explains more slow-application incidents than any other pair of numbers.

### Reading the metrics endpoint

`GET /actuator/metrics` lists the names. `GET /actuator/metrics/<name>` shows one meter over all its series,
and the tags that can narrow it:

```
GET /actuator/metrics/http.server.requests?tag=method:GET&tag=status:500
```

```json
{"name":"http.server.requests","baseUnit":"seconds",
 "measurements":[{"statistic":"COUNT","value":3.0},{"statistic":"TOTAL_TIME","value":0.42},{"statistic":"MAX","value":0.31}],
 "availableTags":[{"tag":"uri","values":["/api/orders","/api/orders/{id}"]}]}
```

- `COUNT` and `TOTAL_TIME` are since the application started; the mean is one divided by the other.
- `MAX` is the maximum of a recent time window and falls back when nothing slow happens.
- `tag=key:value` can be repeated; `availableTags` shows what is left to filter on.
- A combination of tags that has never been recorded answers `404`: the series does not exist yet.
- A request is recorded after its response has been written, so the count may lag by a moment.

### A meter of your own

Inject the `MeterRegistry` and record. Create the meter once, not per call:

```java
@Service
public class CheckoutService {

    private final Counter rejected;

    public CheckoutService(MeterRegistry registry) {
        this.rejected = Counter.builder("checkout.rejected")
                .description("Checkouts refused by a business rule")
                .tag("reason", "out-of-stock")
                .register(registry);
    }

    public void refuse() {
        rejected.increment();
    }
}
```

`@Timed` on a method, and `Timer.record(() -> …)`, do the same for durations.

### From the endpoint to a monitoring system

`/actuator/metrics` is for a person looking at one number now. It keeps no history and draws no graph.
In production the numbers leave the application: add a registry such as `micrometer-registry-prometheus` and
Actuator serves `/actuator/prometheus`, which Prometheus scrapes every few seconds; a dashboard and alerts
are built on what it stores. Other registries push instead (to an OpenTelemetry collector, Datadog,
CloudWatch). The code that records does not change.

## Interview questions

1. **How is a many-to-many relationship stored, and how do you map it?**
   In a third table, the join table, with a foreign key to each side and the pair as its primary key. One
   entity carries `@ManyToMany` with `@JoinTable` (name, `joinColumns`, `inverseJoinColumns`); the other, if
   mapped at all, carries `@ManyToMany(mappedBy = "…")`. The join table has no entity.

2. **What is the owning side, and what happens if you change only the inverse side?**
   The owning side is the one Hibernate reads when it writes the key: the side with `@JoinColumn` or
   `@JoinTable`. The inverse side has `mappedBy` and is a view. A change made only there is not written.

3. **Which cascade types are there, and which would you put on a `@ManyToMany`?**
   `PERSIST`, `MERGE`, `REMOVE`, `REFRESH`, `DETACH` and `ALL`. On a many-to-many none, or `PERSIST` and
   `MERGE` at most. `REMOVE` would delete entities that other owners still reference.

4. **What is the difference between `CascadeType.REMOVE` and `orphanRemoval = true`?**
   `REMOVE` deletes the children when the parent is deleted. Orphan removal also deletes a child that is
   taken out of the parent's collection. It exists for `@OneToMany` and `@OneToOne` only.

5. **What are the default fetch types, and what do you change?**
   To-one relationships are `EAGER`, to-many are `LAZY`. Make the to-one side `LAZY` explicitly, and load
   more per query where a use case needs it.

6. **What is the N+1 problem?**
   One statement loads N parents, and then a lazy relationship is read for each of them with one statement
   each. The number of round trips grows with the data. It usually happens in a mapper or a serializer, not
   in a loop someone wrote on purpose.

7. **How do you detect it?**
   In the SQL log (`org.hibernate.SQL` at `DEBUG`): the same child `select` repeated with a different id.
   To keep it away, a test that asserts on Hibernate's statement count for the use case.

8. **How do you fix it, and what are the limits of each fix?**
   `join fetch` or `@EntityGraph`: one statement with a join, but no paging with a collection and not two
   collections at once. Batch fetching (`@BatchSize`, `default_batch_fetch_size`): works everywhere, N/size+1
   statements. For a paged list: page the parents, then fetch each collection for that page with one
   statement.

9. **Why is `FetchType.EAGER` not a fix for N+1?**
   For queries Hibernate still loads each eager collection separately, so the statements are still sent. And
   it loads the collection for every use of the entity and cannot be switched off per query.

10. **What does Spring Boot Actuator give you, and what is exposed by default?**
    Production-ready endpoints for health, info, metrics, loggers, mappings, the environment and more, over
    HTTP under `/actuator` and over JMX, plus Micrometer. Over HTTP only `health` is exposed by default, and
    it shows a status without details.

11. **How do you expose an endpoint, and what does a caller get from one that is not exposed?**
    `management.endpoints.web.exposure.include` with a list of ids. An endpoint that is not exposed answers
    `404`. Access to an endpoint (`management.endpoint.<id>.access`) and who may call it (Spring Security)
    are separate decisions.

12. **What is the difference between liveness and readiness?**
    Liveness asks whether the process must be restarted; it must not depend on external systems. Readiness
    asks whether the instance can take traffic; it includes what a request needs, such as the database. A
    failed readiness probe takes the instance out of the load balancer without restarting it.

13. **How do you write a custom health indicator, and what must it not do?**
    A bean that implements `HealthIndicator` and returns a `Health` with a status and details; its component
    name is the bean name without `HealthIndicator`. It must be cheap and must not throw or hang, because it
    runs on every probe.

14. **When do you write an `@Endpoint` instead of a `@RestController`?**
    When the question is operational. An endpoint lives under the management path and port, is exposed and
    restricted by configuration, is covered by the management security rule and is available over JMX too.

15. **How do you find out how long one route takes?**
    `GET /actuator/metrics/http.server.requests` with tags, for example `tag=uri:/api/products/{key}` and
    `tag=method:GET`: `COUNT`, `TOTAL_TIME` and `MAX`. The `uri` tag is the route's pattern, which keeps the
    number of series small.

16. **How would you secure Actuator in production?**
    A short exposure list, details only `when-authorized`, a separate management port that is not reachable
    from outside, and a Spring Security rule for the endpoints.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

ShopCentral with a complete catalogue model, and an application that answers questions about itself.

- A product can be listed in several categories. A third `V3` migration creates the join table
  `product_categories` and fills it; `ProductEntity` and `CategoryEntity` are the two sides of a
  `@ManyToMany`. `PUT /api/products/{key}/categories` writes it, and a product is found under each of its
  categories.
- `DELETE /api/products/{key}/variants/{sku}` removes one variant, by orphan removal.
- `GET /api/products` costs the same number of SQL statements for a page of two products as for a page of
  ten, and a test counts them.
- Spring Boot Actuator is configured: six endpoints exposed under `/actuator`, health with components,
  liveness and readiness probes, a health group of your own, and `info` with the application, the build, the
  JVM and the operating system.
- A health indicator of your own, `serviceDatabase`, says whether the application is connected to the
  database it owns and how far it is migrated. It replaces `GET /api/system/database`, which is deleted.
- An endpoint of your own, `/actuator/catalog`, says how big the catalogue is.

Still one Spring Boot application on port 8080. Prices and orders stay in memory until the next session.

## Feature brief

**As** the team that runs ShopCentral, **we want** a product to appear in every category it belongs to, a
product list whose cost does not grow with the page, and an application that tells an operator whether it is
healthy, what it is and how it performs, **so that** merchandising is not limited by the data model, the
catalogue stays fast as it grows, and the next four days of splitting it into services start from something
that can be probed and measured.

Acceptance criteria:

1. `./mvnw verify` is green with **7 tests in the starter module and 166 in the application, none skipped**.
2. `flyway_schema_history` shows three migrations with `success = 1`. `product_categories` has no entity
   class and no repository.
3. `GET /api/products/denim-jacket` shows `"categoryKeys":["men","women"]`, and the jacket is in the list of
   `?category=women` and of `?category=men`, once in each.
4. Deleting a variant deletes its row; deleting a product deletes its rows of the join table and no category.
5. `GET /api/products?size=5` sends four SQL statements. `NPlusOneTest` is green.
6. `GET /actuator` lists `health`, `info`, `metrics`, `loggers`, `mappings` and `catalog`, and nothing else.
   `GET /actuator/env` answers 404.
7. `GET /actuator/health/readiness` shows `readinessState`, `db` and `serviceDatabase`.
   `GET /actuator/health/liveness` does not depend on the database.
8. `GET /api/system/database` answers 404; `SystemController` and `DatabaseInfo` are gone, and so is their
   request in `http/system.http`.
9. `GET /actuator/metrics/http.server.requests` with the tags of the product route shows a count that goes up
   by one per request.

How you work: a copy of the starter (or a branch), a green build after every lab, a commit after every lab if
you use Git.

## Before the session

**You need** JDK 17 or newer, your IDE, and a running Docker engine with the `mysql:8.4` image, as installed
with the course's [set-up guide](../../SETUP.md).

**Open the starter.** Copy this session's `starter/` folder to a place of your own, **inside your home
folder**, and open the copy in your IDE as a Maven project. (Colima and Rancher Desktop share only the home
folder with containers; MySQL's start-up script is mounted from the project.) The starter is yesterday's
session, finished, plus some code that is not today's lesson.

**Start MySQL with an empty database**, in the folder that holds `compose.yaml`:

```
docker compose down -v
docker compose up -d --wait
docker compose ps
```

```
NAME           IMAGE       …   STATUS                    PORTS
sbmc-mysql-1   mysql:8.4   …   Up 10 seconds (healthy)   127.0.0.1:3306->3306/tcp
```

`down -v` deletes yesterday's data volume. Do it: Flyway keeps a checksum of every migration it ran, your
database has the checksums of the files you typed yesterday, and the starter's files may differ from yours by
a space. An empty database is migrated from the starter's own files.

**The commands of the session.**

| | macOS, Linux | Windows (PowerShell) |
|---|---|---|
| Build and test everything | `./mvnw verify` | `.\mvnw.cmd verify` |
| The same from scratch | `./mvnw clean verify` | `.\mvnw.cmd clean verify` |
| Run one test class | `./mvnw test -pl shopcentral-app -am -Dtest=NPlusOneTest -Dsurefire.failIfNoSpecifiedTests=false` | `.\mvnw.cmd test -pl shopcentral-app -am "-Dtest=NPlusOneTest" "-Dsurefire.failIfNoSpecifiedTests=false"` |
| Build the JAR without tests | `./mvnw -q package -DskipTests` | `.\mvnw.cmd -q package -DskipTests` |
| Run the application | `java -jar shopcentral-app/target/shopcentral.jar` | the same |
| Run it with the SQL log | `java -jar shopcentral-app/target/shopcentral.jar --spring.profiles.active=dev` | the same |
| Look into the database | `docker compose exec mysql mysql -ushopcentral -pshopcentral catalog -e "show tables"` | the same |

`-pl shopcentral-app -am` builds the application and the module it needs; the last option keeps Maven from
complaining that the other module has no test of that name. Running a test class from your IDE is equivalent
and quicker. In PowerShell, put every `-D…` argument that contains a dot in double quotes. The `mysql`
command prints a warning about the password before every answer; the guide leaves it out.

After a change, the cycle is always the same: stop the application (Ctrl+C), build the JAR, run it.

**New today: one command for all of it.** `./run.sh` (Windows: `run.cmd`) starts MySQL with Compose, builds
the JAR if there is none, starts the application in the background and waits until it answers
`/actuator/health`; `./run.sh --build` builds again first; `./stop.sh` (`stop.cmd`) stops the application and
leaves MySQL running. The log is in `logs/shopcentral.log`. Arguments for the application go in `RUN_ARGS`:

```
macOS, Linux:    RUN_ARGS=--spring.profiles.active=dev ./run.sh --build
PowerShell:      $env:RUN_ARGS="--spring.profiles.active=dev"; .\run.cmd --build
```

The labs show `java -jar` in a terminal of its own, because today you read the log as it scrolls. Use
whichever you prefer.

**Run the first build.** The tests start a MySQL container of their own, on a free port, so they need Docker
but not the Compose container. Expected, after about half a minute:

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
…
[WARNING] Tests run: 166, Failures: 0, Errors: 0, Skipped: 39
[INFO] BUILD SUCCESS
```

The 39 skipped tests are today's work. Each carries `@Disabled("enable in Lab N")`, on the class or on the
method, and each lab enables its own.

**See where you start.** Build the JAR, run the application and send four requests, with the files in
`http/`, with Postman, or with `curl`:

```
GET http://localhost:8080/api/products/denim-jacket
GET http://localhost:8080/api/system/database
GET http://localhost:8080/actuator
GET http://localhost:8080/actuator/health
```

```
{"key":"denim-jacket",…,"categoryKey":"men",…,"categoryKeys":["men"]}
{"product":"MySQL","version":"8.4.13","database":"catalog","visibleDatabases":["catalog","inventory","notification","orders","pricing"]}
{"_links":{"self":{…},"health":{"href":"http://localhost:8080/actuator/health","templated":false},"health-path":{…}}}
{"groups":["liveness","readiness"],"status":"UP"}
```

One category per product; a route of Day 1 that reports on the database; and Actuator, present but
unconfigured: one endpoint, which says `UP` and nothing more. Stop the application.

**Ports.** Every port can be set from the environment, and the tests are not affected by any of it.

| Variable | Default | Read by |
|---|---|---|
| `MYSQL_PORT` | 3306 | `compose.yaml` (the port published on your machine), the application, the run scripts |
| `SERVER_PORT` | 8080 | the application, the run scripts |
| `MYSQL_HOST`, `MYSQL_USER`, `MYSQL_PASSWORD` | `localhost`, `shopcentral`, `shopcentral` | the application; the last two also `compose.yaml` |

```
macOS, Linux:    MYSQL_PORT=13306 docker compose up -d --wait
                 MYSQL_PORT=13306 SERVER_PORT=18080 java -jar shopcentral-app/target/shopcentral.jar

PowerShell:      $env:MYSQL_PORT=13306; $env:SERVER_PORT=18080       (once per terminal window)
                 docker compose up -d --wait
                 java -jar shopcentral-app/target/shopcentral.jar
```

With another server port, change the first line of the files in `http/` to match
(`@host = http://localhost:18080`) and the `baseUrl` variable of the Postman environment.

**What is already there.** So that the labs stay on today's subject, the starter has:

- For Lab 1, everything outside the entities: the domain `Product` knows its `categoryKeys`,
  `ProductService.categorise` and `removeVariant`, the two new routes in `ProductController`,
  `categoryKeys` in the response, and `CategoryJpaRepository.findByCategoryKeyIn`. They compile and run; the
  categories are just never read from or written to the database.
- For Lab 3, the dependency `spring-boot-starter-actuator` in `shopcentral-app/pom.xml`, and the `build-info`
  goal on the Spring Boot Maven plugin. The dependency is there from the start because the test of Lab 4
  needs its types to compile, and because the run scripts ask the health endpoint.
- For Lab 4, `ProductService.countByStatus`, the property `shopcentral.database.name: catalog`, and the two
  classes of the lab as skeletons with their constructors.
- `http/system.http` and the Postman collection (folder "System") already hold today's Actuator requests.
  Until their lab they answer 404, and two tests of `ApiCollectionsTest`, which check every request against
  the routes, are disabled until Lab 4.
- `run.sh`, `stop.sh`, `run.cmd`, `stop.cmd`.

**Finding your way.** The starter has `TODO(lab-x.y)` comments, x the lab and y the step. IntelliJ IDEA lists
them under *View → Tool Windows → TODO*; in VS Code search for `TODO(lab-`. A step without a marker creates a
new file, changes configuration you wrote earlier, or enables tests. The guide calls
`shopcentral-app/src/main/java/com/shopcentral/catalog/product/infrastructure/` simply `infrastructure/`, and
`shopcentral-app/src/main/resources/` simply `resources/`.

**For the trainer: the clock.** Lab minutes include the few minutes of teaching from the study notes that
open each lab.

| Time | Block |
|---|---|
| 09:00 | The day's opening: where the system is, what today adds (10) |
| 09:10 | The feature brief, the starter (5) |
| 09:15 | Lab 1 (20) |
| 09:35 | Lab 2 (25) |
| 10:00 | Lab 3, first part: study notes §3, then steps 1 and 2 (10) |
| 10:10 | **Break.** The build is green and the application starts with five endpoints |
| 10:25 | Lab 3, second part: steps 3 to 5, Verify (15) |
| 10:40 | Lab 4 (20) |
| 11:00 | Lab 5 (10) |
| 11:10 | Ship it and wrap-up (15) |
| 11:25 | Break; Session 2 at 11:40 |

The break comes 60 minutes into the session, inside Lab 3, after its step 2. If the room is behind at 10:00,
teach §3 before the break and do all of Lab 3 after it; Lab 4 is the lab with the most typing, so take the
minutes from the wrap-up, not from there.

## Lab 1 · `@ManyToMany`, the owning side, cascade and orphan removal (20 min)

### Problem

A denim jacket is sold to men and to women, and a silk scarf too. The model allows one category per product:
`products.category_key`. Merchandising has asked for a second category three times. And there is no way to
remove a single variant: the only `DELETE` removes the whole product.

### Concept

Many products, many categories: neither table can hold the other's key, so a join table holds the pairs.
`@JoinTable` on `ProductEntity.categories` makes the product the owning side; `CategoryEntity.products` says
`mappedBy` and is a view. No cascade on a many-to-many: a category is not part of a product. Orphan removal
is for parts, and the variants have had it since yesterday. Recap in
[Study notes §1 · Relationships](#1--relationships-many-to-many-the-owning-side-cascade-and-orphan-removal).

### Steps

1. **The join table, as a migration.** Create `resources/db/migration/V3__product_categories.sql` (two
   underscores after `V3`):

   ```sql
   -- A product can be listed in several categories, and a category lists many products: many-to-many.
   -- Neither table can carry the other's key, so the pairs get a table of their own, the join table.
   -- products.category_key stays: it is the product's main category.

   CREATE TABLE product_categories (
       product_id  BIGINT NOT NULL,
       category_id BIGINT NOT NULL,
       -- The pair is the key: a product is in a category once.
       PRIMARY KEY (product_id, category_id),
       CONSTRAINT fk_product_categories_product  FOREIGN KEY (product_id)  REFERENCES products (id),
       CONSTRAINT fk_product_categories_category FOREIGN KEY (category_id) REFERENCES categories (id)
   );

   -- Every product that exists is listed in its main category.
   INSERT INTO product_categories (product_id, category_id)
   SELECT p.id, c.id FROM products p JOIN categories c ON c.category_key = p.category_key;

   -- And two of them in a second one.
   INSERT INTO product_categories (product_id, category_id) VALUES
       ((SELECT id FROM products WHERE product_key = 'silk-scarf'),   (SELECT id FROM categories WHERE category_key = 'men')),
       ((SELECT id FROM products WHERE product_key = 'denim-jacket'), (SELECT id FROM categories WHERE category_key = 'women'));
   ```

   The first `INSERT` is the part people forget: a migration that adds a structure also has to move the data
   that exists into it. The comments are optional when you type; the statements are not.

2. **`TODO(lab-1.2)` The owning side.** In `infrastructure/ProductEntity.java`, replace the TODO comment and
   `@Transient`:

   ```java
       /**
        * The owning side: @JoinTable is here, and only changes to this set are written to product_categories.
        * No cascade: a category is not part of a product. A Set, because a pair exists once.
        */
       @ManyToMany
       @JoinTable(name = "product_categories",
               joinColumns = @JoinColumn(name = "product_id"),
               inverseJoinColumns = @JoinColumn(name = "category_id"))
       private Set<CategoryEntity> categories = new LinkedHashSet<>();
   ```

   Import `JoinColumn`, `JoinTable` and `ManyToMany` from `jakarta.persistence`, and remove the import of
   `Transient`.

3. **`TODO(lab-1.3)` Change the set, do not replace it.** A few lines below, the body of `listIn`:

   ```java
       public void listIn(Collection<CategoryEntity> wanted) {
           categories.retainAll(wanted);
           categories.addAll(wanted);
       }
   ```

   Hibernate compares the set with what it loaded: what `retainAll` threw out becomes a `delete` from the
   join table, what `addAll` brought in becomes an `insert`.

4. **`TODO(lab-1.4)` The inverse side.** In `infrastructure/CategoryEntity.java`, replace the TODO comment
   and `@Transient`:

   ```java
       /** The inverse side: mappedBy names the field of ProductEntity that owns the join table. Read-only. */
       @ManyToMany(mappedBy = "categories")
       private Set<ProductEntity> products = new LinkedHashSet<>();
   ```

   Import `jakarta.persistence.ManyToMany` and remove the import of `Transient`.

5. **`TODO(lab-1.5)` Search through the join table.** In `infrastructure/ProductJpaRepository.java`, in the
   `@Query` of `search`, replace the line with `p.categoryKey` and delete the TODO comment:

   ```java
                 and (:anyCategory = true or exists (select c from p.categories c where c.categoryKey in :categoryKeys))
   ```

   `exists`, not a join: a product listed in two of the wanted categories would be on the page twice with a
   join, and the count would be wrong.

6. **`TODO(lab-1.6)` Write the categories when a product is saved.** In
   `infrastructure/JpaProductRepository.java`, in `save`, replace the TODO comment:

   ```java
           entity.listIn(categories.findByCategoryKeyIn(product.categoryKeys()));
   ```

   Reading needs no change: `toDomain` at the bottom of the file has called `getCategories()` all along, and
   until a minute ago the set was always empty.

7. **Enable the tests.** Search the test sources for `enable in Lab 1` and delete all five lines: above the
   classes `ProductCategoryRelationshipTest` and `ProductCategoriesApiTest`, and above three tests in
   `FlywayMigrationTest`, which count three migrations and six tables from now on. Remove the import of
   `Disabled` where your IDE marks it as unused.

### Verify

```
./mvnw verify
```

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.jpa.FlywayMigrationTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.jpa.ProductCategoriesApiTest
[INFO] Tests run: 9, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.jpa.ProductCategoryRelationshipTest
…
[WARNING] Tests run: 166, Failures: 0, Errors: 0, Skipped: 22
[INFO] BUILD SUCCESS
```

Open `ProductCategoryRelationshipTest` and read two tests side by side:
`aChangeOnTheOwningSideIsWrittenToTheJoinTable` and `aChangeOnTheInverseSideAloneIsNotWritten`. They differ
in one line, and only one of them changes the database.

Start the application with the `dev` profile, which logs the SQL:

```
java -jar shopcentral-app/target/shopcentral.jar --spring.profiles.active=dev
```

In the start-up log:

```
o.f.core.internal.command.DbMigrate      : Migrating schema `catalog` to version "3 - product categories"
o.f.core.internal.command.DbMigrate      : Successfully applied 1 migration to schema `catalog`, now at version v3 (execution time 00:00.127s)
```

In a second terminal, the join table, made readable:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral catalog -e "select p.product_key, c.category_key from product_categories pc join products p on p.id = pc.product_id join categories c on c.id = pc.category_id order by p.id, c.id"
```

```
product_key	category_key
cotton-kurta	women
silk-scarf	women
silk-scarf	men
linen-shirt	men
denim-jacket	women
denim-jacket	men
rain-jacket	men
boom-speaker	audio
studio-headphones	audio
cast-iron-pan	kitchen
chef-knife	kitchen
java-handbook	books
wool-jumper	men
```

Twelve rows from the migration. The thirteenth, `wool-jumper`, was written by your step 6: the `dev` profile
imports a supplier feed at start-up, and the import saves a product.

```
GET http://localhost:8080/api/products/denim-jacket
```

```
{"key":"denim-jacket","name":"Denim Jacket",…,"categoryKey":"men","status":"PUBLISHED","variants":[…],"categoryKeys":["men","women"]}
```

Now write through the relationship, with four requests of `http/products.http`: "Create: 201", "Add a variant
to it: 201", and then "List it in a second category":

```
PUT http://localhost:8080/api/products/desk-lamp/categories
Content-Type: application/json

{"categoryKeys": ["home", "electronics"]}
```

```
HTTP/1.1 200

{"key":"desk-lamp","name":"Desk Lamp",…,"categoryKey":"home","status":"DRAFT","variants":[{"sku":"DESK-LAMP-BLK","name":"Black"}],"categoryKeys":["home","electronics"]}
```

The last statement of that request in the log:

```
org.hibernate.SQL           : insert into product_categories (product_id,category_id) values (?,?)
org.hibernate.orm.jdbc.bind : binding parameter (1:BIGINT) <- [12]
org.hibernate.orm.jdbc.bind : binding parameter (2:BIGINT) <- [4]
```

One row inserted, for `electronics`. The row for `home` was there and was left alone; nothing was written to
`categories`. (Your product id may differ.) Send the same `PUT` again: no `insert` at all. Then "Remove the
variant: 204":

```
DELETE http://localhost:8080/api/products/desk-lamp/variants/DESK-LAMP-BLK
```

```
org.hibernate.SQL           : delete from variants where id=?
```

The service only took the variant out of the product's list. Orphan removal made that a `DELETE`. Finally
"Delete it: 204":

```
DELETE http://localhost:8080/api/products/desk-lamp
```

```
org.hibernate.SQL           : delete from product_categories where product_id=?
org.hibernate.SQL           : delete from products where id=?
```

```
docker compose exec mysql mysql -ushopcentral -pshopcentral catalog -e "select count(*) from categories"
```

```
count(*)
8
```

The product took its rows of the join table with it, without any cascade, and all eight categories are still
there. Leave the application running for Lab 2.

### Watch out

- **Only the owning side is written.** `category.getProducts().add(product)` compiles, runs and changes
  nothing. If a relationship "does not save", look for which side has `mappedBy`.
- **`mappedBy` names a Java field**, `"categories"`, not a table or a column.
- **Without `mappedBy`** on `CategoryEntity.products` Hibernate assumes a second relationship with a join
  table of its own, and `validate` stops the start with a missing table.
- **No `cascade = CascadeType.ALL` here.** It is on `variants`, three lines above, and it is tempting to
  copy. On the many-to-many it would make deleting one product delete its categories.
- **`joinColumns` is the column that points at this entity**, `inverseJoinColumns` the one that points at the
  other. Swapped, the application starts (both are `BIGINT`) and writes category ids into `product_id`.
- **A typo in `V3`.** MySQL has no transactional DDL: if the `CREATE TABLE` runs and an `INSERT` fails, the
  table stays and Flyway records a failed migration. Fix the file and reset the local database
  ([Troubleshooting](#troubleshooting)).
- The order of a `Set` is not a contract. `categoryKeys` comes back as the main category first and the
  others by key because the domain `Product` sorts them, not because the database does.

### Challenge

In `ProductCategoryRelationshipTest`, write a test that deletes the category `men` with
`categories.delete(…)` and `categories.flush()`. Predict the outcome from the table in
[Study notes §1](#the-owning-side-of-a-many-to-many-and-mappedby) before you run it. Which statement was
sent, and which was not? What would the code have to do first for the delete to succeed?

### In the real world

The join table rarely stays a pure pair. The first request is usually an order ("the jacket should come
first under Men"), the second a date range ("listed under Sale until Sunday"). At that point
`product_categories` gets columns and becomes an entity with two `@ManyToOne`, and the `@ManyToMany`
disappears. Teams that expect this map the association entity from day one. The other real-world habit is
the one you used in step 1: the schema change and the data move travel in the same migration, so there is no
moment in which the new structure exists and is empty.

## Lab 2 · The N+1 problem, caught in the SQL log and fixed (25 min)

### Problem

The product list answers correctly and quickly, with eleven products. Nobody has looked at what it sends to
the database. Yesterday it sent one statement more per product, for the variants; since Lab 1 it also reads
each product's categories. The list page of a real catalogue has fifty products on it.

### Concept

One statement loads the page, then every lazy collection of every product is loaded by itself: N+1, here
2N+1. It is found in the SQL log and kept away by a test that counts statements. `EAGER` does not fix it. A
fetch join does, but not together with paging and not for two collections at once; so the page is read
first, and each collection for that page with one statement. Recap in
[Study notes §2 · The N+1 problem](#2--the-n1-problem-and-its-fixes).

### Steps

1. **Count.** The application runs with the `dev` profile. Clear the terminal it runs in, send

   ```
   GET http://localhost:8080/api/products?size=5
   ```

   and count the lines that contain `org.hibernate.SQL`. Without the parameter lines:

   ```
   org.hibernate.SQL : select pe1_0.id,… from products pe1_0 where … order by pe1_0.id limit ?
   org.hibernate.SQL : select count(*) from products pe1_0 where …
   org.hibernate.SQL : select v1_0.product_id,v1_0.id,v1_0.name,v1_0.sku from variants v1_0 where v1_0.product_id=? order by v1_0.id
   org.hibernate.SQL : select c1_0.product_id,c1_1.id,c1_1.category_key,… from product_categories c1_0 join categories c1_1 on c1_1.id=c1_0.category_id where c1_0.product_id=?
   org.hibernate.SQL : select v1_0.product_id,v1_0.id,v1_0.name,v1_0.sku from variants v1_0 where v1_0.product_id=? order by v1_0.id
   org.hibernate.SQL : select c1_0.product_id,c1_1.id,c1_1.category_key,… from product_categories c1_0 join categories c1_1 on c1_1.id=c1_0.category_id where c1_0.product_id=?
   … three more pairs, for the product ids 3, 4 and 5
   ```

   **Twelve statements for five products**: the page, its count, and two per product. Now the whole list,
   `GET http://localhost:8080/api/products`: **23 statements** for eleven products (the count is skipped
   when the first page is also the last). Write both numbers down. Stop the application.

2. **Make a test say it.** Delete the line `@Disabled("enable in Lab 2")` above the class `NPlusOneTest` (in
   `shopcentral-app/src/test/java/com/shopcentral/jpa/`), remove the unused import, read the test, and run it:

   ```
   ./mvnw test -pl shopcentral-app -am -Dtest=NPlusOneTest -Dsurefire.failIfNoSpecifiedTests=false
   ```

   ```
   [ERROR] Tests run: 4, Failures: 1, Errors: 1, Skipped: 0, Time elapsed: … <<< FAILURE! -- in com.shopcentral.jpa.NPlusOneTest
   [ERROR] com.shopcentral.jpa.NPlusOneTest.aJoinFetchReadsTheVariantsOfEveryProductInOneStatement … <<< ERROR!
   java.lang.UnsupportedOperationException: TODO(lab-2.3)
   [ERROR] com.shopcentral.jpa.NPlusOneTest.theProductListCostsTheSameNumberOfStatementsForTwoProductsAsForTen … <<< FAILURE!
   expected: 4L
    but was: 6L
   ```

   Two red, two green. `walkingALazyCollectionProductByProductCostsOneStatementPerProduct` is green and will
   stay green: it shows the problem (1 + 10) on purpose. The failure is the product list: six statements for
   a page of two, where four are enough.

3. **`TODO(lab-2.3)` The variants of a whole page in one statement.** In
   `infrastructure/ProductJpaRepository.java`, replace the first placeholder (the comment, `default` and the
   body) with a query:

   ```java
       /** One statement that reads the variants of every product of a page. The products are the ones already loaded. */
       @Query("select distinct p from ProductEntity p left join fetch p.variants where p in :products")
       List<ProductEntity> fetchVariantsOf(@Param("products") Collection<ProductEntity> products);
   ```

4. **`TODO(lab-2.4)` The same for the categories.** Replace the second placeholder:

   ```java
       /** The same for the categories. Two statements, not one: a join over both collections multiplies the rows. */
       @Query("select distinct p from ProductEntity p left join fetch p.categories where p in :products")
       List<ProductEntity> fetchCategoriesOf(@Param("products") Collection<ProductEntity> products);
   ```

   Delete the two comment lines above them that explain the placeholders.

5. **`TODO(lab-2.5)` Fetch before mapping.** In `infrastructure/JpaProductRepository.java`, in `find`,
   replace the TODO comment, between the call of `jpa.search` and the line that maps with `toDomain`:

   ```java
           // Without these lines, toDomain reads the variants and the categories of each product with a statement
           // of its own: 1 for the page and 2 for every product on it.
           if (!page.isEmpty()) {
               jpa.fetchVariantsOf(page.getContent());
               jpa.fetchCategoriesOf(page.getContent());
           }
   ```

   The results are thrown away, and that is correct. The queries return the same `ProductEntity` objects the
   page already holds, because all three run in one transaction and so in one persistence context. What
   changed is that their collections are filled in. `toDomain` then reads them without a statement.

### Verify

```
./mvnw verify
```

```
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.jpa.NPlusOneTest
…
[WARNING] Tests run: 166, Failures: 0, Errors: 0, Skipped: 18
[INFO] BUILD SUCCESS
```

Start the application with the `dev` profile again, clear the terminal and repeat the request of step 1,
`GET http://localhost:8080/api/products?size=5`:

```
org.hibernate.SQL : select pe1_0.id,… from products pe1_0 where … order by pe1_0.id limit ?
org.hibernate.SQL : select count(*) from products pe1_0 where …
org.hibernate.SQL : select distinct pe1_0.id,…,v1_0.product_id,v1_0.id,v1_0.name,v1_0.sku from products pe1_0 left join variants v1_0 on pe1_0.id=v1_0.product_id where pe1_0.id in (?,?,?,?,?) order by v1_0.id
org.hibernate.SQL : select distinct pe1_0.id,…,c1_0.product_id,c1_1.id,c1_1.category_key,… from products pe1_0 left join product_categories c1_0 on pe1_0.id=c1_0.product_id left join categories c1_1 on c1_1.id=c1_0.category_id where pe1_0.id in (?,?,?,?,?)
```

| Request | Before | After |
|---|---|---|
| `GET /api/products?size=5` | 12 statements | **4** |
| `GET /api/products` (eleven products) | 23 statements | **3** |

There is no `… from variants where product_id=?` left. The number no longer depends on the page. Stop the
application.

### Watch out

- **Do not put `join fetch` into `search` itself.** A collection fetch together with a `Pageable` makes
  Hibernate read every matching row and cut the page in memory; it warns with `HHH90003004` and works, until
  the table is large.
- **Do not fetch both collections in one query.** `variants` is a `List`; two bags in one fetch are a
  `MultipleBagFetchException`, and with `Set`s the result would be variants × categories rows per product.
- **`join fetch`, not `join`.** A plain `left join p.variants` joins, filters, and leaves the collection
  lazy. The statement count does not move, and the SQL looks plausible.
- **The transaction is what makes step 5 work.** `find` is `@Transactional(readOnly = true)`. Without one,
  each repository call has its own persistence context, the fetch queries fill other objects than the ones on
  the page, and `toDomain` fails with a `LazyInitializationException`.
- **`default` left in front of the method** in step 3 or 4: an interface method with `default` must have a
  body, and the compiler says so. Delete `default` and the body together.
- **Counting in the test, not in your head.** `NPlusOneTest` clears the persistence context before it counts.
  Entities that are already loaded cost nothing, and a count taken after a warm-up is too low.
- A single product (`GET /api/products/{key}`) still costs three statements: the product, its variants, its
  categories. That is 1 + 2, not N+1: there is no N.

### Challenge

Comment out the three lines inside `find` again, start the application with batch fetching instead, and
count the statements of `GET /api/products?size=5`:

```
java -jar shopcentral-app/target/shopcentral.jar --spring.profiles.active=dev --spring.jpa.properties.hibernate.default_batch_fetch_size=20
```

How do the statements differ from the ones of your fix? Which of the two would you keep if the product got a
third collection next month, and what would `NPlusOneTest` say in each case? Put the three lines back.

### In the real world

N+1 is the most common performance defect in applications that use an ORM, and it is almost never found in
review, because the code that causes it looks like ordinary Java. Teams that take it seriously do three
things. They set `default_batch_fetch_size` as a safety net for everything nobody tuned. They read lists
through projections wherever the screen shows a few columns, so that there are no entities to lazy-load. And
they put statement counts into tests for the handful of requests that matter, exactly as `NPlusOneTest` does,
so that the number is a decision and not an accident. In production the same number shows up as a metric: a
request whose statement count grows with its page size is visible in any tracing tool long before users
complain.

## Lab 3 · Actuator: introduction, exposing and configuring endpoints, health groups, `info` (25 min)

### Problem

An operator asks: is ShopCentral up, can it reach its database, which build is running, and can I see what
the catalogue package logs without a restart? Today the answers are a route somebody wrote on Day 1 and a
look at the terminal. From Day 4 there will be eight applications, and something has to probe each of them.

### Concept

Actuator is one dependency. It brings endpoints, and publishes them over HTTP under `/actuator`: only
`health` unless the exposure list says more, and `health` without details unless `show-details` says so. A
health group is a named subset of the indicators; `liveness` and `readiness` are the two an orchestrator
asks. `info` is empty until contributors are switched on. Recap in
[Study notes §3 · Spring Boot Actuator](#3--spring-boot-actuator-endpoints-exposure-and-configuration).

### Steps

1. **Read what one dependency gave you.** Open `shopcentral-app/pom.xml` and find
   `spring-boot-starter-actuator`. That is all there is; you saw its effect before the session:
   `GET /actuator` lists one endpoint, and `GET /actuator/health` answers
   `{"groups":["liveness","readiness"],"status":"UP"}`. In the start-up log:

   ```
   o.s.b.a.e.web.EndpointLinksResolver      : Exposing 1 endpoint beneath base path '/actuator'
   ```

   Further down in the POM, the `build-info` goal on `spring-boot-maven-plugin` writes
   `META-INF/build-info.properties` into the JAR. Step 4 shows it.

2. **`TODO(lab-3.2)` Expose more than health.** In `resources/application.yml`, replace the five comment
   lines about Actuator with the beginning of a `management` block, at the left margin like `server:`:

   ```yaml
   # Actuator: what the application says about itself, under /actuator. Only "health" is exposed over HTTP unless
   # this list says otherwise; "*" would expose everything, including endpoints that show configuration.
   management:
     endpoints:
       web:
         exposure:
           include: health,info,metrics,loggers,mappings
   ```

   Build the JAR and start the application: the log now says `Exposing 5 endpoints`, and `GET /actuator`
   lists them. **This is the point for the break.**

3. **`TODO(lab-3.3)` Health with components, probes and two groups.** Continue the same block: `endpoint`
   (singular) is a sibling of `endpoints`, two spaces in.

   ```yaml
     endpoint:
       health:
         # Who sees more than UP or DOWN: never (the default), when-authorized, always. "always" is for a laptop.
         show-details: always
         show-components: always
         # /actuator/health/liveness and /actuator/health/readiness, the two questions an orchestrator asks.
         probes:
           enabled: true
         group:
           # Ready for traffic only when the database answers. Liveness stays without the database:
           # restarting the application does not repair MySQL.
           readiness:
             include: readinessState,db
           # A group of our own: /actuator/health/storage
           storage:
             include: db,diskSpace
   ```

   The two probe groups were listed before you wrote `probes.enabled`: this Boot version switches them on by
   itself. The line stays, so that the file says what the application relies on.

4. **`TODO(lab-3.4)` Info.** Still in the `management` block, and then a top-level block of its own:

   ```yaml
     info:
       # /actuator/info is empty until contributors are switched on: info.* below, the JVM, the operating system.
       env:
         enabled: true
       java:
         enabled: true
       os:
         enabled: true

   # Shown by /actuator/info (management.info.env.enabled), beside "build", which the Maven plugin writes.
   info:
     app:
       name: ShopCentral
       description: An online store that sells in several categories
       owner: platform-team
   ```

   Two different `info` keys: `management.info.*` are the switches, the top-level `info.*` are the facts.

5. **Enable the tests.** Search the test sources for `enable in Lab 3` and delete the four lines, all in
   `actuator/ActuatorTest.java`. Three tests of that class stay disabled until Lab 4.

### Verify

```
./mvnw verify
```

```
[WARNING] Tests run: 7, Failures: 0, Errors: 0, Skipped: 3, Time elapsed: … -- in com.shopcentral.actuator.ActuatorTest
…
[WARNING] Tests run: 166, Failures: 0, Errors: 0, Skipped: 14
[INFO] BUILD SUCCESS
```

Start the application (without the `dev` profile, the log is quieter) and work through `http/system.http`
from the top, or the folder "System" in Postman. The requests about `serviceDatabase` and `catalog` answer
404 until Lab 4.

```
o.s.b.a.e.web.EndpointLinksResolver      : Exposing 5 endpoints beneath base path '/actuator'
```

```
GET http://localhost:8080/actuator/health
```

```
{"components":{"db":{"details":{"database":"MySQL","validationQuery":"isValid()"},"status":"UP"},
               "diskSpace":{"details":{"total":494384795648,"free":77890015232,"threshold":10485760,"path":"…","exists":true},"status":"UP"},
               "livenessState":{"status":"UP"},"ping":{"status":"UP"},"readinessState":{"status":"UP"},
               "ssl":{"details":{"expiringChains":[],"invalidChains":[],"validChains":[]},"status":"UP"}},
 "groups":["liveness","readiness","storage"],"status":"UP"}
```

```
GET http://localhost:8080/actuator/health/readiness
```

```
{"components":{"db":{"details":{"database":"MySQL","validationQuery":"isValid()"},"status":"UP"},"readinessState":{"status":"UP"}},"status":"UP"}
```

```
GET http://localhost:8080/actuator/health/liveness
```

```
{"status":"UP"}
```

```
GET http://localhost:8080/actuator/info
```

```
{"app":{"name":"ShopCentral","description":"An online store that sells in several categories","owner":"platform-team"},
 "build":{"artifact":"shopcentral-app","name":"ShopCentral application","time":"2026-11-27T09:52:19.347Z","version":"0.1.0-SNAPSHOT","group":"com.shopcentral"},
 "java":{"jvm":{…},"runtime":{…},"vendor":{…},"version":"17.0.20.1"},
 "os":{"arch":"aarch64","name":"Mac OS X","version":"…"}}
```

(Your build time, JVM and operating system.) An endpoint that is not on the list is not there:

```
GET http://localhost:8080/actuator/env
```

```
HTTP/1.1 404

{"detail":"No static resource actuator/env.","instance":"/actuator/env","status":404,"title":"Not Found",…}
```

And the log level of one package, changed while the application runs:

```
POST http://localhost:8080/actuator/loggers/com.shopcentral.catalog
Content-Type: application/json

{"configuredLevel": "DEBUG"}
```

```
HTTP/1.1 204
```

```
GET http://localhost:8080/actuator/loggers/com.shopcentral.catalog
```

```
{"configuredLevel":"DEBUG","effectiveLevel":"DEBUG"}
```

Send `{"configuredLevel": null}` to hand the level back to the parent logger; the `GET` then answers
`{"effectiveLevel":"INFO"}`. Stop the application.

### Watch out

- **The liveness group shows no components**, although `show-details` is `always`. `liveness` and
  `readiness` are Boot's own groups, and a group that is not configured in `application.yml` answers with its
  status alone. You configured `readiness` (its `include`), so it shows what it is made of; you did not
  configure `liveness`, and should not add the database to it just to see more.
- **`endpoints` and `endpoint`.** `management.endpoints.web.…` is about all endpoints and how they are
  published; `management.endpoint.health.…` is about one. A health setting under `endpoints` is silently
  ignored.
- **Indentation is the structure.** `endpoint:` and `info:` in steps 3 and 4 are two spaces in, under
  `management:`. At the left margin they are other properties, and nothing complains: the application starts
  and behaves as if you had written nothing.
- **A group that names a contributor that does not exist** stops the start:
  `Health contributor 'nope' defined in 'management.endpoint.health.group.storage.include' does not exist`.
  Names are case-sensitive: `diskSpace`, `readinessState`.
- **`POST` to `loggers` without `Content-Type: application/json`** answers
  `415 Unsupported Media Type`.
- **`show-details: always` and an exposed `loggers` are for a laptop.** `loggers` accepts `POST` from anyone
  who reaches the port. Production uses `when-authorized`, a separate `management.server.port`, or does not
  expose it.
- `mappings` is exposed and not requested above because its answer is about 20 KB. Open it in a browser once
  and find `/api/products/{key}/categories`.

### Challenge

Move Actuator to a port of its own without editing a file: start the application with
`--management.server.port=8081`. Where does `/actuator/health` answer now, and what does port 8080 say to
the same request? Read the start-up log for the second web server. Why is this the single most effective
protection for these endpoints?

### In the real world

In a container platform, the two probe addresses are the contract between the application and the
orchestrator: `livenessProbe` points at `/actuator/health/liveness`, `readinessProbe` at
`/actuator/health/readiness`, and a rolling deployment waits for readiness before it sends traffic to a new
instance and before it stops an old one. Most "the deployment caused errors" incidents are a readiness group
that says ready too early, and most "everything restarted at once" incidents are a database in the liveness
group. `/actuator/info` with `build` and `git` is what you look at first in every incident: it settles
which version is running, which is surprisingly often not the one everybody assumes.

## Lab 4 · Customising Actuator: a health indicator and an endpoint of your own (20 min)

### Problem

Boot's `db` indicator says that *a* MySQL answers. It would say the same if the application were pointed at
the `orders` database by a wrong URL, or at a `catalog` that was never migrated. The route that does know,
`GET /api/system/database`, is a Day 1 stand-in: it sits in the public API, no probe reads it, and it cannot
say `DOWN`. And there is no place to ask an operational question about the catalogue itself.

### Concept

A health indicator is a bean with one method that returns a `Health`: a status and details. Its name in
`/actuator/health` is the bean name without `HealthIndicator`, and that name is what a group includes. It
must be cheap and must never throw. An `@Endpoint` is a bean with operations: `@ReadOperation` is a `GET`, a
`@Selector` parameter a path segment; it is exposed by its id like any other endpoint. Recap in
[Study notes §4 · Customising Actuator](#4--customising-actuator-health-indicators-and-endpoints-of-your-own).

### Steps

1. **`TODO(lab-4.1)` Make the class a health indicator.** In
   `shopcentral-app/src/main/java/com/shopcentral/shared/infrastructure/ServiceDatabaseHealthIndicator.java`,
   replace the TODO comment and the class line:

   ```java
   @Component
   public class ServiceDatabaseHealthIndicator implements HealthIndicator {
   ```

   Import `org.springframework.boot.health.contributor.HealthIndicator` and
   `org.springframework.stereotype.Component`. The constructor is there: a `JdbcTemplate`, and the name of
   the database this application owns, from `shopcentral.database.name` in `application.yml`.

2. **`TODO(lab-4.2)` Answer.** Replace the TODO comment and the placeholder method:

   ```java
       @Override
       public Health health() {
           try {
               String database = jdbc.queryForObject("SELECT DATABASE()", String.class);
               Health.Builder health = expectedDatabase.equals(database) ? Health.up() : Health.down();
               return health
                       .withDetail("product", "MySQL")
                       .withDetail("version", jdbc.queryForObject("SELECT VERSION()", String.class))
                       .withDetail("database", String.valueOf(database))
                       .withDetail("expectedDatabase", expectedDatabase)
                       .withDetail("schemaVersion", jdbc.queryForObject(
                               "SELECT version FROM flyway_schema_history WHERE success = 1 "
                                       + "ORDER BY installed_rank DESC LIMIT 1", String.class))
                       .withDetail("visibleDatabases", jdbc.queryForList("SHOW DATABASES", String.class).stream()
                               .filter(SERVICE_DATABASES::contains).sorted().toList())
                       .build();
           } catch (RuntimeException e) {
               return Health.down(e).withDetail("expectedDatabase", expectedDatabase).build();
           }
       }
   ```

   Four small queries, and a `catch` that turns any failure into `DOWN` with the reason.

3. **`TODO(lab-4.3)` Make the second class an endpoint.** In
   `shopcentral-app/src/main/java/com/shopcentral/catalog/product/api/CatalogEndpoint.java`, replace the TODO
   comment and the class line:

   ```java
   @Component
   @Endpoint(id = "catalog")
   public class CatalogEndpoint {
   ```

4. **`TODO(lab-4.4)` A read operation.** Replace the first TODO comment in the class:

   ```java
       /** GET /actuator/catalog: how big the catalogue is. */
       @ReadOperation
       public Map<String, Object> summary() {
           Map<String, Object> summary = new TreeMap<>();
           summary.put("categories", products.categories().size());
           summary.put("productsByStatus", products.countByStatus());
           summary.put("products", products.countByStatus().values().stream().mapToLong(Long::longValue).sum());
           return summary;
       }
   ```

5. **`TODO(lab-4.5)` A read operation with a selector.** Replace the second:

   ```java
       /** GET /actuator/catalog/PUBLISHED: a @Selector parameter is a path segment. */
       @ReadOperation
       public Map<String, Object> byStatus(@Selector ProductStatus status) {
           return Map.of("status", status, "products", products.countByStatus().getOrDefault(status, 0L));
       }
   ```

   Imports: `java.util.Map`, `java.util.TreeMap`,
   `com.shopcentral.catalog.product.domain.ProductStatus`, `org.springframework.stereotype.Component`, and
   `Endpoint`, `ReadOperation` and `Selector` from `org.springframework.boot.actuate.endpoint.annotation`.

6. **Expose the endpoint and put the indicator into the groups.** In `resources/application.yml`, change
   three lines of the block you wrote in Lab 3, and the comment above `readiness` with them:

   ```yaml
           include: health,info,metrics,loggers,mappings,catalog
   ```

   ```yaml
           # Ready for traffic only when the database is ours and migrated. Liveness stays without the database:
           # restarting the application does not repair MySQL.
           readiness:
             include: readinessState,db,serviceDatabase
   ```

   ```yaml
           storage:
             include: db,serviceDatabase,diskSpace
   ```

7. **`TODO(lab-4.7)` Retire the route of Day 1.** The indicator answers everything
   `GET /api/system/database` answered, and more. Delete three things:

   - the class `shopcentral-app/src/main/java/com/shopcentral/shared/api/SystemController.java`,
   - the class `shopcentral-app/src/main/java/com/shopcentral/shared/infrastructure/DatabaseInfo.java`,
   - in `http/system.http`, the first request with its comment line:

     ```
     ### TODO(lab-4.7): delete this request with its route; the request "Our own health indicator" below replaces it
     GET {{host}}/api/system/database
     ```

   The Postman collection in `postman/` needs no edit: its folder "System" already has "Our health
   indicator" in place of "The database". If you imported the collection into Postman on Day 2, import the
   file again and let it replace the old one.

8. **Enable the tests.** Search the test sources for `enable in Lab 4` and delete all six lines: above the
   class `CustomActuatorTest`, above three tests in `ActuatorTest`, and above two in
   `rest/ApiCollectionsTest`, which check every request of the Postman collection and of the `.http` files
   against the routes that exist.

### Verify

```
./mvnw verify
```

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.actuator.CustomActuatorTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.actuator.ActuatorTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.rest.ApiCollectionsTest
…
[WARNING] Tests run: 166, Failures: 0, Errors: 0, Skipped: 3
[INFO] BUILD SUCCESS
```

If `ApiCollectionsTest` is red with
`Call[source=system.http, method=GET, path=/api/system/database]` … `Expecting actual not to be null`, the
request of step 7 is still in the file: the request files are part of the code base, and a test holds them to
the routes.

Start the application.

```
o.s.b.a.e.web.EndpointLinksResolver      : Exposing 6 endpoints beneath base path '/actuator'
```

```
GET http://localhost:8080/actuator/health/serviceDatabase
```

```
{"details":{"product":"MySQL","version":"8.4.13","database":"catalog","expectedDatabase":"catalog","schemaVersion":"3","visibleDatabases":["catalog","inventory","notification","orders","pricing"]},"status":"UP"}
```

```
GET http://localhost:8080/actuator/health/readiness
```

```
{"components":{"db":{…,"status":"UP"},"readinessState":{"status":"UP"},"serviceDatabase":{"details":{…,"schemaVersion":"3",…},"status":"UP"}},"status":"UP"}
```

```
GET http://localhost:8080/actuator/catalog
GET http://localhost:8080/actuator/catalog/DRAFT
GET http://localhost:8080/actuator/catalog/NO_SUCH_STATUS
GET http://localhost:8080/api/system/database
```

```
{"categories":8,"products":11,"productsByStatus":{"DRAFT":2,"PUBLISHED":9,"ARCHIVED":0}}
{"status":"DRAFT","products":2}        (the two keys may come in the other order)
HTTP/1.1 400   {"detail":"Parameter mapping failure","instance":"/actuator/catalog/NO_SUCH_STATUS","status":400,"title":"Bad Request",…}
HTTP/1.1 404   {"detail":"No static resource api/system/database.",…}
```

(Eleven products and two drafts with the feed's `wool-jumper` from Lab 1; ten and one without it.)

**Now break it.** Stop the application and start it with a wrong idea of which database it owns:

```
java -jar shopcentral-app/target/shopcentral.jar --shopcentral.database.name=orders
```

```
GET http://localhost:8080/actuator/health/serviceDatabase
```

```
HTTP/1.1 503

{"details":{"product":"MySQL","version":"8.4.13","database":"catalog","expectedDatabase":"orders","schemaVersion":"3","visibleDatabases":[…]},"status":"DOWN"}
```

| Request | Status |
|---|---|
| `GET /actuator/health` | 503 |
| `GET /actuator/health/readiness` | 503, with `"db":{…"status":"UP"}` and `"serviceDatabase":{…"status":"DOWN"}` side by side |
| `GET /actuator/health/liveness` | 200 |
| `GET /api/products/cotton-kurta` | 200 |

That table is the design. Boot's own check is content, yours is not. An orchestrator would take this
instance out of the load balancer and would not restart it. And the application itself still serves: health
is a report, not a switch. Stop the application and start it normally.

### Watch out

- **The name is the bean name minus `HealthIndicator`**: `serviceDatabaseHealthIndicator` becomes
  `serviceDatabase`. A class named `ServiceDatabaseHealth` would be the component `serviceDatabaseHealth`,
  and the groups of step 6 would not find it.
- **Step 6 before step 1 stops the start**:
  `Health contributor 'serviceDatabase' defined in 'management.endpoint.health.group.readiness.include' does not exist`.
  The same happens when `@Component` is missing.
- **An endpoint of your own is not exposed by being a bean.** Without `catalog` in the exposure list,
  `/actuator/catalog` answers 404 and nothing in the log says why.
- **The endpoint id** is lower case and without separators here. Ids with dots or dashes work but draw a
  warning, and the id is also the property name in `management.endpoint.<id>.…`.
- **Read operations are cached nowhere by default**, and `summary()` sends three `count` statements per
  call. That is fine for a person. For something that polls, set
  `management.endpoint.catalog.cache.time-to-live=10s`.
- **`Map.of` refuses `null`.** `getOrDefault(status, 0L)` in step 5 is what keeps a status without products
  from being an error.
- `WebAndDataStarterTest` lost its test of the old route in the starter; `CustomActuatorTest` asserts the
  same facts through the indicator.

### Challenge

`schemaVersion` reports how far the database is migrated, but nothing compares it with what the application
expects. Inject `org.flywaydb.core.Flyway` into the indicator and answer `DOWN` when
`flyway.info().pending()` is not empty. Then think about a rolling deployment in which the new version of the
application brings a `V4`: which instance is ready when, and is `DOWN` on the old instances what you want?

### In the real world

The usual custom indicators check a dependency the service cannot work without: a payment provider, a
message broker, a licence server. The usual mistake is to check all of them, synchronously, in readiness.
When the provider then has a bad minute, every instance of every service that depends on it reports "not
ready" at once, the load balancer has nowhere to send traffic, and a partial outage of one feature becomes a
total outage of the product. Put into readiness only what **every** request needs, give remote checks a
short timeout and a cached result, and leave the rest to a circuit breaker and a degraded answer. That is
Day 5.

## Lab 5 · Metrics for one request, read from `/actuator/metrics` (10 min)

### Problem

"The product page feels slow since Tuesday." How many requests does that route get, how long do they take,
how many fail? The log has a line per request at best, and nobody wants to do arithmetic on log lines.

### Concept

Micrometer has measured every request since the dependency arrived: a timer named `http.server.requests`,
split into series by tags such as `method`, `status` and `uri`. The `uri` tag is the route's pattern, not the
address that was called. `/actuator/metrics/<name>` reads a meter, and `tag=key:value` narrows it. Recap in
[Study notes §5 · Metrics with Micrometer](#5--metrics-with-micrometer).

### Steps

1. **Enable the test.** Delete the line `@Disabled("enable in Lab 5")` above the class `RequestMetricsTest`
   (in `shopcentral-app/src/test/java/com/shopcentral/actuator/`) and remove the unused import. This lab has
   no production code: everything it reads has been measured since Lab 3.

2. **Read the names.** With the application running:

   ```
   GET http://localhost:8080/actuator/metrics
   ```

   ```
   {"names":["application.ready.time","application.started.time","disk.free",…,"hikaricp.connections.active",…,"http.server.requests",…,"jvm.memory.used",…,"process.uptime",…]}
   ```

   About 66 names. `http.server.requests` appears once the first request has been served.

3. **Make three requests to one route**, two that succeed and one that does not:

   ```
   GET http://localhost:8080/api/products/cotton-kurta
   GET http://localhost:8080/api/products/boom-speaker
   GET http://localhost:8080/api/products/no-such-product
   ```

4. **Read the series of that route.** This is the request "One request, measured" in `http/system.http`:

   ```
   GET http://localhost:8080/actuator/metrics/http.server.requests?tag=uri:/api/products/{key}&tag=method:GET
   ```

   With `curl`, write the braces as `%7B` and `%7D`:

   ```
   curl "http://localhost:8080/actuator/metrics/http.server.requests?tag=uri:/api/products/%7Bkey%7D&tag=method:GET"
   ```

### Verify

```
{"availableTags":[{"tag":"exception","values":["none"]},{"tag":"error","values":["none"]},{"tag":"outcome","values":["CLIENT_ERROR","SUCCESS"]},{"tag":"status","values":["404","200"]}],
 "baseUnit":"seconds",
 "measurements":[{"statistic":"COUNT","value":3.0},{"statistic":"TOTAL_TIME","value":0.11701162500000001},{"statistic":"MAX","value":0.088918417}],
 "name":"http.server.requests"}
```

Three requests, 0.117 seconds in total, the slowest 0.089 (your times differ). Three different addresses,
one series: the tag is `/api/products/{key}`. Send one of the three requests again and read the metric
again: `COUNT` is 4. Then narrow it with one of the tags it offers:

```
GET http://localhost:8080/actuator/metrics/http.server.requests?tag=uri:/api/products/{key}&tag=status:404
```

```
{"availableTags":[…,{"tag":"outcome","values":["CLIENT_ERROR"]}],"baseUnit":"seconds","measurements":[{"statistic":"COUNT","value":1.0},{"statistic":"TOTAL_TIME","value":0.011693583},{"statistic":"MAX","value":0.011693583}],"name":"http.server.requests"}
```

And the test:

```
./mvnw verify
```

```
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.actuator.RequestMetricsTest
…
[INFO] Tests run: 166, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

Nothing is skipped any more.

### Watch out

- **404 from the metrics endpoint means "never recorded"**, not "wrong address". A combination of tags
  answers 404 until the first request with those tags was counted; `?tag=uri:/api/orders` right after a
  start is an example.
- **`curl` and the braces of `{key}`.** Plain `curl` treats `{…}` as its own pattern syntax: it sends
  `/api/products/key` and you get a 404 with an empty body, which looks like "never recorded". With `curl -g`
  the braces go out unencoded and Tomcat answers 400 with an HTML page. Write `%7Bkey%7D` in `curl`. The IDE's
  HTTP client and Postman are expected to encode them for you; if yours answers 400, write the encoded form.
- **The count may be one behind** for a moment: a request is recorded after its answer was written.
  `RequestMetricsTest` waits for the number with Awaitility for that reason.
- **The `uri` tag is the pattern**, so `tag=uri:/api/products/cotton-kurta` finds nothing. Requests that
  match no route at all are collected under `/**`.
- `MAX` is the maximum of a recent window and falls back to 0 when nothing was served for a while. `COUNT`
  and `TOTAL_TIME` only grow, and start at zero with every restart.
- The requests you send to `/actuator` are measured too. Look at the values of the `uri` tag in
  `GET /actuator/metrics/http.server.requests`.

### Challenge

Read `hikaricp.connections.active` and `hikaricp.connections.pending`, then `jvm.memory.used` narrowed with
`tag=area:heap`. Which of these three would you put an alert on for "the application is about to stop
answering", and at which value? Then find the metric that says how long the application took to start.

### In the real world

Nobody reads `/actuator/metrics` in production; it is the place where you check that a number exists and
has the tags you expect. The numbers themselves are scraped by Prometheus or pushed to a vendor every few
seconds, stored with their history, drawn on dashboards and watched by alerts. What you practised here
carries over unchanged: the names, the tags, and the discipline about them. The first dashboard of almost
every service is the one you just read by hand: request rate, error rate and duration per route, usually
called RED. From Day 4 each of ShopCentral's services will have this endpoint, and on Day 5 the circuit
breakers add their own meters to it.

## Ship it

1. **The whole build from scratch**, with nothing skipped:

   ```
   ./mvnw clean verify                              (Windows: .\mvnw.cmd clean verify)
   ```

   ```
   [INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
   …
   [INFO] Tests run: 166, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

2. **No leftovers.** Search the project for `TODO(lab-`, for `@Disabled` and for `@Transient`: none should be
   found. `SystemController.java` and `DatabaseInfo.java` do not exist. `resources/db/migration/` holds
   three files.

3. **One command.** Stop whatever is running and use the scripts, once:

   ```
   ./run.sh --build            (Windows: run.cmd --build)
   ```

   ```
   Starting MySQL on port 3306 ...
   Starting shopcentral on port 8080 ...
   shopcentral is up: http://localhost:8080/actuator/health
   ```

   The script waits for the health endpoint you configured today, which is exactly what an orchestrator will
   do. `./stop.sh` (`stop.cmd`) stops the application; leave it running for Session 2 if you like.

4. **The acceptance criteria.** Walk the nine of the [feature brief](#feature-brief) with your neighbour as
   reviewer. For criterion 5, count in the log in front of them; for criterion 7, show the two probe
   addresses side by side and say why they differ.

5. **A review question for the pull request.** `show-details: always` and an exposed `loggers` are in
   `application.yml`, which is the configuration of every environment. Say what you would change before this
   reaches a shared environment, and where that change would live (a profile, the environment, a management
   port).

6. **Commit**, if you work in Git: one commit per lab is ideal. `V3__product_categories.sql` is history from
   now on.

## Wrap-up: what you can now do

- Map a many-to-many relationship with `@ManyToMany` and `@JoinTable`, choose its owning side, and say what
  a change on each side does.
- Name the cascade types, choose them by ownership, and explain why a many-to-many gets none.
- Tell orphan removal from cascade `REMOVE`, and say on which relationships it exists.
- Bring a relationship into the schema with a migration that also moves the existing data.
- Find an N+1 in the SQL log, pin the statement count in a test, and fix it with fetch queries; say when
  `join fetch`, `@EntityGraph` and batch fetching each fit, and what paging does to a collection fetch.
- Add Actuator to an application, expose a chosen list of endpoints, and explain why an endpoint answers 404.
- Configure health: details, components, the liveness and readiness probes, a group of your own; and say
  what belongs in each probe and why.
- Fill `/actuator/info` from properties, the build, the JVM and the operating system.
- Change a log level in a running application.
- Write a health indicator and an Actuator endpoint, and decide between an endpoint and a controller.
- Read count, total time and maximum of one route from `/actuator/metrics`, and narrow a metric by tag.

Three questions to take home: Which list in your own system have you never counted the statements of? What
is in the liveness probe of the service you work on, and should it be? And which operational question do
your colleagues currently answer by reading logs that one small endpoint or one metric would answer?

## Next session

**D3-S2 · Transactions and REST clients.** Orders arrive, and the services start calling each other. Carts
and orders move into MySQL, and you see what `@Transactional` guarantees: when it rolls back, when it does
not, and what propagation means when one service method calls another. Two browser tabs change the same cart
and `@Version` decides who wins. Then the application's parts stop calling each other in memory: pricing,
catalogue and orders talk over HTTP with `RestClient`, with headers, timeouts and error mapping, with a look
at `RestTemplate` for reading existing code and at declarative clients with `@HttpExchange`. The health and
metrics endpoints of today go with every service. Its starter is this session, finished.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| First start: `Migration checksum mismatch for migration version 1` (or 2) | The database is yesterday's, migrated from the files you typed. Reset the local database, below. |
| **Resetting the local database** | `docker compose down -v`, then `docker compose up -d --wait`, then start the application: Flyway applies everything from nothing. `-v` deletes the volume and with it every database of the course on your machine; today that costs nothing. |
| `docker compose up`: `Bind for 127.0.0.1:3306 failed: port is already allocated`, or `address already in use` | Something else holds 3306. Stop it, or use another port for both sides: `MYSQL_PORT=13306 docker compose up -d --wait` and start the application with the same `MYSQL_PORT` (PowerShell: `$env:MYSQL_PORT=13306` first). The tests need nothing changed. |
| The application: `Communications link failure` | MySQL is not running or not yet healthy, or the application looks at another port than Compose published. `docker compose ps`; check `MYSQL_PORT` in **this** terminal. |
| The application: `Access denied for user 'shopcentral'@'%' to database 'catalog'` | The databases were never created: the script in `docker/mysql/` runs only when the data volume is empty, and only if the Docker engine can see the project folder. With Colima or Rancher Desktop that means a folder inside your home folder. Move the project there, then reset the local database. |
| `Schema validation: missing table [product_categories]` | `V3` did not run: the file name has one underscore instead of two, or the file is not in `src/main/resources/db/migration`. The log line `Migrating schema … to version "3 - product categories"` is the proof that it ran. |
| `Detected failed migration to version 3 (product categories)` | `V3` failed half-way and MySQL kept the half. Fix the file and reset the local database. |
| `Migration checksum mismatch for migration version 3` | You edited `V3` after it ran on this database. On your own machine: reset the local database. On a shared one: never edit, write `V4`. |
| Start-up fails with `mappedBy` in the message, such as `… is 'mappedBy' a property named '…' which does not exist in the target entity` | `mappedBy` on `CategoryEntity.products` must be `"categories"`, the name of the field in `ProductEntity`. |
| A product is served with one entry in `categoryKeys` although the join table has two rows | `@Transient` is still on `ProductEntity.categories` (Lab 1 step 2). |
| `PUT …/categories` answers 200 and nothing is in the join table | Lab 1 step 6 is missing, or `listIn` is still empty (step 3). |
| `UnsupportedOperationException: TODO(lab-2.3)` or `(lab-2.4)` | A placeholder body is still there. The message is the step. |
| `NPlusOneTest`: `expected: 4L but was: 6L` | The fetch queries exist but `find` does not call them (Lab 2 step 5), or it calls only one (then it is 5). |
| `LazyInitializationException: … no Session` in `find` | `@Transactional` was removed from `JpaProductRepository`, or is the `jakarta.transaction` one on a class Spring does not proxy that way. |
| The application does not start: `Health contributor 'serviceDatabase' defined in 'management.endpoint.health.group.readiness.include' does not exist` | A group names an indicator that is not a bean. Before Lab 4 the groups must not name `serviceDatabase`; in Lab 4, `@Component` is missing on the indicator, or the class has another name. |
| `/actuator/info`, `/actuator/metrics` or `/actuator/loggers` answer 404 | Not in `management.endpoints.web.exposure.include`, or the block is indented wrongly. The start-up line `Exposing N endpoints` tells you how many Boot understood. |
| `/actuator/health` answers `{"status":"UP"}` and nothing else | `show-details` is not under `management.endpoint.health` (singular `endpoint`), or the block is at the wrong indentation. For `/actuator/health/liveness` that answer is correct. |
| `/actuator/info` shows `build` only | `management.info.env.enabled` is missing or misplaced, or the top-level `info:` block is indented under `management:`. |
| `/actuator/info` has no `build` | `build-info.properties` is written by the Maven build, not by the IDE. If you start the application from the IDE, run `./mvnw -q package -DskipTests` once first, or start the JAR. |
| The application does not start after editing `application.yml`: a YAML error with a line number, or `found duplicate key` | A tab instead of spaces, or `management:` or `info:` written twice at the same level. There is one `management:` block and one top-level `info:` block. |
| `POST /actuator/loggers/…` answers 415 | `Content-Type: application/json` is missing. |
| `/actuator/catalog` answers 404 | `catalog` is not in the exposure list (Lab 4 step 6), or `@Component` or `@Endpoint` is missing (step 3). |
| `ApiCollectionsTest` fails with `path=/api/system/database` | The old request is still in `http/system.http` (Lab 4 step 7). |
| `ApiCollectionsTest` fails with a path under `/actuator` | That endpoint is not exposed or not written yet; the two tests are meant to be enabled at the end of Lab 4. |
| `/actuator/metrics/http.server.requests?tag=…` answers 404 | No request with those tags was recorded yet, or the `uri` value is an address instead of the pattern `/api/products/{key}`. |
| The same request answers 404 with an empty body, or 400 with an HTML page | The braces of `{key}` from `curl`: plain `curl` drops them (404), `curl -g` sends them unencoded (400). Write `%7Bkey%7D`. |
| `./run.sh`: `shopcentral did not start`, with the last lines of the log | Read them: usually a port in use (`SERVER_PORT=18080 ./run.sh`) or MySQL on another port than the application expects. The whole log is `logs/shopcentral.log`. |
| `./run.sh` says `shopcentral is already running` | It is, from an earlier `run.sh`. `./stop.sh`, then run again; after a code change use `./run.sh --build`. |
| `Port 8080 was already in use` | An application from an earlier lab is still running, in another terminal or started by `run.sh`. Stop it (Ctrl+C, or `./stop.sh`). |
| Tests: `Could not find a valid Docker environment` | The Docker engine is not running, or Testcontainers cannot find it. **Colima:** from the terminal the build finds Colima by itself (a Maven profile in `shopcentral-app/pom.xml` switches on when `~/.colima/default/docker.sock` exists). For tests run **from the IDE**, set two environment variables in the run configuration, or start the IDE from a terminal that has them: `DOCKER_HOST=unix://<your home>/.colima/default/docker.sock` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`. Colima with a profile name other than `default` needs the same two variables in the terminal too, with its own socket path. |
| PowerShell: Maven reports an unknown lifecycle phase such as `.failIfNoSpecifiedTests=false` | The `-D` argument was split at the dot. Put it in double quotes. |
| PowerShell: `curl` prints an object, or fails on `-H` | `curl` is an alias there. Use `curl.exe`, the `http/` files or Postman. |
| The IDE shows errors that the terminal build does not | Reload the Maven project. The terminal build is the truth. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the session is in the `solution` folder on the `solution` branch, but parts of it only work once every lab is done. The next session starts from its own starter, so nothing is lost. |

<!-- /portal:hands-on-lab -->
