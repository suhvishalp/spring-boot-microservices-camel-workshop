# D2-S2 · Spring Data JPA on MySQL

**The catalogue moves into a database with migrations.** Day 2 · Session 2 · 110 minutes · about 95 minutes
of labs · runs: the ShopCentral application on port 8080, MySQL 8.4 in a container on port 3306

<!-- portal:study-notes -->

## 1 · JPA, Hibernate and Spring Data: entities and their annotations

### Three names for three layers

People say "JPA", "Hibernate" and "Spring Data" as if they were one thing. They are three layers, each built on
the one below, and an error message always comes from exactly one of them.

| Layer | What it is | Package you see | It gives you |
|---|---|---|---|
| JDBC and the driver | The Java API for SQL and MySQL's implementation of it | `java.sql`, `com.mysql.cj` | Connections, statements, result sets |
| HikariCP | A connection pool | `com.zaxxer.hikari` | Ten open connections, lent out and taken back |
| **JPA** (Jakarta Persistence) | A **specification**: annotations and interfaces, no code that runs | `jakarta.persistence` | `@Entity`, `@Id`, `EntityManager`, JPQL |
| **Hibernate** | An **implementation** of JPA, and the one Spring Boot brings | `org.hibernate` | The SQL, the dirty checking, the lazy loading |
| **Spring Data JPA** | A library **on top of** JPA | `org.springframework.data` | Repository interfaces whose implementation is generated |
| Spring Boot | Auto-configuration | `org.springframework.boot` | All of the above, wired from `spring.datasource.*` |

The rule that follows: annotate with `jakarta.persistence`, and import `org.hibernate` only when you need
something the specification does not have. The code then says what is standard and what is a Hibernate
feature. Spring Data never talks to the database itself: every repository call ends in an `EntityManager`
call, and Hibernate writes the SQL.

### What makes a class an entity

An entity is a class whose objects are rows. JPA asks four things of it:

- `@Entity` on the class, and one field marked `@Id`.
- A constructor without arguments, at least `protected`. Hibernate creates the object first and fills the
  fields afterwards, by reflection.
- The class is not `final`, and neither are its mapped fields. Hibernate creates subclasses at run time
  (proxies) to load data lazily.
- State that can change. That is why an entity cannot be a Java `record`: a record's fields are final and it
  has no no-argument constructor. An `@Embeddable` value **can** be a record in current Hibernate versions,
  an entity cannot.

Nothing has to be public except what your own code needs. A good entity has no setters for things that never
change (its id, its business key) and methods that say what happens to it (`rename`, `publish`) instead of one
setter per column.

### The persistence context and the four states of an entity

The `EntityManager` keeps a **persistence context**: a map from (entity class, id) to the one Java object that
stands for that row during the current unit of work. With Spring, the unit of work is the transaction: a
persistence context is opened when the transaction begins and closed when it ends.

Everything that surprises people about JPA follows from that map.

| State | Meaning | How an object gets there |
|---|---|---|
| **Transient** (new) | A plain object. No row, not in the map | `new Supplier(...)` |
| **Managed** | In the map. Hibernate watches it | `persist`, `find`, a query result, `save` of a new object |
| **Detached** | Has a row, but its persistence context is closed | The transaction ended; `clear`; `detach` |
| **Removed** | Managed, and scheduled for `DELETE` | `remove`, a repository's `delete` |

```java
@Transactional
public void rename(long id, String newName) {
    Supplier supplier = suppliers.findById(id).orElseThrow();   // managed
    supplier.rename(newName);                                   // a field changed, nothing else
}                                                               // commit: Hibernate sends the UPDATE
```

- **Dirty checking.** When the transaction commits, Hibernate compares every managed object with the copy it
  took when it loaded it and sends an `UPDATE` for each one that changed. There is no `save` call in the
  example and none is needed. The reverse also holds: if nothing changed, no `UPDATE` is sent.
- **Flush.** Sending the pending SQL is called a flush. It happens at commit and before a query that could be
  affected by pending changes. Until the flush, an `INSERT` you "did" may not have happened yet, with one
  exception described under `@GeneratedValue` below.
- **Identity.** Loading the same row twice in one transaction gives the same Java object (`==`), and the
  second `findById` does not touch the database. This is the first-level cache; it lives as long as the
  persistence context and is not shared between requests.
- **Detached objects are dead weight.** Changing a detached object changes nothing in the database, and
  touching one of its unloaded relationships throws `LazyInitializationException`.

Spring Boot by default keeps the persistence context open until the HTTP response has been written
(`spring.jpa.open-in-view=true`), so that lazy relationships can still load while JSON is produced. It also
holds a database connection for that whole time, and it hides queries in places nobody looks for them. This
course switches it off; data is loaded inside the transaction, deliberately.

### The common annotations, and what each does on MySQL

| Annotation | What it says | On MySQL |
|---|---|---|
| `@Entity` | Objects of this class are rows | Nothing by itself |
| `@Table(name = "suppliers")` | Which table. Without it, the class name | Table names are case-sensitive on Linux and in containers, not on Windows or macOS: write them in lower case |
| `@Id` | The primary key | `PRIMARY KEY` |
| `@GeneratedValue(strategy = IDENTITY)` | The database produces the key | `AUTO_INCREMENT` |
| `@Column(name = "supplier_key")` | The column, when it is not the field name | Without it, Spring Boot's naming strategy turns `supplierKey` into `supplier_key` anyway; write the name when it matters to you |
| `@Column(nullable = false)` | Required | `NOT NULL` in generated DDL. With a schema you write yourself it documents the column; the rule is the `NOT NULL` in the table |
| `@Column(length = 120)` | Maximum length of a string | `VARCHAR(120)`; the default is 255 |
| `@Column(unique = true)` | No two rows with the same value | A `UNIQUE` key in generated DDL. In a migration you write the constraint yourself; the attribute is then documentation |
| `@Column(updatable = false)` | Never part of an `UPDATE` | Hibernate leaves the column out of its `UPDATE` statements. A change to the field is silently not saved |
| `@Column(precision = 12, scale = 2)` | For `BigDecimal` | `DECIMAL(12,2)` |
| `@Enumerated(EnumType.STRING)` | Store the constant's name | A string column. `EnumType.ORDINAL`, the default, stores the position: 0, 1, 2 |
| `@Embedded` / `@Embeddable` | A value object stored in the owner's table | Its fields become columns of the same table; no join |
| `@Transient` | Not stored at all | No column |
| `@Lob` | Large text or bytes | A `TEXT` or `BLOB` type |
| `@Version` | A counter for optimistic locking | An integer column, checked in every `UPDATE` (Day 3) |
| `@PrePersist`, `@PreUpdate` | A method JPA calls before `INSERT` / `UPDATE` | Nothing: it runs in Java |

Java types map without an annotation: `Long` to `BIGINT`, `String` to `VARCHAR`, `Instant` and
`LocalDateTime` to `DATETIME(6)`, `LocalDate` to `DATE`, `boolean` to `BIT(1)`, `BigDecimal` to `DECIMAL`.
An `Instant` is stored in UTC whatever the time zone of the JVM or the server; a `LocalDateTime` is stored as
written, with no zone at all. For points in time, use `Instant`.

Annotations go on the fields or on the getters, never on a mix: where `@Id` sits decides for the whole class.
On fields is the common choice, and it lets you leave out setters.

### Generating the id: the strategies, and why IDENTITY on MySQL

| Strategy | Where the value comes from | On MySQL |
|---|---|---|
| `IDENTITY` | The database, while inserting the row | `AUTO_INCREMENT`. Native, simple, fast for single rows |
| `SEQUENCE` | A database sequence, fetched before the insert, in blocks of 50 by default | **MySQL has no sequences.** Hibernate imitates one with a table and a row lock: slower than the real thing and a point of contention |
| `TABLE` | A table that holds counters | Works everywhere, slow everywhere |
| `AUTO` | Hibernate chooses | On MySQL it chooses the imitated sequence, which is rarely what you want. Say what you mean |
| `UUID` | The application generates a UUID | No round trip, but a random 16-byte key spreads inserts across the whole primary-key index |

On MySQL, use `IDENTITY`. Two consequences are worth knowing, because they explain logs that otherwise look
wrong:

- The id exists only after the `INSERT` has run. So for an `IDENTITY` entity, `persist` (and Spring Data's
  `save` of a new object) sends the `INSERT` **immediately**, not at the flush. Every other statement waits.
- Hibernate cannot batch `IDENTITY` inserts through JDBC, because it needs each generated key back before it
  can go on. For an import of a hundred thousand rows that matters, and plain JDBC or a bulk `INSERT` is the
  tool. For a web application writing a few rows per request it does not.

On Oracle and PostgreSQL the choice is the opposite: they have real sequences, and `SEQUENCE` is the fast one.

### A surrogate key and a business key

The examples in this course give every table two identifiers. The primary key is a number the database hands
out: small, never changing, good for foreign keys. Nobody outside the persistence layer sees it. The
**business key** is what the rest of the world uses, in URIs and in messages: a product key, a SKU, an order
number. It is a column with a unique constraint and `updatable = false`.

Do not expose the numeric id in an API. It tells clients how many rows you have, it differs between
environments, and it ties every caller to your table.

### Enums, embedded values and lifecycle callbacks

**Enums.** `EnumType.ORDINAL` is the default and a trap: add a constant in the middle of the enum, and every
stored number after it now means something else, without an error anywhere. Always write
`@Enumerated(EnumType.STRING)`. The price is a few bytes per row and a rename that needs a migration.

**Embedded values.** An `@Embeddable` class groups columns that belong together, such as an address, a money
amount, or a pair of timestamps, into one Java type without a second table:

```java
@Embeddable
public class Address {
    @Column(name = "city", length = 80)
    private String city;
    @Column(name = "postal_code", length = 16)
    private String postalCode;
    protected Address() { }
}

@Entity
public class Supplier {
    @Embedded
    private Address address;        // two columns of the suppliers table: city, postal_code
}
```

An entity that embeds the same type twice (billing and shipping address) renames the columns of one with
`@AttributeOverride`.

**Lifecycle callbacks.** A method annotated `@PrePersist` runs just before the `INSERT`, `@PreUpdate` just
before an `UPDATE` that Hibernate decided to send, `@PostLoad` after a row was read. They are the place for
timestamps and derived columns. Spring Data offers the same as "auditing" (`@CreatedDate`,
`@LastModifiedDate` with `@EnableJpaAuditing`); the callback is the plain-JPA version and has nothing to
configure.

## 2 · Schema migrations with Flyway

### What `ddl-auto` does, and where it stops being useful

Hibernate can compare your entities with the database when the application starts and act on the difference.
`spring.jpa.hibernate.ddl-auto` decides how.

| Value | At start-up | At shutdown | Use |
|---|---|---|---|
| `none` | Nothing | Nothing | The default for a real database such as MySQL |
| `validate` | Checks that every mapped table and column exists with a compatible type; refuses to start otherwise | Nothing | Production, together with migrations |
| `update` | Adds missing tables and columns. Never removes or renames anything | Nothing | Nowhere you care about |
| `create` | Drops and recreates all mapped tables | Nothing | Throw-away experiments |
| `create-drop` | The same as `create` | Drops the tables | Tests against an embedded database, where it is the default |

Letting Hibernate create the schema is a fine way to see what your annotations mean. It stops being useful
the moment a database holds data somebody wants to keep:

- `create` and `create-drop` delete the data on every start.
- `update` cannot rename a column (it adds a new one and leaves the old one), cannot change a type, cannot
  drop anything, cannot move data, and does a different thing on every machine depending on what was there.
- The DDL is Hibernate's choice, not yours: columns in alphabetical order, constraint names like
  `UKie7q5j7dkkg1ejjwmm7qokt4o`, and on MySQL an `ENUM(...)` column for an enum field, which then needs an
  `ALTER TABLE` whenever the Java enum gains a constant.
- Nothing records what was done. Two environments cannot be compared, and there is no review.

So: the schema is code. It is written by hand, reviewed, versioned, and applied by a tool. Hibernate is left
on `validate`, where it is a safety net: a mapping that does not fit the tables stops the application at
start-up instead of failing on the first request that touches it.

### How Flyway applies migrations

Flyway is that tool. With Spring Boot it needs no configuration beyond being on the classpath:

1. At start-up, **before** Hibernate, Flyway connects with the application's own data source.
2. It reads the SQL files in `classpath:db/migration`.
3. It reads its own table in the database, `flyway_schema_history`, which has one row per migration that was
   ever applied: version, description, script name, checksum, who, when, how long, success.
4. It checks that every applied migration is still there and unchanged, then runs the files with a version
   higher than the highest applied one, in order, and records each.
5. Hibernate starts and validates the result.

A second start finds nothing to do and says so. A new environment, an empty database, a colleague's laptop,
a test container: all get to the same schema by the same steps.

### File names: versions, descriptions and repeatable migrations

```
V1__catalog_schema.sql
V2__catalog_seed.sql
V3__add_supplier_rating.sql
V3_1__rating_index.sql
R__reporting_views.sql
```

| Part | Rule |
|---|---|
| `V` | A versioned migration: runs once, in order. `R` is a repeatable migration: runs after the versioned ones, again whenever its content changes; for views and procedures |
| The version | Digits, with `.` or `_` between parts. Compared **as numbers**: `V2` runs before `V10`. Teams with many branches often use a timestamp, `V20261202_1140__…` |
| `__` | **Two** underscores. With one, the file is not a migration and Flyway ignores it without a word |
| The description | Words separated by single underscores; shown with spaces in the history table |
| `.sql` | Plain SQL in the database's own dialect. No abstraction layer: what you write is what runs |

### Checksums: an applied migration is never edited

Flyway stores a checksum of each file when it applies it. At every later start it recomputes the checksums
and compares. If an applied file was changed, even by one character, the application does not start:

```
Migration checksum mismatch for migration version 1
-> Applied to database : -284473680
-> Resolved locally    : 1453000528
Either revert the changes to the migration, or run repair to update the schema history.
```

This is deliberate. A migration that has run somewhere is history: editing it changes what a new environment
gets, and leaves every existing environment different from what the file says. The rule is short:

- **A change to the schema is a new file with the next version.** Wrong column length in `V1`? `V3` alters
  it.
- A file may be edited freely until it has been applied anywhere but on your own machine, and on your own
  machine you then throw the database away and start again.
- `flyway repair` rewrites the checksums in the history table. It is for the rare case where the change is
  known to be harmless (a comment, a line ending); it is not the way out of the rule.

### MySQL has no transactional DDL

On PostgreSQL a migration runs in a transaction: if statement five fails, statements one to four are rolled
back and you fix the file and try again. On MySQL every DDL statement (`CREATE TABLE`, `ALTER TABLE`) commits
on its own. A migration that fails half-way leaves its first half in the database and a row in the history
table with `success = 0`, and the next start refuses with `Detected failed migration to version …`.

On a development machine, reset the database. On a shared database, undo the half by hand, then run `repair`
to remove the failed row. Two habits keep this rare: one change per migration file, and every migration tried
against a copy of the real schema before it is merged. The course's tests do the second for you: they run all
migrations against a fresh MySQL every time.

### Seed data and reference data

A migration may contain `INSERT` statements. That is right for **reference data** that the application
cannot run without and that is the same everywhere: countries, currencies, the category tree, the first
administrator. It is wrong for test data in a production path: demo products that end up in production
because they were in `V2`.

This course's seed migration contains the demo catalogue so that every machine in the room has the same ten
products. A real project would keep demo data in a separate location (`spring.flyway.locations` can differ
per profile) or load it in tests only.

## 3 · Spring Data repositories: derived queries, `@Query`, paging and projections

### An interface, and who implements it

```java
public interface SupplierJpaRepository extends JpaRepository<SupplierEntity, Long> {
}
```

That is a complete repository. At start-up Spring Data finds every interface that extends its `Repository`
type, and for each creates a proxy: an object that implements your interface, passes the inherited methods on
to a generic class (`SimpleJpaRepository`, which calls the `EntityManager`), and turns each method you declare
into a query. The proxy is a bean, injected like any other.

The two type parameters are the entity and the type of its `@Id`.

| Interface | Adds |
|---|---|
| `Repository<T, ID>` | Nothing. A marker, for when you want to expose only the methods you declare |
| `CrudRepository<T, ID>` | `save`, `saveAll`, `findById`, `existsById`, `findAll`, `count`, `delete`, `deleteById` |
| `ListCrudRepository<T, ID>` | The same, returning `List` instead of `Iterable` |
| `PagingAndSortingRepository<T, ID>` | `findAll(Sort)`, `findAll(Pageable)` |
| `JpaRepository<T, ID>` | All of the above, plus `flush`, `saveAndFlush`, `deleteAllInBatch`, `getReferenceById` |

Three inherited methods deserve a second look:

- `save(entity)` calls `persist` when the entity is new (its id is `null`) and `merge` otherwise. For an
  entity that is already managed it does nothing useful: dirty checking would have saved the change anyway.
- `findById` returns an `Optional`. There is no method that returns `null`.
- The methods of `SimpleJpaRepository` are transactional on their own: read-only for the finders, read-write
  for `save` and `delete`. A repository call outside any transaction therefore still works, in a transaction
  of its own that ends when the call returns, and the entity it returns is detached.

### Derived queries: the method name is the query

Declare a method whose name follows a grammar, and Spring Data writes the JPQL. The name is parsed when the
application starts: a property that does not exist stops the start, which is far better than a typo found by
a customer.

```
findBy    Brand      IgnoreCase   And   Status     OrderBy   Name       Asc
subject   property   modifier     and   property   sorting   property   direction
```

| Part of the name | Example | SQL it becomes |
|---|---|---|
| Subject `findBy`, `readBy`, `getBy` | `findByCity(String city)` | `select … where city = ?` |
| `existsBy` | `existsBySupplierKey(String key)` | `select id … where supplier_key = ? limit 1`, answered as `boolean` |
| `countBy` | `countByCountry(String country)` | `select count(id) … where country = ?` |
| `deleteBy` | `deleteByActiveFalse()` | Loads the entities, then deletes them one by one |
| `And`, `Or` | `findByCityAndActive(String city, boolean active)` | `where city = ? and active = ?` |
| `IgnoreCase` | `findByNameIgnoreCase(String name)` | `where upper(name) = upper(?)` |
| `Containing`, `StartingWith`, `EndingWith` | `findByNameContaining(String part)` | `where name like ?` with `%` added for you |
| `LessThan`, `GreaterThanEqual`, `Between` | `findByRatingBetween(int low, int high)` | `where rating between ? and ?` |
| `In`, `NotIn` | `findByCountryIn(Collection<String> countries)` | `where country in (?, ?, ?)` |
| `IsNull`, `IsNotNull`, `True`, `False` | `findByClosedAtIsNull()` | `where closed_at is null` |
| `OrderBy…Asc`, `OrderBy…Desc` | `findByCityOrderByNameAsc(String city)` | `order by name` |
| `First`, `Top3` | `findTop3ByCityOrderByRatingDesc(String city)` | `limit 3` |
| A nested property | `findByAddressCity(String city)` | The `city` field of the embedded or related `address` |

The return type is part of the contract: `Optional<T>` for at most one row (two rows are an
`IncorrectResultSizeDataAccessException`), `List<T>`, `Stream<T>`, `Page<T>`, `boolean`, `long`.

Property names are those of the **Java fields**, not of the columns. `findBySupplierKey` needs a field
`supplierKey`, whatever the column is called. And camel case is how the parser finds the boundaries: a name
like `findByBrandName` is read as "the `name` of `brand`", which fails with
`No property 'name' found for type 'String'` when `brand` is a plain string.

Derived queries are right for one or two conditions. When the name needs three `And`s to say what it does,
write the query.

### `@Query`: JPQL, and native SQL when you need it

```java
@Query("select s from SupplierEntity s where s.rating >= :minimum and s.address.city = :city")
List<SupplierEntity> goodSuppliersIn(@Param("city") String city, @Param("minimum") int minimum);
```

JPQL looks like SQL and is written against **entities and their fields**, not tables and columns:
`SupplierEntity`, `s.rating`, `s.address.city`. Hibernate translates it to the SQL of the database it is
connected to. Like a derived query, it is parsed at start-up, so a misspelt field stops the application
before it serves a request.

| | JPQL (`@Query("…")`) | Native SQL (`@Query(value = "…", nativeQuery = true)`) |
|---|---|---|
| Written against | Entities and fields | Tables and columns |
| Checked at start-up | Yes, against the mapping | No. It fails when it first runs |
| Portable between databases | Yes | No |
| Can use | What JPQL and Hibernate's extensions offer: joins over relationships, aggregates, sub-queries, most functions | Everything MySQL has: window functions, `MATCH … AGAINST`, hints, JSON functions, CTEs |
| Result | Entities, projections, scalars | Columns, mapped to entities or projections by name |
| Paging | Spring Data derives the count query | Give a `countQuery` yourself when the derived one is wrong |

Start with JPQL. Go native when the query needs something only the database can say, and put a test on it,
because nothing else checks it.

Parameters are bound by name with `@Param`. Never build a query by concatenating strings: named parameters
are sent to the database separately from the SQL, and that, not escaping, is what prevents SQL injection.

A `@Query` that changes data (`update …`, `delete …`) also needs `@Modifying`, and runs straight against the
database: objects already loaded in the persistence context do not notice.

**Optional filters.** A search form has filters that may be empty. One JPQL pattern handles it without
building the query dynamically: `(:city is null or s.address.city = :city)`. The database's optimiser removes
the dead half. For more than a few optional filters, use Specifications or Querydsl instead; that is a topic
for your own reading.

### `Pageable`, `Page` and `Slice`

Add a `Pageable` parameter to any query method and return a `Page`:

```java
Page<SupplierEntity> findByCountry(String country, Pageable pageable);

Page<SupplierEntity> page = suppliers.findByCountry("IN", PageRequest.of(2, 20, Sort.by("name")));
```

`PageRequest.of(2, 20, Sort.by("name"))` is the third page of twenty (pages count from 0), ordered by name.
Spring Data then runs **two** statements:

```sql
select … from suppliers where country = ? order by name limit ?, ?     -- offset 40, 20 rows
select count(*) from suppliers where country = ?
```

and gives you a `Page`: `getContent()`, `getTotalElements()`, `getTotalPages()`, `getNumber()`, `hasNext()`.

Things to know before you rely on it:

- **Always sort.** Without `order by`, the database may return rows in any order, and "page 2" is then not
  the rows after page 1. Sort by something unique, or add the id as the last sort key.
- **The count costs a query.** Spring Data skips it when it can tell the answer from the page itself (a first
  page that is not full). If you never show a total, return `Slice<T>` instead of `Page<T>`: one statement,
  which fetches one row more than asked to know whether there is a next page.
- **Deep pages are slow.** `limit 100000, 20` makes MySQL read and throw away a hundred thousand rows. For
  "load more" over large tables, page by key instead: `where id > :lastSeen order by id limit 20`.
- **`Pageable` and `Page` are Spring Data types.** A service or a controller that takes them is tied to the
  persistence library. This course converts at the boundary, to a small page type of the application's own.
- Cap the page size at the API. `size=1000000` is a denial-of-service request.

### Projections: read what you need

A list page shows a name and a brand. Loading whole entities for it reads every column, including long
descriptions, builds managed objects, and takes a snapshot of each for dirty checking, all to be thrown away.
A projection asks for the columns only.

```java
public interface SupplierName {          // an interface projection
    String getSupplierKey();
    String getName();
}

List<SupplierName> findByCountryOrderByName(String country);
// select supplier_key, name from suppliers where country = ? order by name
```

Spring Data sees that the return type is not the entity, selects only the properties the getters name, and
returns proxies that implement the interface.

| Kind | How | Note |
|---|---|---|
| Interface projection | An interface with getters named like the entity's properties | Least code. Only the named columns are selected |
| Class (DTO) projection | A class or record whose constructor parameters are named like the properties | A real object: can be serialised, compared, put in a cache |
| In JPQL | `select new com.example.SupplierName(s.supplierKey, s.name) from …` | When the query is a `@Query` anyway |
| Dynamic | `<T> List<T> findByCountry(String country, Class<T> type)` | The caller chooses the shape |

Words between `find` and `By` are ignored by the parser, so `findNamesByCountry` and `findByCountry` are the
same query; use them to give two methods with different return types different names.

One trap: an interface projection with a computed getter (`@Value("#{target.name + ' ' + target.city}")`, an
"open" projection) cannot know which columns it needs, so Spring Data loads the whole entity again.

Projections are read-only. They are not managed, and changing one changes nothing.

## 4 · REST with JPA: two models and the adapter between them

### Why the entity is not the API model

The fastest way to "REST with JPA" is to return the entity from the controller. It works in a demo. In a
system that lives, it couples three things that change for different reasons.

| If the entity is the JSON | What happens |
|---|---|
| A column is renamed or split | The API changes with it, and every client breaks |
| The entity has a lazy relationship | Serialising it either fails (`LazyInitializationException`), or loads the whole graph one query at a time, or loops forever between parent and child |
| The entity is the request body | A client can set any field that has a setter: the id, the audit timestamps, the owner. This is the mass-assignment vulnerability |
| The entity has internal columns | They are in the response unless every one is remembered and annotated away |
| The API needs a field the table does not have | It ends up as a `@Transient` field on the entity, and the persistence model fills with presentation |

So there are (at least) two models, and something between them.

### Three kinds of type, and where each lives

```
HTTP            api                 application           domain               infrastructure          MySQL
─────────────────────────────────────────────────────────────────────────────────────────────────────────────
 JSON  ⇄  request / response  →   service (use case)  →  port: an        ←  adapter: implements   →   tables
          records, validation                            interface and       the port with Spring
          annotations                                    plain records       Data and entities
```

| Model | Shaped by | Framework types allowed |
|---|---|---|
| API model: request and response records | What clients need | Jackson and validation annotations |
| Domain model: records and rules | The business | None |
| Persistence model: entities | The tables | `jakarta.persistence` |

The domain declares what it needs as an interface, a **port**: "find a product by key", "save a product".
The **adapter** in `infrastructure` implements it with a Spring Data repository and maps between entities and
domain objects. The service depends on the port and never sees an entity, a `Pageable` or an
`EntityManager`. Replacing how data is kept (a map yesterday, MySQL today, another service next month) then
changes one package.

Three models are not always worth it. For a table that is edited as it is, an admin screen for example, an
entity and a response record are enough. The line that should not be crossed is the first one: entities
stay out of controllers.

### Mapping in both directions

**Reading** is the easy direction: build the domain object from the entity's getters. It has to happen while
the persistence context is open, because it may touch lazy relationships.

**Writing** has a right way and a tempting way.

```java
// Right: load the managed entity, change it, let dirty checking write the difference
SupplierEntity entity = jpa.findBySupplierKey(supplier.key()).orElse(null);
if (entity == null) {
    entity = new SupplierEntity(supplier.key(), supplier.name());     // new: will be INSERTed
} else {
    entity.rename(supplier.name());                                   // managed: will be UPDATEd if changed
}
jpa.save(entity);

// Tempting: build a fresh entity with the old id and save it
jpa.save(new SupplierEntity(id, supplier.key(), supplier.name()));    // merge: every column overwritten
```

The second version makes Hibernate `merge` a detached object: it loads the row anyway, then copies **every**
field over it, including the ones the caller did not mean to touch and did not have (audit columns,
collections). The first version changes what changed, and sends no `UPDATE` at all when nothing did.

Mapping code is dull, and that is its quality. Write it by hand while the models are small; a mapper
generator such as MapStruct earns its place when there are dozens of types.

### Transactions around the mapping, and open-in-view

With `open-in-view` off, an entity returned from a repository call made outside a transaction is detached
the moment the call returns. Read a lazy relationship of it and you get:

```
LazyInitializationException: failed to lazily initialize a collection of role: … - no Session
```

The fix is not to switch `open-in-view` back on, and not to make the relationship eager. It is to put the
boundary in the right place: the method that loads **and maps** runs in one transaction.

```java
@Transactional(readOnly = true)
public Optional<Supplier> findByKey(String key) {
    return jpa.findBySupplierKey(key).map(this::toDomain);    // lazy data is read here, inside
}
```

`readOnly = true` tells Hibernate not to keep snapshots for dirty checking and not to flush, and lets the
driver and the database optimise. Put `@Transactional` on the class for the writing methods and
`@Transactional(readOnly = true)` on each reading method. Transactions get a session of their own on Day 3.

### What the database refuses, and what the client sees

The application checks "is this key free?" and then inserts. Between the check and the insert, another
request can insert the same key. The check is a courtesy that produces a good error message; the **unique
constraint is the rule**. The same goes for `NOT NULL` and foreign keys.

When MySQL refuses a statement, the exception travels up translated twice: the driver's
`SQLIntegrityConstraintViolationException` becomes Hibernate's `ConstraintViolationException`, which Spring
translates to `DataIntegrityViolationException`, a class in Spring's own hierarchy that is the same for
every database and every persistence technology. That translation is what `@Repository` adds to a class
beyond making it a bean. An API maps it to a status code in its exception handler: `409 Conflict` for a
duplicate, not `500`.

## 5 · Relationships: `@ManyToOne` and `@OneToMany`

### One foreign key, seen from two sides

In the database a one-to-many relationship is one thing: a foreign-key column in the table on the "many"
side. Order lines have an `order_id`; the orders table has no column about lines at all.

```
purchase_orders                 purchase_order_lines
┌────┬──────────┐               ┌────┬──────────┬─────────┬──────────┐
│ id │ number   │               │ id │ order_id │ sku     │ quantity │
├────┼──────────┤               ├────┼──────────┼─────────┼──────────┤
│  7 │ PO-1007  │ ◄──────────── │ 31 │    7     │ PAN-26  │    10    │
│    │          │ ◄──────────── │ 32 │    7     │ PAN-30  │     4    │
└────┴──────────┘               └────┴──────────┴─────────┴──────────┘
```

In Java it can be seen from either side, or both:

```java
@Entity
public class PurchaseOrderLine {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id")
    private PurchaseOrder order;                 // many lines, one order
}

@Entity
public class PurchaseOrder {
    @OneToMany(mappedBy = "order")
    private List<PurchaseOrderLine> lines = new ArrayList<>();     // one order, many lines
}
```

`@ManyToOne` alone is a unidirectional relationship and often all you need. Adding the `@OneToMany` side
makes it bidirectional: convenient when the parent is what you load and the children come with it.

### The owning side and `mappedBy`

With two Java fields for one column, Hibernate needs to know which one it should believe when it writes the
foreign key. That one is the **owning side**.

- The owning side is the one with `@JoinColumn`: the side **where the column is**. For one-to-many that is
  always the "many" side, the `@ManyToOne`.
- The other side says `mappedBy = "order"`: "I am the mirror image of the field `order` over there." The
  value is the name of the **Java field** on the owning side, not of a column.

Two consequences:

- Adding a line to `order.getLines()` without setting `line.order` saves a line with no order, or fails on
  the `NOT NULL` column. **Only the owning side is written.** The list is for reading.
- Forgetting `mappedBy` on the `@OneToMany` makes Hibernate assume a second, separate relationship and look
  for a join table `purchase_order_lines_lines` that nobody created.

Keep the two sides in step with one method on the parent, and make it the only way to add a child:

```java
public PurchaseOrderLine addLine(String sku, int quantity) {
    PurchaseOrderLine line = new PurchaseOrderLine(this, sku, quantity);   // sets the owning side
    lines.add(line);                                                       // keeps the mirror true
    return line;
}
```

### Fetch types and their defaults

A relationship is loaded either with its owner (`EAGER`) or when it is first touched (`LAZY`).

| Relationship | Default | Recommendation |
|---|---|---|
| `@ManyToOne` | `EAGER` | Write `fetch = FetchType.LAZY`. Always |
| `@OneToOne` | `EAGER` | The same |
| `@OneToMany` | `LAZY` | Leave it |
| `@ManyToMany` | `LAZY` | Leave it |

The defaults for the "to-one" side are a historical accident of the specification. `EAGER` cannot be switched
off per query: every load of a line would load its order, and that order's supplier, and so on, whether the
use case needs them or not. `LAZY` everywhere, plus an explicit instruction in the queries that need more, is
the only arrangement you can tune.

A lazy `@ManyToOne` holds a **proxy**: an object with only the id, which loads the row when another field is
read. A lazy collection is a Hibernate collection class that runs its `select … where order_id = ?` on first
use. Both need an open persistence context when that moment comes; that is the
`LazyInitializationException` of the previous topic.

### Cascade and orphan removal

By default every entity is saved and deleted on its own. A cascade passes an operation on the parent to its
children.

| Setting | Effect |
|---|---|
| `cascade = CascadeType.PERSIST` | Saving a new parent saves the new children in its list |
| `cascade = CascadeType.REMOVE` | Deleting the parent first deletes its children |
| `cascade = CascadeType.ALL` | All operations: persist, merge, remove, refresh, detach |
| `orphanRemoval = true` | A child taken **out of the list** is deleted, not just unlinked |

```java
@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
private List<PurchaseOrderLine> lines = new ArrayList<>();
```

With that line, an order and its lines behave as one unit: there is no repository for lines, they are saved
by saving the order and removed by removing them from the order.

Use it only where the children **belong** to the parent and have no life of their own: order lines, the
variants of a product, the items of a checklist. Never cascade `REMOVE` towards something shared. A
`@ManyToOne` with `cascade = ALL` deletes the parent when one child is deleted, and then fails on, or takes
along, everything else that hung on that parent.

Cascade in JPA is not `ON DELETE CASCADE` in the database. The JPA cascade runs in Java: Hibernate loads the
children and deletes them one by one, so their callbacks run and the persistence context stays correct. A
database cascade is one statement and Hibernate does not know it happened.

### Collections, `equals` and ordering

- Initialise the collection field (`= new ArrayList<>()`) and never replace it with another list. Hibernate
  swaps in its own collection class and tracks changes to **that** object.
- A `List` without `@OrderBy` or `@OrderColumn` comes back in whatever order the database returns.
  `@OrderBy("id")` adds an `order by` to the loading query.
- `equals` and `hashCode` on entities are a subject of their own. The safe choices are: do not override them
  and never compare entities from different persistence contexts, or base them on the business key. Never
  base them on a generated id, which is `null` until the insert, and never let an IDE or a library generate
  them from all fields.

## Interview questions

1. **What is the difference between JPA, Hibernate and Spring Data JPA?**
   JPA is a specification: annotations and the `EntityManager` API. Hibernate is an implementation of it; it
   generates the SQL. Spring Data JPA sits on top and generates repository implementations from interfaces.
   Spring Data calls JPA, JPA is Hibernate, Hibernate calls JDBC.

2. **What is the persistence context?**
   The set of entity objects an `EntityManager` currently manages, at most one per row. It gives identity
   (the same row is the same object), a first-level cache, and dirty checking. With Spring it lives for one
   transaction.

3. **Name the states of an entity.**
   Transient (new, unknown to JPA), managed (in the persistence context, changes are written), detached (has
   a row, context closed, changes are ignored), removed (scheduled for deletion).

4. **Why did my `UPDATE` happen without a call to `save`?**
   The entity was managed. At commit Hibernate compares managed entities with the snapshot taken at load and
   writes the differences. `save` is needed for new objects, not for managed ones.

5. **Which `@GeneratedValue` strategy do you use on MySQL, and what does it cost?**
   `IDENTITY`, which uses `AUTO_INCREMENT`; MySQL has no sequences. The cost: the insert must run
   immediately to obtain the id, and Hibernate cannot batch such inserts through JDBC.

6. **`EnumType.ORDINAL` or `EnumType.STRING`?**
   `STRING`. `ORDINAL` stores the position, so inserting or reordering a constant silently changes the
   meaning of existing rows.

7. **What does `spring.jpa.hibernate.ddl-auto=update` do, and why is it not used in production?**
   It adds missing tables and columns at start-up. It cannot rename, drop, change types or move data, leaves
   no record, and behaves differently per environment. Production uses versioned migrations and `validate`.

8. **How does Flyway know what to run?**
   It keeps `flyway_schema_history` in the database with the version and checksum of every applied
   migration, and runs the files whose version is higher, in numeric order.

9. **A colleague fixed a typo in `V1__…sql` and now nothing starts. Why, and what do you do?**
   The file's checksum no longer matches the one recorded when it was applied. Revert the edit and put the
   change in a new versioned migration. `repair` is only for changes known to be harmless.

10. **What is a derived query?**
    A repository method without an implementation or `@Query`, whose name Spring Data parses into a query:
    `findByStatusOrderByNameAsc`. It is validated against the entity when the application starts.

11. **JPQL or native SQL?**
    JPQL is written against entities, checked at start-up and portable. Native SQL is written against tables,
    can use everything the database offers, and is checked only when it runs. Default to JPQL.

12. **What does a method that returns `Page<T>` cost compared with `List<T>`?**
    A second statement that counts all matching rows. `Slice<T>` avoids it when the total is not needed.

13. **What is a projection and when do you use one?**
    A query result that is not the entity: an interface or record with a subset of the properties. Spring
    Data selects only those columns. Use it for lists and look-ups that are read and never changed.

14. **Why should a controller not return an entity?**
    It ties the API to the table layout, exposes internal columns, invites mass assignment when used as a
    request body, and fails or over-fetches on lazy relationships during serialisation.

15. **What is the owning side of a relationship?**
    The side whose field Hibernate uses to write the foreign key: the one with `@JoinColumn`, for one-to-many
    the `@ManyToOne` side. The other side declares `mappedBy` and is read-only as far as the column goes.

16. **What are the default fetch types?**
    `EAGER` for `@ManyToOne` and `@OneToOne`, `LAZY` for `@OneToMany` and `@ManyToMany`. Make the to-one
    sides `LAZY` explicitly.

17. **What is the difference between `CascadeType.REMOVE` and `orphanRemoval = true`?**
    `REMOVE` deletes the children when the parent is deleted. `orphanRemoval` also deletes a child that is
    removed from the parent's collection while the parent lives on.

18. **What causes a `LazyInitializationException`, and what is the right fix?**
    A lazy relationship was touched after the persistence context closed. Load and map inside one
    transaction, or fetch the relationship in the query. Not `open-in-view`, and not `EAGER`.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

ShopCentral with its catalogue in MySQL. The API answers exactly as it did this morning, and behind it:

- The `catalog` database has four tables, `stores`, `categories`, `products` and `variants`, created and
  seeded by two Flyway migrations. Hibernate creates nothing; it validates.
- `ProductEntity`, `VariantEntity` and an embedded `AuditStamp` map the tables, and a Spring Data repository
  with derived queries, one JPQL query, paging and a projection reads and writes them.
- The domain's `ProductRepository` is implemented by a JPA adapter. `ProductService` and `ProductController`
  were not touched for it.
- A product created with `POST /api/products` is a row, and is still there after a restart.
- Three routes that only make sense with a database behind them now do real work:
  `GET /api/products?q=`, `GET /api/products/summaries` and `GET`/`POST /api/products/{key}/variants`.
- The in-memory repositories and their JSON seed are gone from the application. Copies live on in the test
  sources as fakes.

Prices and orders stay in memory until Day 3.

## Feature brief

**As** the team that runs ShopCentral, **we want** the catalogue kept in MySQL, with a schema that is
versioned and reviewed like code, **so that** products survive a restart, two instances of the application
can serve the same catalogue, and a schema change is a file in a pull request instead of a surprise at
start-up.

Acceptance criteria:

1. `./mvnw verify` is green with **7 tests in the starter module and 132 in the application, none skipped**.
2. No route changed its answer: every test that was green when you opened the starter is green at the end,
   with its assertions unchanged.
3. The tables of `catalog` are created only by `V1__catalog_schema.sql` and filled only by
   `V2__catalog_seed.sql`; `flyway_schema_history` shows both with `success = 1`.
   `spring.jpa.hibernate.ddl-auto` is `validate`.
4. A product created through the API is a row in `catalog.products` and is served after a restart.
5. `GET /api/products/summaries` sends a statement that selects three columns.
6. A product is served with its variants, a variant can be added through its product, and deleting a product
   deletes its variants.
7. `jakarta.persistence` and `org.springframework.data` are imported only in `infrastructure` packages.
8. No `InMemory…Repository` is left under `src/main`.

How you work: a copy of the starter (or a branch), a green build after every lab, a commit after every lab if
you use Git. Between Lab 4 and Lab 5 the application serves products without their variants; that is planned
and Lab 4 says so.

## Before the session

**You need** JDK 17 or newer, your IDE, and a running Docker engine with the `mysql:8.4` image, as installed
with the course's [set-up guide](../../SETUP.md).

**Open the starter.** Copy this session's `starter/` folder to a place of your own, inside your home
directory, and open the copy in your IDE as a Maven project. The starter is the previous session, finished,
plus some code that is not today's lesson.

**Start MySQL**, in the folder that holds `compose.yaml`:

```
docker compose up -d --wait
docker compose ps
```

```
NAME           IMAGE       …   STATUS                    PORTS
sbmc-mysql-1   mysql:8.4   …   Up 10 seconds (healthy)   127.0.0.1:3306->3306/tcp
```

**The commands of the session.**

| | macOS, Linux | Windows (PowerShell) |
|---|---|---|
| Build and test everything | `./mvnw verify` | `.\mvnw.cmd verify` |
| The same from scratch | `./mvnw clean verify` | `.\mvnw.cmd clean verify` |
| Run one test class | `./mvnw test -pl shopcentral-app -am -Dtest=FlywayMigrationTest -Dsurefire.failIfNoSpecifiedTests=false` | `.\mvnw.cmd test -pl shopcentral-app -am "-Dtest=FlywayMigrationTest" "-Dsurefire.failIfNoSpecifiedTests=false"` |
| Build the JAR without tests | `./mvnw -q package -DskipTests` | `.\mvnw.cmd -q package -DskipTests` |
| Run the application | `java -jar shopcentral-app/target/shopcentral.jar` | the same |
| Look into the database | `docker compose exec mysql mysql -ushopcentral -pshopcentral catalog -e "show tables"` | the same |

The long "one test class" command is long for a reason: the project has two modules, `-pl shopcentral-app
-am` builds the application and the module it needs, and the last option keeps Maven from complaining that
the other module has no test of that name. Running the test class from your IDE is equivalent and quicker.

In PowerShell, put every `-D…` argument that contains a dot in double quotes.

The `mysql` command prints `mysql: [Warning] Using a password on the command line interface can be insecure.`
before every answer. Ignore it; the guide leaves it out. For several statements, open a prompt instead and
leave it with `exit`:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral catalog
```

**Run the first build.** The tests start a MySQL container of their own, on a free port, so they need Docker
but not the Compose container. Expected, after two to three minutes the first time and about half a minute
after that:

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
…
[INFO] Tests run: 132, Failures: 0, Errors: 0, Skipped: 40
[INFO] BUILD SUCCESS
```

The 40 skipped tests are today's work. Five test classes in `shopcentral-app/src/test/java/com/shopcentral/jpa/`
and seven single tests elsewhere carry `@Disabled("enable in Lab N")`; each lab's Verify removes some.

**See where you start.** Run the application and send two requests, with the files in `http/`, with Postman,
or with `curl`:

```
GET http://localhost:8080/api/products/cotton-kurta
GET http://localhost:8080/api/system/database
```

The first answers with the kurta and its three variants, from a map in memory. The second answers
`{"product":"MySQL","version":"8.4.13","database":"catalog",…}`: the connection has been there since Day 1.
Now look into that database:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral catalog -e "show tables"
```

It prints nothing. A connected database with no tables: that is the starting point. Stop the application
(Ctrl+C).

**Ports.** Every port can be set from the environment, and the tests are not affected by any of it.

| Variable | Default | Read by |
|---|---|---|
| `MYSQL_PORT` | 3306 | `compose.yaml` (the port published on your machine) and the application |
| `SERVER_PORT` | 8080 | the application |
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

- `StoreEntity` and `CategoryEntity` with their Spring Data repositories and adapters, complete. The same
  pattern three times is not three lessons; you write it for products and read it for these two.
- `V2__catalog_seed.sql`, and `V1__catalog_schema.sql` with three of its four tables.
- Everything outside `infrastructure`: the `q` parameter, the summaries route and the two variant routes in
  `ProductController`, their methods in `ProductService`, and the two new methods of the domain's
  `ProductRepository`. They already work, served from memory.
- Copies of the three in-memory repositories in `src/test/java/com/shopcentral/testing/fake/`, and the test
  annotation `@JpaSliceTest`.
- In `application-dev.yml`, logging of every SQL statement and its parameters for the `dev` profile.

**Finding your way.** The starter has `TODO(lab-x.y)` comments, x the lab and y the step. IntelliJ IDEA lists
them under *View → Tool Windows → TODO*; in VS Code search for `TODO(lab-`. The classes of today are all in
`shopcentral-app/src/main/java/com/shopcentral/catalog/product/infrastructure/`; the guide calls that folder
`infrastructure/`.

**For the trainer: the clock.** Lab minutes include the few minutes of teaching from the study notes that
open each lab.

| Time | Block |
|---|---|
| 11:40 | Opening: where the catalogue lives now, the feature brief (5) |
| 11:45 | Lab 1 (20) |
| 12:05 | Lab 2 (15) |
| 12:20 | Lab 3, first part: study notes §3 without `@Query`, then steps 1 to 4 (20) |
| 12:40 | **Break.** Everything compiles and the application starts |
| 12:55 | Lab 3, second part: `@Query`, steps 5 and 6, Verify (5) |
| 13:00 | Lab 4 (20) |
| 13:20 | Lab 5 (15) |
| 13:35 | Ship it and wrap-up (10) |
| 13:45 | The day's checkpoint |

The break comes 60 minutes into the session, inside Lab 3, after its step 4. If the room is ahead, finish
Lab 3 before the break; if it is behind at 12:20, teach §3 before the break and do all of Lab 3 after it, and
take the five minutes from the wrap-up.

## Lab 1 · JPA, Hibernate and Spring Data: the first `@Entity`, `@Id`, `@GeneratedValue`, `@Column`, `@Enumerated`, `@Embedded` (20 min)

### Problem

The catalogue is a `LinkedHashMap` in `InMemoryProductRepository`. Create a product, restart the application,
and it is gone; start a second instance and it has a catalogue of its own. The data has to move into the
`catalog` database that has been sitting there, connected and empty, since Day 1. The first step is to say
how a product is laid out as a row.

### Concept

JPA is the specification (`jakarta.persistence`), Hibernate implements it and writes the SQL, Spring Data
generates repositories on top. An entity is a class with `@Entity`, an `@Id` and a no-argument constructor;
its fields become columns, and annotations say how. On MySQL the id strategy is `IDENTITY`. Recap in
[Study notes §1 · JPA, Hibernate and Spring Data](#1--jpa-hibernate-and-spring-data-entities-and-their-annotations).

### Steps

Open `infrastructure/ProductEntity.java` and `infrastructure/AuditStamp.java`, and beside them
`domain/Product.java`. The domain's `Product` is a record and stays as it is. `ProductEntity` is a second
class for the same thing, shaped by the table: it has the fields, a constructor, a `change` method and
getters, and no annotation that matters yet. You add them.

1. **`TODO(lab-1.1)` The embeddable.** In `AuditStamp.java`, replace the three TODO comments:

   ```java
   import jakarta.persistence.Column;
   import jakarta.persistence.Embeddable;

   @Embeddable
   public class AuditStamp {

       @Column(name = "created_at", nullable = false, updatable = false)
       private Instant createdAt;

       @Column(name = "updated_at", nullable = false)
       private Instant updatedAt;
   ```

2. **`TODO(lab-1.2)` The entity and its table.** In `ProductEntity.java`:

   ```java
   @Entity
   @Table(name = "products")
   public class ProductEntity {
   ```

   Every annotation of this lab is imported from `jakarta.persistence`. If your IDE offers `org.hibernate…`
   or `org.springframework.data.annotation.Id`, it is the wrong one.

3. **`TODO(lab-1.3)` The primary key.**

   ```java
       @Id
       @GeneratedValue(strategy = GenerationType.IDENTITY)
       private Long id;
   ```

4. **`TODO(lab-1.4)` The columns.** One `@Column` above each of the five fields:

   ```java
       @Column(name = "product_key", nullable = false, unique = true, updatable = false, length = 64)
       private String productKey;

       @Column(nullable = false, length = 120)
       private String name;

       @Column(length = 2000)
       private String description;

       @Column(nullable = false, length = 80)
       private String brand;

       @Column(name = "category_key", nullable = false, length = 64)
       private String categoryKey;
   ```

   The field is `productKey` and not `key` because `key` is a reserved word in MySQL.

5. **`TODO(lab-1.5)` The enum.**

   ```java
       @Enumerated(EnumType.STRING)
       @Column(nullable = false, length = 16)
       private ProductStatus status;
   ```

6. **`TODO(lab-1.6)` The embedded value.**

   ```java
       @Embedded
       private AuditStamp audit = new AuditStamp();
   ```

   Leave the `variants` field and its `@Transient` alone: `@Transient` tells JPA to ignore the field, and
   Lab 5 replaces it.

7. **`TODO(lab-1.7)` The callback.** Replace the TODO comment, below `removeVariant`:

   ```java
       @PrePersist
       @PreUpdate
       void stamp() {
           audit.touch(Instant.now());
       }
   ```

   (`java.time.Instant`.)

8. **`TODO(lab-1.8)` Let Hibernate create the tables, for this lab only.** There is no `products` table yet.
   In `shopcentral-app/src/main/resources/application.yml`, replace the `TODO(lab-1.8)` comment under
   `spring.jpa`, at the same indentation as `open-in-view`:

   ```yaml
       hibernate:
         ddl-auto: create-drop
   ```

   Leave the `TODO(lab-2.3)` comment below it.

9. **Enable the test.** In `shopcentral-app/src/test/java/com/shopcentral/jpa/ProductEntityMappingTest.java`,
   delete the line `@Disabled("enable in Lab 1")` above the class. Leave the two
   `@Disabled("enable in Lab 2")` lines further down.

### Verify

Run `ProductEntityMappingTest`, from the IDE or with:

```
./mvnw test -pl shopcentral-app -am -Dtest=ProductEntityMappingTest -Dsurefire.failIfNoSpecifiedTests=false
```

Expected at the end:

```
[WARNING] Tests run: 6, Failures: 0, Errors: 0, Skipped: 2, Time elapsed: … -- in com.shopcentral.jpa.ProductEntityMappingTest
[INFO] BUILD SUCCESS
```

Scroll up in the output. The test prints every statement Hibernate sends. First the table it made of your
annotations (and of the two entities that were already there):

```
Hibernate: create table products (created_at datetime(6) not null, id bigint not null auto_increment, updated_at datetime(6) not null, category_key varchar(64) not null, product_key varchar(64) not null, brand varchar(80) not null, name varchar(120) not null, description varchar(2000), status enum ('ARCHIVED','DRAFT','PUBLISHED') not null, primary key (id)) engine=InnoDB
Hibernate: alter table products add constraint UKie7q5j7dkkg1ejjwmm7qokt4o unique (product_key)
```

Then the work of the tests:

```
Hibernate: insert into products (created_at,updated_at,brand,category_key,description,name,product_key,status) values (?,?,?,?,?,?,?,?)
Hibernate: update products set updated_at=?,brand=?,category_key=?,description=?,name=?,status=? where id=?
```

Read three things off these lines. The `INSERT` has no `id`: MySQL hands it out. The `UPDATE` has no
`product_key` and no `created_at`: that is `updatable = false`. And nobody called `save` for that `UPDATE`;
open the test `theEmbeddedAuditStampIsTwoColumnsOfTheSameTable` and find what did happen.

Now see it in your own database. Build the JAR and start the application:

```
./mvnw -q package -DskipTests
java -jar shopcentral-app/target/shopcentral.jar
```

In a second terminal:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral catalog -e "show tables; show create table products\G"
```

```
Tables_in_catalog
categories
products
stores
*************************** 1. row ***************************
       Table: products
Create Table: CREATE TABLE `products` (
  `created_at` datetime(6) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `updated_at` datetime(6) NOT NULL,
  `category_key` varchar(64) NOT NULL,
  `product_key` varchar(64) NOT NULL,
  `brand` varchar(80) NOT NULL,
  `name` varchar(120) NOT NULL,
  `description` varchar(2000) DEFAULT NULL,
  `status` enum('ARCHIVED','DRAFT','PUBLISHED') NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKie7q5j7dkkg1ejjwmm7qokt4o` (`product_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
```

**Stop the application with Ctrl+C in its terminal** (not with the IDE's stop button, and not by closing the
window), and run `show tables` again: it prints nothing. `create-drop` dropped them on the way out.

The API still answers from memory, by the way. Nothing uses the entity yet.

### Watch out

- **Imports.** `@Id` exists in `jakarta.persistence` and in `org.springframework.data.annotation`. With the
  wrong one the start fails with
  `Entity '…ProductEntity' has no identifier (every '@Entity' class must declare or inherit at least one '@Id' or '@EmbeddedId' property)`.
- **`@Embeddable` forgotten on `AuditStamp`:** nothing fails. Hibernate accepts `@Embedded` on the field
  alone. The specification asks for `@Embeddable` on the class, other tools read it, and a reader of
  `AuditStamp` sees what it is; keep both.
- **Step 8 forgotten:** the test fails with `Table 'catalog.products' doesn't exist`. Without `ddl-auto`
  nobody creates a table.
- **Do not run the whole build in this state** unless you have a minute to spare. `./mvnw verify` passes, but
  two Spring contexts share one test database and both try to drop their tables when the container is
  already gone: the build waits 30 seconds at the end and prints
  `Surefire is going to kill self fork JVM`. Lab 2 removes the cause.
- **If the application was killed instead of stopped,** the three tables are still there. Lab 2 begins by
  checking for that.
- The table Hibernate made is not the table you would have written: columns in alphabetical order, a
  constraint called `UKie7q5j7dkkg1ejjwmm7qokt4o`, and an `ENUM` column that needs an `ALTER TABLE` for every
  new status. Keep the output in view for Lab 2.

### Challenge

Change `EnumType.STRING` to `EnumType.ORDINAL` and run the test again. One test fails: which, and what did
Hibernate make of the column this time (look for `status` in the `create table` line)? Then imagine a status `REVIEW` is added between `DRAFT` and `PUBLISHED`
next year: what do the existing rows mean afterwards? Put `STRING` back.

### In the real world

Entities are written to fit a schema far more often than the other way round: the table usually exists, with
a DBA's naming rules and a history. `@Table` and `@Column(name = …)` are how the Java names stay Java names.
Teams differ on how much to repeat in annotations what the schema already says (`nullable`, `length`,
`unique`); repeating it costs little and lets `validate`, tests on generated schemas and readers of the class
see the constraints without opening the migration. What teams do not differ on: the surrogate id stays
inside, the business key goes outside, and enums are stored by name.

## Lab 2 · Flyway migrations and seed data (15 min)

### Problem

The schema now is whatever Hibernate made of the annotations at the last start, and it is deleted at every
stop. Nobody reviewed it, there is no seed data in it, and a colleague's machine may have a different one.
The schema has to become files in the repository that are applied in order, once, everywhere.

### Concept

Flyway runs the SQL files in `db/migration` at start-up, before Hibernate, and records each in
`flyway_schema_history` with a checksum. File names are `V<version>__<description>.sql` with two underscores.
An applied migration is never edited; a change is a new file. Hibernate is then set to `validate`. Recap in
[Study notes §2 · Schema migrations with Flyway](#2--schema-migrations-with-flyway).

### Steps

First make sure Lab 1 left nothing behind:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral catalog -e "show tables"
```

If it lists tables, reset the database (this deletes its data, which today is nothing):

```
docker compose down -v
docker compose up -d --wait
```

1. **`TODO(lab-2.1)` Add Flyway.** In `shopcentral-app/pom.xml`, replace the TODO comment **and** the
   `flyway-core` dependency below it with:

   ```xml
       <!-- Flyway runs the migrations in src/main/resources/db/migration before Hibernate starts. Its support for
            each database is a module of its own. -->
       <dependency>
         <groupId>org.springframework.boot</groupId>
         <artifactId>spring-boot-starter-flyway</artifactId>
       </dependency>
       <dependency>
         <groupId>org.flywaydb</groupId>
         <artifactId>flyway-mysql</artifactId>
       </dependency>
   ```

   No versions: Spring Boot's parent manages both. Reload the Maven project in your IDE.

2. **`TODO(lab-2.2)` Write the `products` table.** Open
   `shopcentral-app/src/main/resources/db/migration/V1__catalog_schema.sql`. `stores`, `categories` and
   `variants` are there. Replace the TODO comment with the table for your entity, column for column:

   ```sql
   CREATE TABLE products (
       id           BIGINT        NOT NULL AUTO_INCREMENT,
       product_key  VARCHAR(64)   NOT NULL,
       name         VARCHAR(120)  NOT NULL,
       description  VARCHAR(2000) NULL,
       brand        VARCHAR(80)   NOT NULL,
       category_key VARCHAR(64)   NOT NULL,
       status       VARCHAR(16)   NOT NULL,
       created_at   DATETIME(6)   NOT NULL,
       updated_at   DATETIME(6)   NOT NULL,
       PRIMARY KEY (id),
       CONSTRAINT uk_products_key UNIQUE (product_key),
       CONSTRAINT fk_products_category FOREIGN KEY (category_key) REFERENCES categories (category_key)
   );

   CREATE INDEX ix_products_status ON products (status);
   ```

   Compare it with what Hibernate generated in Lab 1: your order of columns, a `VARCHAR` for the status,
   constraint names a person can read in an error message, and two things no annotation of yours asked for,
   a foreign key to `categories` and an index.

3. **`TODO(lab-2.3)` Hibernate validates, and nothing more.** In `application.yml`, change the value you set
   in Lab 1 and replace the TODO comment:

   ```yaml
     jpa:
       # No database connection is held while a response is written.
       open-in-view: false
       hibernate:
         # Flyway owns the schema. Hibernate only checks at start-up that the entities fit the tables.
         ddl-auto: validate
   ```

4. **Read the seed.** Open `V2__catalog_seed.sql` in the same folder: two stores, eight categories, ten
   products, twenty variants. Find how a variant gets its `product_id` when the ids are not known in advance,
   and why the categories are inserted in the order they are.

5. **Enable the tests.** Delete `@Disabled("enable in Lab 2")` in three places: above the class
   `FlywayMigrationTest`, and above the last two tests of `ProductEntityMappingTest`. Those two need what
   Hibernate's own schema did not have: seed data and a foreign key.

### Verify

```
./mvnw verify
```

```
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.jpa.ProductEntityMappingTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.jpa.FlywayMigrationTest
…
[INFO] Tests run: 132, Failures: 0, Errors: 0, Skipped: 29
[INFO] BUILD SUCCESS
```

`verify` also built the JAR. Start the application and read the log:

```
java -jar shopcentral-app/target/shopcentral.jar
```

```
o.f.c.i.s.JdbcTableSchemaHistory   : Schema history table `catalog`.`flyway_schema_history` does not exist yet
o.f.core.internal.command.DbValidate : Successfully validated 2 migrations (execution time 00:00.022s)
o.f.c.i.s.JdbcTableSchemaHistory   : Creating Schema History table `catalog`.`flyway_schema_history` ...
o.f.core.internal.command.DbMigrate : Current version of schema `catalog`: << Empty Schema >>
o.f.core.internal.command.DbMigrate : Migrating schema `catalog` to version "1 - catalog schema"
o.f.core.internal.command.DbMigrate : Migrating schema `catalog` to version "2 - catalog seed"
o.f.core.internal.command.DbMigrate : Successfully applied 2 migrations to schema `catalog`, now at version v2 (execution time 00:00.136s)
```

Stop it and start it again:

```
o.f.core.internal.command.DbMigrate : Current version of schema `catalog`: 2
o.f.core.internal.command.DbMigrate : Schema `catalog` is up to date. No migration necessary.
```

And in the database:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral catalog -e "show tables; select installed_rank, version, description, script, checksum, success from flyway_schema_history; select count(*) from products"
```

```
Tables_in_catalog
categories
flyway_schema_history
products
stores
variants
installed_rank	version	description	script	checksum	success
1	1	catalog schema	V1__catalog_schema.sql	-284473680	1
2	2	catalog seed	V2__catalog_seed.sql	1672957867	1
count(*)
10
```

Your checksum of `V1` may differ from this one: it is computed from the text of the file, and you typed part
of it. Stop the application. The data stays this time.

### Watch out

- **`Found non-empty schema(s) `catalog` but no schema history table.`** Flyway found tables it did not
  create: Lab 1's, left behind by an application that was killed. Reset the database as at the top of the
  steps.
- **A mistake in `V1` shows up in `V2`.** A misspelt column name in your `CREATE TABLE` is perfectly good SQL.
  The seed then fails with `Unknown column 'brand' in 'field list'`, `Location: db/migration/V2__catalog_seed.sql`.
  Because MySQL commits every DDL statement, `V1` stays applied and `V2` is recorded with `success = 0`; the
  next start says `Detected failed migration to version 2 (catalog seed).` Fix the file and reset the
  database. On your own machine, before anyone else has applied the file, that is allowed.
- **A mapping that does not fit the table** stops the start with
  `Schema validation: missing column [brand_name] in table [products]`: Hibernate's `validate`, doing its job.
- **One underscore in the file name** (`V1_catalog_schema.sql`) and Flyway ignores the file without a word.
- The tests are not affected by the state of your Compose database. They start a fresh MySQL container, and
  every build applies both migrations from nothing: your migrations are tested on every build.

### Challenge

With the application stopped and the database at version 2, change `VARCHAR(120)` to `VARCHAR(200)` for
`name` in your `products` table in `V1__catalog_schema.sql`. Run `./mvnw -q package -DskipTests` and start
the application. It refuses:

```
Migration checksum mismatch for migration version 1
-> Applied to database : -284473680
-> Resolved locally    : 1453000528
Either revert the changes to the migration, or run repair to update the schema history.
```

Why did `./mvnw verify` not catch this? Revert the edit, rebuild, and see the application start. What would
the file be called that really makes `name` longer? (Do not add it: Day 3 uses `V3`.)

### In the real world

Migrations are reviewed like code and are the part of a pull request that cannot be rolled back by reverting
it. Teams settle a few rules early: how versions are numbered when several branches add migrations at once
(timestamps, or a rule to renumber on merge), whether the application migrates at start-up (simple; needs DDL
rights for the application's database user) or a deployment step does (the application's user then needs no
DDL rights), and that every migration must work while the previous version of the application is still
running, because during a rolling deployment both are. That last rule is why a column is renamed in three
releases: add the new one, write to both, drop the old one.

## Lab 3 · `JpaRepository`, derived queries, `@Query`, paging and projections (25 min)

### Problem

There is a table with ten products and an entity that maps it, and no code that reads a single row. Writing
that code by hand means an `EntityManager`, a query string, a count query and a loop for each of the
catalogue's questions: by key, by brand, by status one page at a time, by a search text.

### Concept

A Spring Data repository is an interface; the implementation is generated at start-up. `JpaRepository` brings
`save`, `findById`, `findAll`, `delete`, `count`. A method named by the grammar (`findBy…`, `existsBy…`,
`countBy…`) becomes a query; `@Query` holds JPQL for what a name cannot say; a `Pageable` parameter and a
`Page` result add paging and a count; an interface as return type selects only its columns. Recap in
[Study notes §3 · Spring Data repositories](#3--spring-data-repositories-derived-queries-query-paging-and-projections).

### Steps

Open `infrastructure/ProductJpaRepository.java`. It already extends `JpaRepository<ProductEntity, Long>`, and
it has seven placeholder methods with a body that throws, so that today's tests compile. **A step turns a
placeholder into a query by deleting the word `default` and the body.** Delete the step's `// TODO(lab-…)`
comment above it too. What is left is a declaration ending in a semicolon, and Spring Data writes the query
for it.

1. **`TODO(lab-3.1)` Make it a repository.** Delete the line `@NoRepositoryBean …` above the interface, and
   its import. That annotation told Spring Data to skip the interface; it was there because, until Lab 1,
   `ProductEntity` was not an entity. From now on Spring Data creates a bean for it.

2. **`TODO(lab-3.2)` Four derived queries.** Turn the first four placeholders into declarations:

   ```java
       Optional<ProductEntity> findByProductKey(String productKey);

       boolean existsByProductKey(String productKey);

       List<ProductEntity> findByBrandIgnoreCaseOrderByNameAsc(String brand);

       long countByCategoryKey(String categoryKey);
   ```

   Before you go on, write down the SQL you expect for the third one.

3. **`TODO(lab-3.3)` A page at a time.**

   ```java
       Page<ProductEntity> findByStatus(ProductStatus status, Pageable pageable);
   ```

   `Page` and `Pageable` are from `org.springframework.data.domain`; the imports are already there.

4. **`TODO(lab-3.4)` A projection.** Open `infrastructure/ProductSummaryView.java`: an interface with three
   getters, named like three properties of `ProductEntity`. Use it as a return type:

   ```java
       /** A derived query with a projection as its result: {@code select product_key, name, brand ...}. */
       List<ProductSummaryView> findSummariesByStatusOrderByNameAsc(ProductStatus status);
   ```

   `Summaries` between `find` and `By` is ignored by the parser; it is there for the reader.

   *The break falls here, 60 minutes into the session. The project compiles and the application starts; the
   three placeholders that are left are ordinary default methods.*

5. **`TODO(lab-3.5)` The search, in JPQL.** Replace the `search` placeholder:

   ```java
       @Query("""
               select p from ProductEntity p
               where (:status is null or p.status = :status)
                 and (:anyCategory = true or p.categoryKey in :categoryKeys)
                 and (:text is null or lower(p.name) like lower(concat('%', :text, '%')))
               """)
       Page<ProductEntity> search(@Param("status") ProductStatus status,
                                  @Param("anyCategory") boolean anyCategory,
                                  @Param("categoryKeys") Collection<String> categoryKeys,
                                  @Param("text") String text,
                                  Pageable pageable);
   ```

   Imports: `org.springframework.data.jpa.repository.Query` and
   `org.springframework.data.repository.query.Param`. The query names the entity and its fields
   (`ProductEntity`, `p.categoryKey`), not the table and its columns. Every filter is optional. There is no
   `order by` and no `limit`: both come from the `Pageable`.

   Leave the last two placeholders, `findBySku` and `existsBySku`, for Lab 5.

6. **Enable the test.** Delete `@Disabled("enable in Lab 3")` above the class `ProductJpaRepositoryTest`.

### Verify

Run `ProductJpaRepositoryTest`, from the IDE or with:

```
./mvnw test -pl shopcentral-app -am -Dtest=ProductJpaRepositoryTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.jpa.ProductJpaRepositoryTest
[INFO] BUILD SUCCESS
```

The output has the SQL of every method. Find these and compare the first with what you wrote down:

```
Hibernate: select pe1_0.id,pe1_0.created_at,… from products pe1_0 where upper(pe1_0.brand)=upper(?) order by pe1_0.name
Hibernate: select pe1_0.id from products pe1_0 where pe1_0.product_key=? limit ?
Hibernate: select count(pe1_0.id) from products pe1_0 where pe1_0.category_key=?
Hibernate: select pe1_0.id,pe1_0.created_at,… from products pe1_0 where pe1_0.status=? order by pe1_0.name limit ?
Hibernate: select count(*) from products pe1_0 where pe1_0.status=?
Hibernate: select pe1_0.product_key,pe1_0.name,pe1_0.brand from products pe1_0 where pe1_0.status=? order by pe1_0.name
Hibernate: select pe1_0.id,pe1_0.created_at,… from products pe1_0 where (? is null or pe1_0.status=?) and (?=true or pe1_0.category_key in (?)) and (? is null or lower(pe1_0.name) like lower(concat('%',?,'%')) escape '') order by pe1_0.id limit ?,?
```

In order: `IgnoreCase` and `OrderBy`; `existsBy`, which fetches one id and not a row; `countBy`; the page of
`findByStatus` and the count that makes it a `Page`; the projection, three columns instead of nine; and your
JPQL, translated, with the ordering and `limit ?,?` of the second page added by Spring Data.

You wrote no implementation, and the test called `count()`, `findAll(Sort)` and `findById` as well.

### Watch out

- **A placeholder left with its body** still compiles and still throws
  `UnsupportedOperationException: TODO(lab-3.…)` when called. The message names the step.
- **Names are parsed at start-up.** A method `findByBrandName` stops every test with
  `No property 'name' found for type 'String'`: the parser read "the `name` of `brand`". Property names are
  the Java field names, split at capital letters.
- **JPQL is not SQL.** `select p from products p where p.category_key …` fails at start-up: `products` and
  `category_key` are the table's names. The entity's are `ProductEntity` and `categoryKey`.
- **An empty collection in `in :categoryKeys`** is not valid SQL on every database. That is why the query has
  the `anyCategory` flag, and why its caller will pass a set with one dummy element when there is no category
  filter.
- A text block (`"""`) keeps the query readable. It needs Java 15 or newer; the course is on 17.
- These tests are `@JpaSliceTest`, the course's wrapper around `@DataJpaTest`: only entities, repositories and
  Flyway are started, each test runs in a transaction that is rolled back, and SQL is printed. They start in
  two seconds once the container is up.

### Challenge

Add a query of your own without `@Query`: the three most recently created published products of one brand,
newest first. The name needs `Top3`, two conditions and an ordering on a property of the embedded
`AuditStamp` (a nested property is written by joining the names: `AuditCreatedAt`). Add a test method to
`ProductJpaRepositoryTest` that calls it and read the SQL. Then decide whether the name is still readable, or
whether this one should have been a `@Query`.

### In the real world

Most repositories in a codebase are a handful of derived queries and one or two `@Query` methods, and that is
the right proportion. The failures are at the edges: a derived name grown to eighty characters, a `findAll()`
on a table that had a hundred rows in the demo and has ten million now, a `Page` whose count query is the
slowest statement in the system. Review a repository by reading the SQL it sends, which is what you just
did, not by reading its method names.

## Lab 4 · REST with JPA: the product API served from the database (20 min)

### Problem

Everything is in place and nothing uses it. `GET /api/products` still reads the map. The API must be served
from MySQL **without** changing what it answers: this morning's tests are the contract, and
`ProductController` and `ProductService` should not need to know that anything happened.

### Concept

The service depends on a port, the domain's `ProductRepository` interface. Until now a map implemented it;
now an adapter in `infrastructure` does, with the Spring Data repository, mapping entities to domain records
and back. Entities, `Page` and `Pageable` stop at the adapter. It loads and maps inside one transaction,
because `open-in-view` is off. Recap in
[Study notes §4 · REST with JPA](#4--rest-with-jpa-two-models-and-the-adapter-between-them).

### Steps

Open `infrastructure/JpaProductRepository.java`. It implements the domain's `ProductRepository`, holds your
`ProductJpaRepository` as `jpa`, and has two finished private methods at the bottom: `toDomain`, which builds
a `Product` record from an entity, and `syncVariants`. Read `toDomain` now. The other methods throw.

1. **`TODO(lab-4.1)` Retire the map.** Delete three classes and three files:

   ```
   shopcentral-app/src/main/java/com/shopcentral/catalog/product/infrastructure/InMemoryProductRepository.java
   shopcentral-app/src/main/java/com/shopcentral/catalog/product/infrastructure/InMemoryCategoryRepository.java
   shopcentral-app/src/main/java/com/shopcentral/catalog/store/infrastructure/InMemoryStoreRepository.java
   shopcentral-app/src/main/resources/seed/products.json
   shopcentral-app/src/main/resources/seed/categories.json
   shopcentral-app/src/main/resources/seed/stores.json
   ```

   Keep `seed/prices.json` and `seed/promotions.json`: prices are still in memory. The tests that need a
   catalogue without a database have their own copies in `src/test`.

2. **`TODO(lab-4.2)` Three adapters become beans.** In `catalog/store/infrastructure/JpaStoreRepository.java`
   and in `infrastructure/JpaCategoryRepository.java`, replace the TODO comment with `@Repository`
   (`org.springframework.stereotype.Repository`). Read one of them: it is the whole pattern in thirty lines.
   In `JpaProductRepository.java`, replace the TODO comment with two annotations:

   ```java
   @Repository
   @Transactional
   public class JpaProductRepository implements ProductRepository {
   ```

   `@Transactional` is `org.springframework.transaction.annotation.Transactional`, not the `jakarta` one.

3. **`TODO(lab-4.3)` One page, mapped.**

   ```java
       @Override
       @Transactional(readOnly = true)
       public PageResult<Product> find(ProductQuery query) {
           Set<String> keys = query.categoryKeys();
           Page<ProductEntity> page = jpa.search(query.status(), keys.isEmpty(), keys.isEmpty() ? Set.of("-") : keys,
                   query.text(), PageRequest.of(query.page(), query.size(), Sort.by("id")));
           List<Product> products = page.getContent().stream().map(JpaProductRepository::toDomain).toList();
           return PageResult.of(products, query.page(), query.size(), page.getTotalElements());
       }
   ```

   Imports: `java.util.Set`, and `Page`, `PageRequest`, `Sort` from `org.springframework.data.domain`. A
   `ProductQuery` of the domain goes in, a `PageResult` of the domain comes out. `Page` and `PageRequest`
   exist only between these braces.

4. **`TODO(lab-4.4)` The projection, mapped.**

   ```java
       @Override
       @Transactional(readOnly = true)
       public List<ProductSummary> findSummaries(ProductStatus status) {
           return jpa.findSummariesByStatusOrderByNameAsc(status).stream()
                   .map(view -> new ProductSummary(view.getProductKey(), view.getName(), view.getBrand()))
                   .toList();
       }
   ```

5. **`TODO(lab-4.5)` Three one-liners.** `findByKey`, `existsByKey` and `deleteByKey`:

   ```java
       @Override
       @Transactional(readOnly = true)
       public Optional<Product> findByKey(String key) {
           return jpa.findByProductKey(key).map(JpaProductRepository::toDomain);
       }
   ```

   ```java
       @Override
       @Transactional(readOnly = true)
       public boolean existsByKey(String key) {
           return jpa.existsByProductKey(key);
       }
   ```

   ```java
       @Override
       public void deleteByKey(String key) {
           jpa.findByProductKey(key).ifPresent(jpa::delete);
       }
   ```

   Leave `findBySku` and `existsBySku` as they are, for Lab 5.

6. **`TODO(lab-4.6)` Save: insert, or change what is there.**

   ```java
       @Override
       public void save(Product product) {
           ProductEntity entity = jpa.findByProductKey(product.key()).orElse(null);
           if (entity == null) {
               entity = new ProductEntity(product.key(), product.name(), product.description(), product.brand(),
                       product.categoryKey(), product.status());
           } else {
               entity.change(product.name(), product.description(), product.brand(), product.categoryKey(),
                       product.status());
           }
           syncVariants(entity, product.variants());
           jpa.save(entity);
       }
   ```

7. **Enable the tests.** Search the test sources for `enable in Lab 4` and delete the three lines: above the
   class `ProductApiFromDatabaseTest`, and above one test each in `ContainerTest` and `BeanLifecycleTest`,
   which name the beans that now implement the ports.

### Verify

```
./mvnw clean verify
```

```
[INFO] Tests run: 132, Failures: 0, Errors: 0, Skipped: 15
[INFO] BUILD SUCCESS
```

Every test of this morning's session that ran before still runs, now against MySQL, with no assertion
changed. Start the application with the SQL in the log:

```
java -jar shopcentral-app/target/shopcentral.jar --logging.level.org.hibernate.SQL=debug --logging.level.org.hibernate.orm.jdbc.bind=trace
```

Send the request "Create: 201 and a Location header" from `http/products.http`:

```
POST http://localhost:8080/api/products
Content-Type: application/json

{"key": "desk-lamp", "name": "Desk Lamp", "description": "A dimmable LED desk lamp.", "brand": "Hearth", "categoryKey": "home", "status": "DRAFT"}
```

```
HTTP/1.1 201
Location: /api/products/desk-lamp

{"key":"desk-lamp","name":"Desk Lamp","description":"A dimmable LED desk lamp.","brand":"Hearth","categoryKey":"home","status":"DRAFT","variants":[]}
```

In the application's log, among the lines of that request:

```
org.hibernate.SQL           : insert into products (created_at,updated_at,brand,category_key,description,name,product_key,status) values (?,?,?,?,?,?,?,?)
org.hibernate.orm.jdbc.bind : binding parameter (1:TIMESTAMP_UTC) <- [2026-11-27T04:42:31.990871Z]
org.hibernate.orm.jdbc.bind : binding parameter (3:VARCHAR) <- [Hearth]
org.hibernate.orm.jdbc.bind : binding parameter (7:VARCHAR) <- [desk-lamp]
org.hibernate.orm.jdbc.bind : binding parameter (8:ENUM) <- [DRAFT]
```

And in the database:

```
docker compose exec mysql mysql -ushopcentral -pshopcentral catalog -e "select id, product_key, status, created_at from products where product_key = 'desk-lamp'"
```

```
id	product_key	status	created_at
11	desk-lamp	DRAFT	2026-11-27 04:42:31.990871
```

The time is UTC, whatever your clock says (this output was recorded at 10:12 Indian time). Now the two requests that need a database to be worth having:

```
GET http://localhost:8080/api/products/summaries?status=DRAFT
```

```
[{"key":"desk-lamp","name":"Desk Lamp","brand":"Hearth"},{"key":"rain-jacket","name":"Rain Jacket","brand":"Northfield"}]
```

with, in the log, `select pe1_0.product_key,pe1_0.name,pe1_0.brand from products pe1_0 where pe1_0.status=? order by pe1_0.name`;
and

```
GET http://localhost:8080/api/products?q=jacket
```

which answers with `denim-jacket` and `rain-jacket` and `"totalItems":2`.

**Stop the application, start it again**, and send `GET http://localhost:8080/api/products/desk-lamp`: 200.
It survived. Leave the lamp where it is; Lab 5 uses it.

**One thing is missing, and it is planned.** Look at the answers: every product has `"variants": []`. The
`variants` table is full, but `ProductEntity.variants` is still `@Transient`, so JPA neither reads nor writes
it. Until the end of Lab 5, an order cannot find a SKU and the supplier feed cannot save variants. The 15
skipped tests are the seven of Lab 5's own test class and eight that need variants.

### Watch out

- **`expected single matching bean but found 2: inMemoryProductRepository,jpaProductRepository`:** a class of
  step 1 was not deleted. If the source is gone and the message stays, an old class file is: run
  `./mvnw clean verify`, or rebuild the project in the IDE.
- **`No qualifying bean of type '…StoreRepository'`:** `@Repository` is missing on one of the three adapters.
- **Every write fails with `TODO(lab-4.6)` or reads with `TODO(lab-4.3)`:** a method of the adapter still has
  its placeholder body.
- **`DELETE /api/products/silk-scarf` answers 500** in this state, and the log says
  `Cannot delete or update a parent row: a foreign key constraint fails (`catalog`.`variants`, CONSTRAINT `fk_variants_product` …)`.
  The scarf has variants that JPA does not know about, and the database protects them. Deleting the lamp
  works: it has none. Lab 5 fixes this, and it is a preview of why the constraint is the rule and the
  application's check a courtesy.
- **Without `@Transactional` on the adapter** nothing fails today. It will in fifteen minutes, when `toDomain`
  reads a lazy collection after the repository call has returned.
- `jpa.save(entity)` is needed for a new product and does nothing for one that was found: that one is managed,
  and the `UPDATE` is sent at commit because the object changed.

### Challenge

Send the request "Replace it: 200" from `http/products.http` (a `PUT` of `desk-lamp`) **twice** and compare
the SQL of the two requests in the log. The first ends with `update products set …`. What does the second end
with, and which sentence of the study notes explains it? What would the second request have sent if `save`
built a new `ProductEntity` every time?

### In the real world

This is the lab's real subject: the persistence technology changed and the blast radius was one package. In
many codebases the entity is the domain object, the response body and the request body at once, and that is
workable for a while in a small service. The cost arrives with the first lazy relationship that Jackson
walks, the first column that must not be in the response, or the first client that sets a field it should
not. Wherever your team draws the line, draw it on purpose, and keep `Page`, `Pageable` and `@Entity` out of
controller signatures.

## Lab 5 · A first relationship: `@ManyToOne` and `@OneToMany` (15 min)

### Problem

A product is served with `"variants": []` while the `variants` table holds twenty rows, each with a
`product_id`. Orders cannot find a SKU. Deleting a seeded product fails on the foreign key. JPA has to be told
that the column is a relationship.

### Concept

One foreign key, `variants.product_id`, is seen from two sides in Java. The `@ManyToOne` on the variant is
the owning side: it has the `@JoinColumn`, and it is what Hibernate writes. The `@OneToMany` on the product
is its mirror and says so with `mappedBy`. Make the to-one side `LAZY` (its default is `EAGER`); the to-many
side is lazy already. Cascade and orphan removal make the variants live and die with their product. Recap in
[Study notes §5 · Relationships](#5--relationships-manytoone-and-onetomany).

### Steps

1. **`TODO(lab-5.1)` The variant is an entity.** In `infrastructure/VariantEntity.java`:

   ```java
   @Entity
   @Table(name = "variants")
   public class VariantEntity {

       @Id
       @GeneratedValue(strategy = GenerationType.IDENTITY)
       private Long id;
   ```

   and, further down, above the two string fields:

   ```java
       @Column(nullable = false, unique = true, updatable = false, length = 64)
       private String sku;

       @Column(nullable = false, length = 120)
       private String name;
   ```

2. **`TODO(lab-5.2)` Many variants, one product: the owning side.**

   ```java
       @ManyToOne(fetch = FetchType.LAZY, optional = false)
       @JoinColumn(name = "product_id", nullable = false, updatable = false)
       private ProductEntity product;
   ```

   All imports from `jakarta.persistence`.

3. **`TODO(lab-5.3)` One product, many variants: the mirror.** In `ProductEntity.java`, replace the TODO
   comment and `@Transient`:

   ```java
       @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
       @OrderBy("id")
       private List<VariantEntity> variants = new ArrayList<>();
   ```

   `"product"` is the name of the field you annotated in step 2. Remove the unused import of `Transient`, and
   look at `addVariant` a few lines below: it sets both sides.

4. **`TODO(lab-5.4)` Two queries through the relationship.** In `ProductJpaRepository.java`, replace the last
   two placeholders, and the `TODO(lab-5.4)` comment above them:

   ```java
       /** Through the relationship: from the variant with this SKU to its product. */
       @Query("select v.product from VariantEntity v where v.sku = :sku")
       Optional<ProductEntity> findBySku(@Param("sku") String sku);

       @Query("select count(v) > 0 from VariantEntity v where v.sku = :sku")
       boolean existsBySku(@Param("sku") String sku);
   ```

5. **`TODO(lab-5.5)` Use them in the adapter.** In `JpaProductRepository.java`:

   ```java
       @Override
       @Transactional(readOnly = true)
       public Optional<Product> findBySku(String sku) {
           return jpa.findBySku(sku).map(JpaProductRepository::toDomain);
       }
   ```

   ```java
       @Override
       @Transactional(readOnly = true)
       public boolean existsBySku(String sku) {
           return jpa.existsBySku(sku);
       }
   ```

   Nothing else changes in the adapter. `toDomain` and `syncVariants` have used `getVariants()` all along;
   the list was just never filled or saved.

6. **Enable the tests.** Search the test sources for `enable in Lab 5` and delete all nine lines: above the
   class `ProductVariantRelationshipTest`, three tests in `ProductApiFromDatabaseTest`, two in
   `ShopCentralApiTest`, and one each in `ContainerTest`, `ProductCrudTest` and `RequestIdTest`. If your IDE
   now marks `import org.junit.jupiter.api.Disabled;` as unused in those files, remove it.

### Verify

```
./mvnw verify
```

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.shopcentral.jpa.ProductVariantRelationshipTest
…
[INFO] Tests run: 132, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

Start the application with the `dev` profile, which logs the SQL:

```
java -jar shopcentral-app/target/shopcentral.jar --spring.profiles.active=dev
```

```
GET http://localhost:8080/api/products/cotton-kurta/variants
```

```
[{"sku":"KURTA-S","name":"Size S"},{"sku":"KURTA-M","name":"Size M"},{"sku":"KURTA-L","name":"Size L"}]
```

In the log, that one request sent **two** statements:

```
org.hibernate.SQL           : select pe1_0.id,pe1_0.created_at,… from products pe1_0 where pe1_0.product_key=?
org.hibernate.orm.jdbc.bind : binding parameter (1:VARCHAR) <- [cotton-kurta]
org.hibernate.SQL           : select v1_0.product_id,v1_0.id,v1_0.name,v1_0.sku from variants v1_0 where v1_0.product_id=? order by v1_0.id
org.hibernate.orm.jdbc.bind : binding parameter (1:BIGINT) <- [1]
```

The second is the lazy collection, loaded when `toDomain` first touched it, with the `order by` of your
`@OrderBy`. Now write through the relationship: the request "Add a variant to it: 201" of
`http/products.http`, for the lamp from Lab 4:

```
POST http://localhost:8080/api/products/desk-lamp/variants
Content-Type: application/json

{"sku": "DESK-LAMP-BLK", "name": "Black"}
```

```
HTTP/1.1 201
Location: /api/products/desk-lamp/variants

{"key":"desk-lamp","name":"Desk Lamp",…,"variants":[{"sku":"DESK-LAMP-BLK","name":"Black"}]}
```

If you did the Lab 4 Challenge, your lamp is called "Desk Lamp Pro" and is `PUBLISHED`; the rest is the same.

```
docker compose exec mysql mysql -ushopcentral -pshopcentral catalog -e "select p.product_key, v.id, v.product_id, v.sku, v.name from variants v join products p on p.id = v.product_id where p.product_key in ('desk-lamp', 'cotton-kurta')"
```

```
product_key	id	product_id	sku	name
cotton-kurta	1	1	KURTA-S	Size S
cotton-kurta	2	1	KURTA-M	Size M
cotton-kurta	3	1	KURTA-L	Size L
desk-lamp	24	11	DESK-LAMP-BLK	Black
```

(Your ids for the lamp may differ.) There is no repository for variants and nobody called `save` on one: the
cascade inserted it with its product. Finally the request "Delete it: 204":

```
DELETE http://localhost:8080/api/products/desk-lamp
```

```
docker compose exec mysql mysql -ushopcentral -pshopcentral catalog -e "select count(*) from variants where sku = 'DESK-LAMP-BLK'"
```

```
count(*)
0
```

The lamp took its variant with it. Leave the application running for the checkpoint.

### Watch out

- **`mappedBy` names a Java field.** `mappedBy = "product_id"` fails at start-up with
  `Collection '…ProductEntity.variants' is 'mappedBy' a property named 'product_id' which does not exist in the target entity`;
  the column name belongs in `@JoinColumn`, on the other side.
- **Without `mappedBy`** Hibernate takes the list for a second relationship with a join table, and `validate`
  stops the start with `Schema validation: missing table [products_variants]`.
- **`@Transient` left in place** beside `@OneToMany`: the mapping is ignored, the application starts, and
  the variants stay empty.
- **Only the owning side is written.** A variant put into `getVariants()` whose own `product` field is not
  set has no `product_id` to be saved with. `addVariant` sets both sides so that nobody has to remember.
- A SKU that already exists is refused with 409 by the service (`existsBySku`), and behind it by
  `uk_variants_sku` in the database.
- The `dev` profile also imports `feeds/northfield.json` at start-up, which adds the product `wool-jumper`
  and three variants to your database. That is why a list may show eleven products.

### Challenge

Remove `orphanRemoval = true` and run `ProductVariantRelationshipTest`. Which test fails, and what is in the
database for the variant that was taken out of the list: is it deleted, unlinked, or untouched? Why can it
not be unlinked in this schema? Put `orphanRemoval` back.

### In the real world

Whether to map the `@OneToMany` side at all is a real design decision. A product with a handful of variants
is a good case: they are always wanted together, and the product is the thing you save. A customer with ten
thousand orders is not: nobody wants that list in memory, and the right mapping is the `@ManyToOne` on the
order plus a paged query. A useful test is whether the children are meaningless without the parent and few
enough to load. If so, map the collection with cascade and orphan removal and give them no repository. If
not, map only the to-one side.

## Ship it

1. **The whole build from scratch**, with nothing skipped:

   ```
   ./mvnw clean verify                              (Windows: .\mvnw.cmd clean verify)
   ```

   ```
   [INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
   …
   [INFO] Tests run: 132, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

2. **No leftovers.** Search the project for `TODO(lab-`, for `@Disabled` and for `NoRepositoryBean`. Delete
   any `TODO(lab-…)` comment you left behind as you finished its step; after that none should be found. `application.yml` says `ddl-auto: validate`. `src/main/resources/seed/` holds only
   `prices.json` and `promotions.json`.

3. **The boundary.** Search `shopcentral-app/src/main/java` for `jakarta.persistence` and for
   `org.springframework.data`. Every hit is in a folder called `infrastructure`: nine files. Open
   `ProductService` and `ProductController` and confirm that neither imports an entity.

4. **The acceptance criteria.** Walk the eight of the [feature brief](#feature-brief) with your neighbour as
   reviewer. For criterion 3, show the history table; for criterion 4, restart in front of them.

5. **The register.** In `docs/handwritten-register.md`, line 17, "Keeping data: maps in the
   `InMemory*Repository` classes, `seed/*.json`", is retired today.

6. **Commit**, if you work in Git: one commit per lab is ideal. The migration files are part of the commit;
   from now on they are history.

## Wrap-up: what you can now do

- Say what JPA, Hibernate and Spring Data each are, and tell from a stack trace which one is speaking.
- Map a class to a MySQL table with `@Entity`, `@Table`, `@Id`, `@GeneratedValue`, `@Column`, `@Enumerated`
  and `@Embedded`, and explain why the id is `IDENTITY` and the enum `STRING`.
- Explain why an `UPDATE` was sent without a `save`, and why sometimes none is sent.
- Put a schema under Flyway: name a migration, read `flyway_schema_history`, and say what to do when a
  checksum does not match and when a migration failed half-way on MySQL.
- Write a Spring Data repository: derived queries, a JPQL `@Query` with optional filters, a paged query and a
  projection, and read the SQL each one sends.
- Keep entities out of the API with a port and an adapter, and place the transaction around load-and-map.
- Map a one-to-many relationship from both sides, name the owning side, and choose fetch type, cascade and
  orphan removal on purpose.
- Look into the database of a running system with `docker compose exec mysql mysql …`.

Three questions to take home: Which tables in your own system are still created by `ddl-auto`? Where does one
of your controllers return an entity? And for one `@OneToMany` you know: who is the owning side, and is the
collection small enough to deserve the mapping?

**The day's checkpoint, 13:45.** On every machine, before the questions:

| Check | Expected |
|---|---|
| `docker compose ps` | `sbmc-mysql-1 … (healthy)` |
| `./mvnw verify` (already run in Ship it) | `Tests run: 132, Failures: 0, Errors: 0, Skipped: 0` and `BUILD SUCCESS` |
| The application is running on port 8080 | started with `java -jar shopcentral-app/target/shopcentral.jar` |
| `GET http://localhost:8080/api/products/cotton-kurta/variants` | three variants: `KURTA-S`, `KURTA-M`, `KURTA-L` |
| `GET http://localhost:8080/api/products?q=jacket` | `"totalItems":2` |
| `docker compose exec mysql mysql -ushopcentral -pshopcentral catalog -e "select version, description, success from flyway_schema_history"` | two rows, `1 catalog schema 1` and `2 catalog seed 1` |

If a machine is not there, the fastest way to be ready for tomorrow is tomorrow's starter, which is today,
finished. Leave MySQL running or stop it with `docker compose down` (without `-v`: the data stays).

## Next session

**D3-S1 · Relationships and Actuator.** The data model is completed and the application reports on itself.
A product gets several categories with `@ManyToMany` and a `V3` migration, and cascade and orphan removal are
looked at more closely. Then you count the statements that `GET /api/products` sends for one page, in the SQL
log you learnt to read today, and bring the number down. The second half is Spring Boot Actuator: health,
info and metrics endpoints, exposed and configured, and a health indicator and an endpoint of your own. Its
starter is this session, finished.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `docker compose up`: `Bind for 127.0.0.1:3306 failed: port is already allocated`, or `address already in use` | Something else holds 3306, usually a local MySQL or another project's container. Stop it, or use another port for both sides: `MYSQL_PORT=13306 docker compose up -d --wait` and start the application with the same `MYSQL_PORT` (PowerShell: `$env:MYSQL_PORT=13306` first). The tests need nothing changed. |
| The application: `Communications link failure` | MySQL is not running or not yet healthy, or the application looks at another port than Compose published. `docker compose ps`; check `MYSQL_PORT` in **this** terminal. |
| The application: `Access denied for user 'shopcentral'@'%' to database 'catalog'` | The databases were never created: the script in `docker/mysql/` runs only when the data volume is empty, and only if the Docker engine can see the project folder. With Colima or Rancher Desktop that means a folder inside your home directory. Move the project there if needed, then `docker compose down -v` and `docker compose up -d --wait`. |
| `Found non-empty schema(s) `catalog` but no schema history table` | Tables that Flyway did not create, left by Lab 1's `create-drop` when the application was killed (the build stays green, because the tests use their own MySQL; only starting the application fails). Quickest fix: `docker compose exec mysql mysql -ushopcentral -pshopcentral catalog -e "drop table products, categories, stores"`, then start again. Or reset the local database, below. Do not follow the message's hint to set `baselineOnMigrate`: Flyway would then skip your migrations. |
| `Migration checksum mismatch for migration version 1` | A migration was edited after it was applied to this database. If the edit was a mistake, revert it. If the file was wrong and has only ever run on your machine, keep the edit and reset the local database. On a shared database: never edit, write the next version. |
| `Detected failed migration to version 2 (catalog seed)` | A migration failed half-way; MySQL kept the half. Fix the file (often a typo in `V1` that `V2` trips over) and reset the local database. |
| **Resetting the local database** | `docker compose down -v`, then `docker compose up -d --wait`, then start the application: Flyway applies everything from nothing. `-v` deletes the volume and with it every database of the course on your machine; today that costs nothing. |
| `Table 'catalog.products' doesn't exist` | A statement ran and nobody had created the table. In Lab 1: step 8, `ddl-auto: create-drop`, is missing. From Lab 2 on, no migration ran: either the Flyway dependencies are missing or the IDE has not reloaded the POM (Lab 2 step 1), or the file name has one underscore instead of two, or the file is not in `src/main/resources/db/migration`. The log line `Successfully applied 2 migrations` is the proof that it ran. |
| `Schema validation: missing table [products]` | The same causes, noticed by Hibernate at start-up because `ddl-auto` is `validate`. |
| `Schema validation: missing column [x] in table [products]` | The entity and the migration disagree on a column name. Compare `@Column(name = …)` with `V1`. If `V1` is wrong, fix it and reset the local database. |
| Tests: `Could not find a valid Docker environment` | The Docker engine is not running, or Testcontainers cannot find it. **Colima:** from the terminal the build finds Colima by itself (a Maven profile in `shopcentral-app/pom.xml` switches on when `~/.colima/default/docker.sock` exists). For tests run **from the IDE**, set two environment variables in the run configuration, or start the IDE from a terminal that has them: `DOCKER_HOST=unix://<your home>/.colima/default/docker.sock` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`. Colima with a profile name other than `default` needs the same two variables in the terminal too, with its own socket path. |
| Tests: the first run hangs on `Pulling docker image: mysql:8.4` | The image was not pulled before the course. `docker pull mysql:8.4` in a terminal shows the progress. |
| The build ends with `Surefire is going to kill self fork JVM. The exit has elapsed 30 seconds` | `ddl-auto` is still `create-drop` (Lab 1) while the whole build runs. Harmless; Lab 2 step 3 ends it. |
| `expected single matching bean but found 2: inMemory…,jpa…` | Lab 4 step 1 is incomplete, or an old class file is left: `./mvnw clean verify`. |
| `Not a managed type: class …ProductEntity` | `@NoRepositoryBean` was removed (Lab 3) but `ProductEntity` has no `@Entity` (Lab 1). |
| `UnsupportedOperationException: TODO(lab-x.y)` | A placeholder body is still there. The message is the step. |
| `LazyInitializationException: … no Session` | `@Transactional` is missing on `JpaProductRepository` (Lab 4 step 2), or is the `jakarta.transaction` one on a class Spring does not proxy that way. |
| A product is served with `"variants": []` after Lab 5 | `@Transient` is still on `ProductEntity.variants`, or `mappedBy` is missing. |
| PowerShell: Maven reports an unknown lifecycle phase such as `.failIfNoSpecifiedTests=false` | The `-D` argument was split at the dot. Put it in double quotes. |
| PowerShell: `curl` prints an object, or fails on `-H` | `curl` is an alias there. Use `curl.exe`, the `http/` files or Postman. |
| The IDE shows errors that the terminal build does not | Reload the Maven project after the POM change of Lab 2. The terminal build is the truth. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the session is in the `solution` folder on the `solution` branch, but parts of it only work once every lab is done. The next session starts from its own starter, so nothing is lost. |

<!-- /portal:hands-on-lab -->
