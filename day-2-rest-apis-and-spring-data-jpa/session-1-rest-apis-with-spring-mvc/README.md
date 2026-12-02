# D2-S1 · REST APIs with Spring MVC

**The catalogue gets a REST API with one error contract.** Day 2 · Session 1 · 120 minutes · about 100 minutes
of labs · runs: the ShopCentral application on port 8080, MySQL on port 3306

<!-- portal:study-notes -->

## 1 · Spring MVC under REST: the path of a request

Spring Boot's web starter gave us an embedded Tomcat and Spring MVC on Day 1, and the controllers have worked
since. This topic opens the box: what happens between the bytes arriving on the socket and your method being
called, and between your `return` and the bytes going back. Every later problem with a REST API (a 404 you did
not expect, a 415, a field that is `null`) is found faster when you know which station of this path produced it.

### A Spring MVC project in Spring Boot

Three things make a Spring Boot project a Spring MVC project:

| What | Where it comes from |
|---|---|
| The dependency `spring-boot-starter-webmvc` | Brings Spring MVC, an embedded Tomcat and JSON support (Jackson). |
| Auto-configuration | Registers one `DispatcherServlet` on `/`, the handler mappings, the handler adapters, the message converters and an error handler. You write none of it. |
| Your classes | Controllers found by component scanning, because they are annotated `@Controller` or `@RestController`. |

There is no `web.xml` and no WAR: `java -jar` starts Tomcat inside the application. The port is
`server.port` (8080 unless you set it).

### From the socket to your method and back

```
 client
   │  POST /api/supplier-feeds/northfield      Content-Type: application/json
   ▼
 Tomcat ──► servlet filters (for example one that sets a request id)
   ▼
 DispatcherServlet                 the one servlet; the "front controller"
   │ 1. asks the HandlerMappings:      which method handles POST /api/supplier-feeds/{supplier}?
   │ 2. asks a HandlerAdapter to call it. The adapter resolves each parameter:
   │       @PathVariable  ← from the URI
   │       @RequestParam  ← from the query string
   │       @RequestBody   ← an HttpMessageConverter reads the body (JSON → object)
   │ 3. your method runs and returns an object
   │ 4. the return value is handled:
   │       with @ResponseBody  → an HttpMessageConverter writes it (object → JSON)
   │       without             → it is taken as a view name or model, and a view is rendered
   │ 5. an exception anywhere   → the HandlerExceptionResolvers look for an @ExceptionHandler
   ▼
 response                           200, Content-Type: application/json
```

- **`DispatcherServlet`** is the only servlet. It does not know your controllers; it delegates every decision
  to a strategy object, which is why each of them can be replaced or configured.
- **Handler mapping.** `RequestMappingHandlerMapping` reads every `@RequestMapping` (and `@GetMapping`,
  `@PostMapping`, …) at start-up and builds a table from *method + path pattern + conditions* to *controller
  method*. A request that matches no entry falls through to the mapping for static resources, which is why
  an unknown API path is reported as "No static resource …" with status 404.
- **Handler adapter.** `RequestMappingHandlerAdapter` calls the method. For each parameter it finds an
  *argument resolver*; for the return value a *return value handler*.
- **Message converters.** An `HttpMessageConverter` turns a body into an object and an object into a body.
  Which one is used is decided by media type: the request's `Content-Type` when reading, the request's
  `Accept` when writing. With Jackson on the classpath, Boot registers a JSON converter that supports
  `application/json` and `application/*+json`.

Two status codes come straight from this station and never reach your code:

| Status | Meaning | Cause |
|---|---|---|
| `415 Unsupported Media Type` | No converter can **read** the body. | The request says `Content-Type: text/plain` (or says nothing) and the parameter is an object. |
| `406 Not Acceptable` | No converter can **write** the answer in a format the client accepts. | The request says `Accept: application/xml` and only JSON is available. |

### The annotations that turn a class into a controller

| Annotation | On | What it does |
|---|---|---|
| `@Controller` | class | A bean whose methods handle requests. A return value is a **view name** unless told otherwise. |
| `@ResponseBody` | method or class | The return value **is the body**: a message converter writes it. |
| `@RestController` | class | `@Controller` + `@ResponseBody` in one annotation. Every method answers with a body. |
| `@RequestMapping` | class or method | Maps requests by path, method, `consumes`, `produces`, headers, parameters. On the class it is a prefix for all methods. |
| `@GetMapping`, `@PostMapping`, `@PutMapping`, `@DeleteMapping`, `@PatchMapping` | method | `@RequestMapping` for one HTTP method. |
| `@PathVariable` | parameter | A segment of the path: `/api/stores/{key}`. |
| `@RequestParam` | parameter | A query (or form) parameter, with `required` and `defaultValue`. |
| `@RequestHeader` | parameter | One request header. |
| `@RequestBody` | parameter | The body, read by a message converter into the parameter's type. One per method. |
| `@ResponseStatus` | method or exception class | A fixed status for this method's answer, or for this exception. |
| `@Valid` | parameter | Validate the argument with Bean Validation before the method runs. |
| `@ExceptionHandler` | method | Handles an exception type thrown by handler methods. |
| `@RestControllerAdvice` | class | `@ControllerAdvice` + `@ResponseBody`: exception handlers shared by all controllers. |

`@RestController` is not magic, it is a *composed annotation*: its own declaration carries `@Controller` and
`@ResponseBody`, and Spring reads annotations through such compositions.

```java
@RestController
@RequestMapping("/api/coupons")
class CouponController {

    @GetMapping("/{code}")                                  // GET /api/coupons/SPRING10?currency=GBP
    Coupon one(@PathVariable String code, @RequestParam(defaultValue = "INR") String currency) { … }

    @PostMapping                                            // POST /api/coupons with a JSON body
    Coupon add(@RequestBody NewCoupon coupon) { … }
}
```

### What `@RequestBody` and `@ResponseBody` really do

Both are instructions to the same component (`RequestResponseBodyMethodProcessor`), in opposite directions:

- `@RequestBody NewCoupon coupon`: look at `Content-Type`, pick the first converter that can read that media
  type into a `NewCoupon`, and call it. A body that is missing or cannot be parsed is an
  `HttpMessageNotReadableException`, answered with 400. Your method is not called.
- `@ResponseBody` (or `@RestController`): look at `Accept`, pick the first converter that can write the
  returned object in an accepted media type, and call it. The converter also sets `Content-Type`.

A record or class needs nothing special to be read or written as JSON: Jackson matches JSON members to record
components (or to constructor parameters and getters) by name. A member that is absent in the JSON becomes
`null` (or `0`, `false` for primitives). That is not an error for the converter; saying that a member is
required is the job of validation (topic 4).

## 2 · Resource design: URIs, methods and status codes

Before the controller there are decisions that no framework makes for you. They are cheap to make on paper and
expensive to change once clients exist, because **every one of them is part of the contract**.

### What REST asks for

REST (Representational State Transfer) is an architectural style for networked applications, described by
Roy Fielding in 2000 from the way the web itself works. It is a set of constraints, not a protocol and not a
library:

| Constraint | In practice |
|---|---|
| Client–server | The client knows URIs and formats, not the server's classes or tables. Each side can change alone. |
| Stateless | Every request carries everything needed to understand it. The server keeps no conversation between requests, so any instance can answer and a failed request can be retried elsewhere. |
| Cacheable | Answers say whether they may be cached; safe requests can be answered from a cache. |
| Uniform interface | Things are **resources** identified by URIs; they are handled through **representations** (JSON here) with a small fixed set of methods; messages describe themselves with status codes and headers. |
| Layered system | A gateway, a load balancer or a cache can sit between client and server unnoticed. This is what Day 6 relies on. |
| Code on demand (optional) | The server may send code to run, as a web page sends JavaScript. APIs rarely use it. |

A "REST-based service" in everyday use means: resources with URIs, HTTP methods used with their defined
meaning, status codes that tell the truth, JSON representations, and no session state on the server.

### Naming resources

- A URI names a **thing**, with a noun. The verb is the HTTP method: `GET /api/products`, never
  `/api/getProducts` or `/api/products/delete/7`.
- Collections are plural: `/api/products`. One member is the collection plus its identifier:
  `/api/products/cotton-kurta`.
- Containment is a path: `/api/products/cotton-kurta/variants`. Keep it to one or two levels.
- Lower case, hyphens between words (`/api/supplier-feeds`), no file extensions, no trailing slash.
- **Filtering, sorting and paging select from a resource; they do not name another one.** They are query
  parameters: `/api/products?category=fashion&status=PUBLISHED&page=0&size=20`.
- An identifier in a URI must be stable. A key chosen for humans (`cotton-kurta`) reads well; a database id
  leaks how you store things.
- Something that is not a thing, such as "import this feed" or "price this basket", can still be modelled as
  a resource you `POST` to: a feed, a quote. The answer describes the outcome.

### The methods: safe and idempotent

| Method | Meaning | Safe | Idempotent | Typical success |
|---|---|---|---|---|
| `GET` | Read a representation | yes | yes | `200` |
| `HEAD` | Like `GET`, headers only | yes | yes | `200` |
| `POST` | Create a member in a collection, or process the body | no | **no** | `201` with `Location`, or `200` |
| `PUT` | Replace the resource at this URI with the body | no | yes | `200` or `204` |
| `PATCH` | Change part of the resource | no | not necessarily | `200` or `204` |
| `DELETE` | Remove the resource | no | yes | `204` |

- **Safe** means the request does not change the state of the server. Clients, caches, crawlers and
  monitoring may send safe requests whenever they like, so a `GET` must never change anything.
- **Idempotent** means sending the request several times leaves the server in the same state as sending it
  once. It says nothing about the *answers* being identical. A client (or a gateway, or a retry policy) that
  got no answer may repeat an idempotent request without asking anybody. This matters as soon as there is a
  network between two services: on Day 5 the retry policy relies on it.
- `POST` is neither. Two identical `POST`s to a collection may create two members. Where that must not
  happen, the server has to detect the repetition: by a key chosen by the client (the second attempt is a
  conflict) or by an idempotency key in a header.
- `PUT` replaces. The body is the whole new state; a member left out is not "unchanged". Partial change is
  what `PATCH` is for.

### Status codes that tell the truth

The status code is the first thing every client, proxy and monitoring tool reads. The class tells who has to
act: `2xx` nobody, `4xx` the client (repeating the same request will not help), `5xx` the server (repeating
it later might).

| Code | Say it when |
|---|---|
| `200 OK` | The request worked and the body is the answer. |
| `201 Created` | A resource was created. `Location` holds its URI; the body usually holds its representation. |
| `204 No Content` | It worked and there is nothing to say (a delete, a replace without an echo). |
| `400 Bad Request` | The request cannot be understood or is not valid: malformed JSON, a missing field, a wrong type. |
| `401 Unauthorized` | You did not say who you are (or it was not accepted). |
| `403 Forbidden` | We know who you are, and you may not. |
| `404 Not Found` | There is no resource at this URI. |
| `405 Method Not Allowed` | The resource exists but not for this method. The `Allow` header lists the ones it has. |
| `406 Not Acceptable` | The answer cannot be written in a format you accept. |
| `409 Conflict` | The request is fine, but it does not fit the current state: the key is taken, the version is stale. |
| `415 Unsupported Media Type` | The body is in a format that cannot be read. |
| `422 Unprocessable Content` | Some APIs use it for "well-formed but semantically invalid". Choose `400` or `422` once and keep to it. |
| `500 Internal Server Error` | Our fault, and not foreseen. |
| `503 Service Unavailable` | Our fault, temporary: try again later. |

Two anti-patterns to recognise: `200` with `{"success": false}` in the body (every tool between client and
server believes it worked), and `500` for a mistake of the client (it pages the wrong team).

### Collections are pages

A collection that can grow must never be answered whole: sooner or later one request loads a million rows.
Decide it on the first day, because changing an array into an object later breaks every client:

```json
{ "items": [ … ], "page": 0, "size": 20, "totalItems": 137, "totalPages": 7 }
```

Give `size` a default and a maximum. An envelope like this also leaves room for later additions (links to the
next page, facets) without another breaking change, which a bare JSON array never does.

## 3 · CRUD in a controller: ResponseEntity, Location, 204 and 404

### Three ways to choose the status

| Way | Use it when |
|---|---|
| Return the object | The answer is always `200` with a body. The simplest handler methods stay like this. |
| `@ResponseStatus(HttpStatus.CREATED)` on the method | The status is fixed and no header depends on the result. |
| Return `ResponseEntity<T>` | The status or a header is decided in the method: `201` with `Location`, `204` without a body. |

`ResponseEntity` is the whole response as an object: status, headers, body. Its builders read like the
protocol:

```java
return ResponseEntity.ok(coupon);                                  // 200 + body
return ResponseEntity.created(URI.create("/api/coupons/" + code))  // 201 + Location
                     .body(coupon);
return ResponseEntity.noContent().build();                         // 204, no body
return ResponseEntity.status(HttpStatus.ACCEPTED).build();         // anything else
```

The type parameter is the body's type; `ResponseEntity<Void>` says in the signature that there is none.

### The Location header

`201 Created` promises that something new exists; `Location` says where. A client that created a resource
must not have to build its URI from knowledge of your URI scheme: it follows the header. The value may be an
absolute URI or, as RFC 9110 allows, a reference relative to the request URI (`/api/coupons/SPRING10`).
A relative value survives a gateway or proxy in front of the service unchanged; an absolute one has to be
built from forwarded headers to be right.

### 404 without an if in the controller

There are two ways to answer `404` for a resource that does not exist:

```java
// In the controller: every method repeats the decision
return repository.findByCode(code)
        .map(ResponseEntity::ok)
        .orElse(ResponseEntity.notFound().build());

// In the service: say what is wrong, once
Coupon get(String code) {
    return repository.findByCode(code).orElseThrow(() -> new NotFoundException("Coupon", code));
}
```

The second keeps HTTP out of the service (it throws a plain exception of the domain) and keeps the decision
out of the controller. One class translates exceptions into responses for the whole API; that is topic 4.
The same pattern serves `409`: the service throws a `ConflictException` when the key is taken, and knows
nothing about status codes.

### Request and response types of their own

A controller that takes and returns the domain object ties the JSON to that class: rename a field for a
refactoring and you have changed the API. Small types at the edge cut that tie:

- A **request type** per operation (`NewCoupon`, `CouponChange`) holds exactly what the client may send. The
  create request has the key; the replace request does not, because there the key is in the URI. Fields the
  client must not set (an id, a creation date, a computed total) simply do not exist in it, which is also
  the defence against *mass assignment*.
- A **response type** holds what the client may see. It is built from the domain object in one place.

Records make these types three lines long. They live beside the controller, because they are HTTP's view of
the domain, not the domain.

### PUT and DELETE, decided

Two questions every API answers, one way or the other:

- **`PUT` on a URI where nothing exists:** create it (then answer `201`) or refuse (`404`)? Both are
  legitimate. Creating fits when the client chooses identifiers anyway; refusing keeps "create" in one place,
  where its rules are checked.
- **The second `DELETE`:** `204` again or `404`? The resource is gone either way, so both keep `DELETE`
  idempotent. `404` reports what this call found; `204` is friendlier to a client that retries blindly.

Whichever you choose, write it down and test it, so that it stays chosen.

## 4 · Validation and one error contract with ProblemDetail

### Bean Validation: say it on the type

Checking a request field by field with `if` statements works, but the rules end up scattered over services
and every one reports its failure differently. Jakarta Bean Validation moves the rules to where the data is
declared:

```java
record NewCoupon(
        @NotBlank @Size(max = 20) @Pattern(regexp = "[A-Z0-9]+", message = "must be capitals and digits") String code,
        @Min(1) @Max(90) int percent,
        @NotNull @FutureOrPresent LocalDate validFrom,
        @NotEmpty List<@Valid Limit> limits) {

    record Limit(@NotBlank String currencyCode, @PositiveOrZero long minimumCentAmount) { }
}
```

| Constraint | Passes when |
|---|---|
| `@NotNull` | the value is not `null` |
| `@NotEmpty` | a string, collection, map or array is not `null` and not empty |
| `@NotBlank` | a string has at least one character that is not white space |
| `@Size(min, max)` | the length or size is in the range (`null` passes) |
| `@Min`, `@Max`, `@Positive`, `@PositiveOrZero` | the number is in the range |
| `@Pattern(regexp)` | the whole string matches (`null` passes) |
| `@Email` | the string looks like an email address (`null` passes) |
| `@Past`, `@Future`, `@FutureOrPresent` | the date or time is where it should be |
| `@Valid` | not a constraint: *go inside* this object or these elements and validate them too |

Most constraints accept `null`: combine them with `@NotNull` or `@NotBlank` when the value is required.
`message` replaces the default text.

**Nothing is validated until somebody asks.** In Spring MVC you ask with `@Valid` in front of the
`@RequestBody` parameter. For nested objects you ask again at each level: `List<@Valid Limit>`. The
annotations alone, without `@Valid` at the entry, do nothing; that is the most common validation mistake.

Two different exceptions report a failure, depending on where the constraint sits:

| Where | Exception | Status |
|---|---|---|
| `@Valid` on a `@RequestBody` object | `MethodArgumentNotValidException` | 400 |
| A constraint directly on a parameter (`@RequestParam @Min(1) int size`) | `HandlerMethodValidationException` | 400 |

In both cases your method is not called.

### Problem details: RFC 9457

Every API has to say what went wrong, and for years every API invented its own JSON for it. RFC 9457,
"Problem Details for HTTP APIs" (it replaces RFC 7807), defines one, with the media type
`application/problem+json`:

| Member | Meaning |
|---|---|
| `type` | A URI that identifies the **kind** of problem. This is what client code compares. `about:blank` (or absent) means "nothing more specific than the status". |
| `title` | The kind of problem in a few words, the same for every occurrence. |
| `status` | The HTTP status, repeated for those who only see the body. |
| `detail` | What went wrong **this time**, written for a human. Never parse it. |
| `instance` | A URI for this occurrence; often the path that was requested. |
| *extension members* | Anything else the client can use: the list of invalid fields, a request id. |

```json
{
  "type": "https://api.example.com/problems/validation",
  "title": "Validation failed",
  "status": 400,
  "detail": "2 fields are not valid",
  "instance": "/api/coupons",
  "errors": [ {"field": "code", "message": "must be capitals and digits"} ]
}
```

Spring Framework has the class `ProblemDetail` for this document (`setProperty` adds an extension member) and
writes it as `application/problem+json`.

### One place for errors: @RestControllerAdvice

An `@ExceptionHandler` method in a controller handles exceptions of that controller. Put the same methods in
a class annotated `@RestControllerAdvice` and they serve every controller:

```java
@RestControllerAdvice
class Problems {

    @ExceptionHandler(CouponExpiredException.class)
    ProblemDetail expired(CouponExpiredException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        problem.setType(URI.create("https://api.example.com/problems/coupon-expired"));
        return problem;
    }
}
```

When an exception leaves a handler method, `DispatcherServlet` asks its exception resolvers; the one that
matters here looks for the `@ExceptionHandler` whose exception type is the closest match, first in the
controller, then in the advice classes. The services stay free of HTTP: they throw, and one class decides
what that means on the wire.

### Spring MVC's own errors, and one door for all of them

Your exceptions are only half of the errors. The other half is raised by Spring MVC before your code runs:
no handler for the path, method not allowed, unreadable body, wrong media type, missing parameter, failed
validation. If nothing is done about them, a client meets **several error formats from one API**: yours for
your exceptions, Spring Boot's default error JSON (`timestamp`, `status`, `error`, `path`) for the rest.

Spring provides a base class for exactly this, `ResponseEntityExceptionHandler`. It has one
`@ExceptionHandler` method that covers all of Spring MVC's exceptions, turns each into a `ProblemDetail`
with the right status, and offers a `protected` method per exception to override
(`handleMethodArgumentNotValid`, `handleHttpMessageNotReadable`, …). All of them end in one method,
`handleExceptionInternal`. An advice class that extends the base class and overrides that method has **one
door through which every error response leaves**, which is where a contract can be enforced: every problem
gets a `type`, an `instance`, a request id.

(The property `spring.mvc.problemdetails.enabled=true` makes Spring Boot register a bare subclass of the
same base class. It turns Spring MVC's errors into problem documents, but gives you no place to complete
them, and it steps back as soon as you define a subclass of your own.)

### What an error must not say

An error response is read by strangers. For `4xx` say precisely what the client must change. For `5xx` say
nothing about the inside: no exception class, no SQL, no host name, no stack trace. Log the full exception
on the server, answer with a fixed sentence, and include an identifier (a request id) that connects the two,
so that a caller can quote it and you can find the log line. Parser messages from malformed JSON belong in
the same category: they describe your libraries, not the caller's mistake.

## 5 · Testing an API by hand: Postman and .http files

Automated tests prove the API on every build. A hand-driven client is still needed beside them: to explore
while designing, to show a colleague, to reproduce a bug report. The two common kinds:

| | Postman | `.http` files |
|---|---|---|
| What it is | A desktop application | Plain text files, run by the IDE (IntelliJ IDEA's HTTP Client, the REST Client extension of VS Code) |
| A request | An entry in a **collection**, edited in a form | A few lines of text: method, URL, headers, blank line, body |
| Variables | `{{baseUrl}}`; defined on the collection or in an **environment** | `{{host}}`; defined in the file with `@host = …` or in an environment file |
| Checks | JavaScript in the *Scripts* tab: `pm.test(…)` | IntelliJ IDEA: response handler scripts; REST Client: none |
| Run everything | The **collection runner**; from a terminal or a pipeline with Newman | IntelliJ IDEA: *Run all requests in file* |
| In version control | Export the collection as a JSON file | The files are the source |

### Collections, variables and environments

A collection is a tree of folders and requests. Nothing in a request should be typed twice: the server
address is a variable, `{{baseUrl}}/api/products`. Postman looks a variable up in several scopes and the
narrowest wins: an **environment** (a named set of values such as "local" or "test" that you switch with one
click) overrides a **collection variable**, which is the default that travels with the collection. Values
that one request produces and a later one needs (an order number) are stored from a script with
`pm.collectionVariables.set(…)`.

### Tests in a request

A test script runs after the response arrives. It turns "I looked at it and it seemed right" into a check
that anyone can repeat:

```javascript
pm.test('status is 201', () => pm.response.to.have.status(201));
pm.test('the coupon comes back', () => pm.expect(pm.response.json().code).to.eql('SPRING10'));
pm.test('says where it is', () => pm.expect(pm.response.headers.get('Location')).to.include('/api/coupons/'));
```

A folder whose requests create what they need, check it and delete it again can be run any number of times
in order. That is the property to aim for: a collection that only works once, or only on its author's
machine, stops being used.

### The same request as text

```http
@host = http://localhost:8080

### Create a coupon
POST {{host}}/api/coupons
Content-Type: application/json

{"code": "SPRING10", "percent": 10}

### Read it
GET {{host}}/api/coupons/SPRING10
```

`###` separates requests and names them. The blank line between headers and body is required, as in HTTP
itself. Because the file is text it is reviewed in a pull request beside the controller it calls, and it
cannot drift far from the code without somebody noticing.

### What these tools are not

They are clients driven by a person. They do not replace the tests that run on every build, and a request
that only exists in one person's Postman is documentation nobody else has. Keep the collection and the
request files in the repository, and let a test check that every request in them still has a route.

## Interview questions

1. **What does `DispatcherServlet` do?** It is the front controller: the one servlet that receives every
   request and delegates. It asks the handler mappings for the handler, a handler adapter to call it, and the
   exception resolvers when something fails.
2. **`@Controller` or `@RestController`?** `@RestController` is `@Controller` plus `@ResponseBody`. With
   `@Controller` alone a return value is a view name; with `@ResponseBody` it is written to the body by a
   message converter.
3. **How does Spring turn JSON into a method parameter?** `@RequestBody` makes Spring MVC choose an
   `HttpMessageConverter` by the request's `Content-Type`; the Jackson converter reads the JSON into the
   parameter's type. No converter for the media type: 415. A body that cannot be parsed: 400.
4. **`@PathVariable` or `@RequestParam`?** A path variable identifies the resource (`/products/{key}`); a
   request parameter selects or tunes (`?page=1&status=DRAFT`) and can be optional with a default.
5. **What is the difference between safe and idempotent?** Safe: the request changes nothing (`GET`,
   `HEAD`). Idempotent: repeating it leaves the same state as doing it once (`GET`, `PUT`, `DELETE`). `POST`
   is neither.
6. **Why does idempotency matter in microservices?** Because calls fail without an answer. An idempotent
   request can be retried blindly by a client, a gateway or a retry policy; a `POST` needs an idempotency key
   or a conflict check to be safe to repeat.
7. **`PUT` or `PATCH`?** `PUT` replaces the whole resource with the body. `PATCH` changes part of it and is
   not necessarily idempotent.
8. **What do you return from a successful `POST` that creates?** `201 Created`, a `Location` header with the
   URI of the new resource, usually its representation as the body.
9. **`400`, `404`, `409`: when?** `400`: the request itself is wrong (malformed, invalid). `404`: no resource
   at this URI. `409`: a valid request that conflicts with the current state, such as a key that is taken.
10. **When do you use `ResponseEntity`?** When the status or a header is decided at run time: `201` with
    `Location`, `204`, conditional answers. For a plain `200` with a body, return the object.
11. **Why not return entities or domain objects from a controller?** The JSON would follow every internal
    change, and fields that must not be exposed or set would be. Request and response types decouple the
    contract from the model.
12. **How do you validate a request body?** Constraints (`@NotBlank`, `@Size`, …) on the request type and
    `@Valid` on the `@RequestBody` parameter; `@Valid` again on nested objects. A failure is a
    `MethodArgumentNotValidException` before the method runs.
13. **What is `ProblemDetail`?** Spring's representation of an RFC 9457 problem document: `type`, `title`,
    `status`, `detail`, `instance` and extension members, served as `application/problem+json`.
14. **How do you handle exceptions for all controllers in one place?** A class annotated
    `@RestControllerAdvice` with `@ExceptionHandler` methods; extending `ResponseEntityExceptionHandler`
    brings Spring MVC's own exceptions into the same class.
15. **What should a 500 response contain?** A fixed message and a correlation id. The exception goes to the
    log, never to the client.
16. **What is the difference between a Postman environment and a collection variable?** A collection
    variable travels with the collection as a default; an environment is a switchable set of values (local,
    test) that overrides it.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

At the end of this session ShopCentral has a product resource that a client team could build against:

- `GET /api/products` answers a page; `POST`, `PUT` and `DELETE` create, replace and remove products, with
  `201` and `Location`, `200`, `204`, `404` and `409` where they belong.
- `POST /api/supplier-feeds/{supplier}` takes a supplier's feed as JSON.
- Every request body is validated, and every error, ours or Spring MVC's, is the same
  `application/problem+json` document.
- A Postman collection and `.http` files exercise all of it, and a test keeps them in step with the routes.

Everything is still held in memory; the database arrives in the next session and the API does not change.

**The break.** Session 1 runs 09:10 to 11:25 with the break from 10:10 to 10:25, after the first 60 minutes.
That is inside Lab 3: stop after its step 1 or 2, leave everything as it is, and continue with the next step
afterwards.

## Feature brief

**For** the storefront and back-office teams, who today can only read the catalogue.
**We want** to manage products over HTTP, and to be told precisely what is wrong when a request is refused.

Acceptance criteria:

1. `POST /api/supplier-feeds/northfield` with a JSON array answers `200` with a report; an item with an
   unknown category is listed under `rejected`, not answered with an error status.
2. `GET /api/products` answers `items`, `page`, `size`, `totalItems`, `totalPages`; `page`, `size`,
   `category` and `status` are query parameters; `size` is 20 by default.
3. `POST /api/products` answers `201` with `Location: /api/products/{key}` and the product; the same request
   again answers `409`.
4. `PUT /api/products/{key}` answers `200` with the replaced product and keeps its variants; for an unknown
   key it answers `404`.
5. `DELETE /api/products/{key}` answers `204` without a body; again, `404`.
6. A body that breaks a constraint answers `400` with one entry per field under `errors`.
7. Every error has `type`, `title`, `status`, `detail`, `instance` and `requestId`, as
   `application/problem+json`: validation, not found, conflict, unknown route, wrong method, wrong media
   type, malformed JSON.
8. An unexpected failure answers `500` without any internal detail.
9. `./mvnw verify` is green with no test skipped.

## Before the session

You need what the set-up guide installed: a JDK 17 or newer, a running Docker engine, an IDE, and Postman or
an IDE that opens `.http` files.

1. **Copy the starter** to a working folder of your own (so that `git pull` never conflicts with your work)
   and open the copy in your IDE. The project is a Maven build with two modules, `shopcentral-starter` and
   `shopcentral-app`.

   Keep the copy **inside your home folder**. Docker engines that run in a virtual machine (Colima, Rancher
   Desktop, Docker Desktop) share your home folder with it, and MySQL's set-up script is read from the
   project folder.

2. **Start MySQL**, from the project folder:

   ```bash
   docker compose up -d --wait
   ```

   It ends with `Container sbmc-mysql-1  Healthy`.

3. **Build once.** The first build downloads nothing new if you did Day 1.

   macOS and Linux:

   ```bash
   ./mvnw verify
   ```

   Windows:

   ```powershell
   .\mvnw.cmd verify
   ```

   Expected, near the end (30 tests are skipped: they are today's, and each lab switches some on):

   ```
   [INFO] Tests run: 99, Failures: 0, Errors: 0, Skipped: 30
   [INFO] ShopCentral starter ................................ SUCCESS
   [INFO] ShopCentral application ............................ SUCCESS
   [INFO] BUILD SUCCESS
   ```

4. **Run the application:**

   ```bash
   java -jar shopcentral-app/target/shopcentral.jar
   ```

   The log ends with `Tomcat started on port 8080 (http)` and `Started ShopCentralApplication in … seconds`.
   Check it from a second terminal (or open the URL in a browser):

   ```bash
   curl http://localhost:8080/api/system/database
   ```

   ```json
   {"product":"MySQL","version":"8.4.13","database":"catalog","visibleDatabases":["catalog","inventory","notification","orders","pricing"]}
   ```

**Other ports.** If 3306 or 8080 is taken on your machine, set these variables in every terminal you use
today, before the commands above:

| | macOS, Linux | Windows PowerShell |
|---|---|---|
| MySQL on 13306 | `export MYSQL_PORT=13306` | `$env:MYSQL_PORT=13306` |
| The application on 18080 | `export SERVER_PORT=18080` | `$env:SERVER_PORT=18080` |

Compose and the application both read `MYSQL_PORT`; the application reads `SERVER_PORT`. Then use your port
wherever the guide says 8080, set `@host` at the top of the `.http` files, and `baseUrl` in Postman (Lab 5).

**How you work today.**

- **Restart after a change.** Stop the application with Ctrl+C, then build and start it again:

  ```bash
  ./mvnw -q -DskipTests package
  java -jar shopcentral-app/target/shopcentral.jar
  ```

  (Windows: `.\mvnw.cmd -q -DskipTests package`.) Or run the class `ShopCentralApplication` from your IDE
  and use its restart button. Everything is in memory, so a restart also resets the catalogue.

- **Run one test class.** From the IDE with the green arrow beside the class, or from the terminal:

  ```bash
  ./mvnw -pl shopcentral-app -am test -Dtest=MvcMachineryTest -Dsurefire.failIfNoSpecifiedTests=false
  ```

  In PowerShell put each `-D` argument in quotes:
  `.\mvnw.cmd -pl shopcentral-app -am test "-Dtest=MvcMachineryTest" "-Dsurefire.failIfNoSpecifiedTests=false"`.
  The tests start their own MySQL in a container; the first test of a run takes about 15 seconds.

- **Send requests** with whatever you prefer. The guide prints `curl` commands for macOS and Linux and names
  the request in `http/` and in the Postman collection that does the same. On Windows use those: quoting
  JSON for `curl` in PowerShell is not worth the trouble.

- **`TODO(lab-x.y)`** in the code marks step *y* of Lab *x*.

## Lab 1 · Spring MVC under REST: `DispatcherServlet`, handler mapping, message converters, `@RestController`, `@RequestBody`, `@ResponseBody` (15 min)

### Problem

The controllers have answered since Day 1, and nobody has looked at how. A supplier now wants to send its
feed over HTTP instead of dropping a file: the first route of ShopCentral that takes a JSON body. To write it
with confidence, and to know where to look when a request does not arrive, you need to see the machinery work.

### Concept

One `DispatcherServlet` receives every request. A handler mapping finds the method, a handler adapter calls
it, and message converters read `@RequestBody` parameters and write `@ResponseBody` return values, chosen by
`Content-Type` and `Accept`. `@RestController` is `@Controller` plus `@ResponseBody`.
[Study notes §1 · Spring MVC under REST](#1--spring-mvc-under-rest-the-path-of-a-request)

### Steps

1. **Watch one request pass.** Stop the application and start it with Spring MVC's logging at `DEBUG`:

   ```bash
   java -jar shopcentral-app/target/shopcentral.jar --logging.level.org.springframework.web=DEBUG
   ```

   Send `GET http://localhost:8080/api/stores/in` (the request "One store" in `http/catalog.http`). The log
   shows the stations, one line each (timestamps and thread names left out here):

   ```
   o.s.web.servlet.DispatcherServlet        : GET "/api/stores/in", parameters={}
   s.w.s.m.m.a.RequestMappingHandlerMapping : Mapped to com.shopcentral.catalog.store.api.StoreController#get(String)
   m.m.a.RequestResponseBodyMethodProcessor : Using 'application/json', given [*/*] and supported [application/json, application/*+json]
   m.m.a.RequestResponseBodyMethodProcessor : Writing [Store[key=in, name=ShopCentral India, countryCode=IN, currencyCode=INR]]
   o.s.web.servlet.DispatcherServlet        : Completed 200 OK
   ```

   Read them against the diagram in the study notes: the servlet, the mapping, the choice of a media type,
   the converter writing the record. Keep starting the application with this argument for the rest of the lab.

2. **Write the feed controller, with `@Controller`.** Open
   `shopcentral-app/src/main/java/com/shopcentral/catalog/feed/api/SupplierFeedController.java`. Annotate
   the class and add the handler method:

   ```java
   @Controller
   public class SupplierFeedController {

       private final SupplierFeedImporter importer;

       public SupplierFeedController(SupplierFeedImporter importer) {
           this.importer = importer;
       }

       @PostMapping("/api/supplier-feeds/{supplier}")
       public FeedReport importFeed(@PathVariable String supplier, @RequestBody List<SupplierFeedItem> items) {
           return importer.importFeed(supplier, items);
       }
   }
   ```

   Imports: `java.util.List`, `FeedReport` and `SupplierFeedItem` from
   `com.shopcentral.catalog.feed.domain`, `org.springframework.stereotype.Controller`, and `PathVariable`,
   `PostMapping`, `RequestBody` from `org.springframework.web.bind.annotation`.

   Restart and send the first request of `http/supplier-feed.http` ("Import a feed" in the Postman folder
   *Supplier feed*). The answer is a surprise:

   ```
   HTTP/1.1 404
   {"detail":"No static resource api/supplier-feeds/api/supplier-feeds/northfield.","status":404,"title":"Not Found"}
   ```

   Now read the log. The request was mapped, the body was read, **the import ran**, and only then did it go
   wrong:

   ```
   RequestMappingHandlerMapping : Mapped to com.shopcentral.catalog.feed.api.SupplierFeedController#importFeed(String, List)
   RequestResponseBodyMethodProcessor : Read "application/json;charset=UTF-8" to [[SupplierFeedItem[productKey=linen-shirt, name=Linen Shirt, …
   SupplierFeedImporter           : Supplier feed from northfield: 4 received, 1 created, 2 updated, 0 unchanged, 1 rejected
   InternalResourceView  : Forwarding to [api/supplier-feeds/northfield]
   ResourceHttpRequestHandler     : Resource not found for path [api/supplier-feeds/api/supplier-feeds/northfield]
   ```

   Without `@ResponseBody` the return value is not a body. Spring MVC put the report into a model, derived a
   view name from the path and forwarded to it. There is no such view.

   Add `@ResponseBody` (same package as `RequestBody`) under `@PostMapping`:

   ```java
       @PostMapping("/api/supplier-feeds/{supplier}")
       @ResponseBody
       public FeedReport importFeed(@PathVariable String supplier, @RequestBody List<SupplierFeedItem> items) {
   ```

   Restart, send the request again:

   ```
   HTTP/1.1 200
   Content-Type: application/json

   {"supplier":"northfield","received":4,"created":1,"updated":2,"unchanged":0,"rejected":["Item 4: category 'garden' does not exist"]}
   ```

   and the log now ends with the converter:

   ```
   RequestResponseBodyMethodProcessor : Using 'application/json', given [*/*] and supported [application/json, application/*+json]
   RequestResponseBodyMethodProcessor : Writing [FeedReport[supplier=northfield, received=4, created=1, updated=2, unchanged=0, rejected=[Item 4: cat (truncated)...]
   ```

3. **Collapse the two annotations.** Replace `@Controller` by `@RestController`, delete `@ResponseBody` from
   the method, and fix the imports (`org.springframework.web.bind.annotation.RestController`; the imports of
   `Controller` and `ResponseBody` go). Delete the three `TODO(lab-1.…)` comments. Restart and send the
   request once more: the same `200`.

### Verify

Open `shopcentral-app/src/test/java/com/shopcentral/rest/MvcMachineryTest.java`, delete the line
`@Disabled("enable in Lab 1")` (and its import) and run the class:

```bash
./mvnw -pl shopcentral-app -am test -Dtest=MvcMachineryTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … s -- in com.shopcentral.rest.MvcMachineryTest
[INFO] BUILD SUCCESS
```

Read the five tests: each asserts one sentence of the study notes (one servlet; the mapping's table; what
`@RestController` is made of; the converter in both directions; 415 and 406).

Then cause the two statuses that come from the converters yourself:

```bash
curl -i -X POST http://localhost:8080/api/supplier-feeds/northfield -H 'Content-Type: text/plain' -d 'sku;name'
curl -i http://localhost:8080/api/stores -H 'Accept: application/xml'
```

```
HTTP/1.1 415
{"detail":"Content-Type 'text/plain;charset=UTF-8' is not supported.","status":415,"title":"Unsupported Media Type"}

HTTP/1.1 406
{"detail":"Acceptable representations: [application/json, application/*+json].","status":406,"title":"Not Acceptable"}
```

### Watch out

- **A 404 does not mean your method was not called.** In step 2 the import had already changed the catalogue
  when the 404 was written. Read the log before you conclude anything from a status.
- A JSON member the record does not have a value for becomes `null`; the converter does not complain. The
  feed item with the unknown category is refused by the importer, not by Spring MVC.
- A request with a body and no `Content-Type` header is a 415, not a 400.
- Until Lab 3 gives the API a `DELETE`, `MvcMachineryTest` cannot remove the product its feed creates. Run
  it on its own, as above; the whole build is run again in *Ship it*.
- `DEBUG` for `org.springframework.web` is for a lab. On a busy server it writes several lines per request.

### Challenge

Give the route a second representation of the request: make the mapping accept only JSON with
`@PostMapping(path = "…", consumes = MediaType.APPLICATION_JSON_VALUE)`, then send `text/plain` again. The
status is still 415; what has changed in the `DEBUG` log, and at which station is the request refused now?

### In the real world

The same importer will be called on Day 7 by an Apache Camel route that watches a folder. The controller is
one adapter in front of a use case and holds no logic of its own, which is why a second adapter can be added
without touching it. In production you would also limit the size of the body (`server.tomcat.max-swallow-size`,
or a limit at the gateway) and decide whether a large feed should be accepted with `202` and processed in
the background.

## Lab 2 · Resource design: URIs, GET, POST, PUT and DELETE, idempotency, status codes (15 min)

### Problem

Products can only be read, and `GET /api/products` answers all of them in one array. Before writing create,
replace and delete, the team has to agree what the resource looks like, method by method. And the array has
to go now: after the next session the products come from a database table, and no client should ever be able
to ask for all of a table.

### Concept

Nouns for resources, the HTTP method for the verb, query parameters to filter and page. `GET` is safe;
`GET`, `PUT` and `DELETE` are idempotent, `POST` is not. The status code says who has to act. A collection
is always a page.
[Study notes §2 · Resource design](#2--resource-design-uris-methods-and-status-codes)

### Steps

1. **Decide, on paper.** Open `docs/api-design.md`. The table under *Methods* has question marks in four
   rows. Fill them in, on your own or with your neighbour, in four minutes: is the request safe, is it
   idempotent, what does success look like (status, headers, body), which other answers can come? Then
   compare with this:

   | Request | Safe | Idempotent | Success | Other answers |
   |---|---|---|---|---|
   | `GET /api/products/{key}` | yes | yes | `200` | `404` |
   | `POST /api/products` | no | **no** | `201`, `Location: /api/products/{key}`, the product | `400` validation, `409` key taken |
   | `PUT /api/products/{key}` | no | yes | `200`, the product | `400`, `404` (PUT does not create) |
   | `DELETE /api/products/{key}` | no | yes | `204`, no body | `404` |

   Where you differ, decide who is right; the notes under the table give this API's reasons. Put the agreed
   values into the file and delete the `TODO` comment.

2. **The service answers a page.** In
   `shopcentral-app/src/main/java/com/shopcentral/catalog/product/application/ProductService.java` replace
   the method `list` (and its `TODO`) by:

   ```java
       /**
        * One page of products.
        *
        * @param categoryKey only this category and the categories below it; {@code null} for all
        * @param status      only this status; {@code null} for all
        */
       public PageResult<Product> list(String categoryKey, ProductStatus status, int page, int size) {
           Set<String> keys = categoryKey == null ? Set.of() : withDescendants(categoryKey);
           return products.find(new ProductQuery(keys, status, page, size));
       }
   ```

   `PageResult`, `ProductQuery` and the repository's `find` are in the starter: read `PageResult` (a record
   of `items`, `page`, `size`, `totalItems`, `totalPages`) and `InMemoryProductRepository.find` (filter,
   skip, limit).

3. **The controller answers a page of responses.** In
   `shopcentral-app/src/main/java/com/shopcentral/catalog/product/api/ProductController.java` replace the
   two `GET` methods (keep the `TODO(lab-4.2)` line for later):

   ```java
       /** GET on the collection: safe, and always a page. */
       // TODO(lab-4.2): constrain the two numbers: page is 0 or more, size is between 1 and 100.
       @GetMapping
       public PageResult<ProductResponse> list(@RequestParam(required = false) String category,
                                               @RequestParam(required = false) ProductStatus status,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size) {
           return products.list(category, status, page, size).map(ProductResponse::from);
       }

       @GetMapping("/{key}")
       public ProductResponse get(@PathVariable String key) {
           return ProductResponse.from(products.get(key));
       }
   ```

   Imports: `com.shopcentral.catalog.product.domain.ProductStatus` and
   `com.shopcentral.shared.domain.PageResult`; `java.util.List` and `Product` are no longer used.
   `ProductResponse` is in the starter, beside the controller: from now on the JSON is what that record
   says, not whatever the domain class happens to contain.

4. **A contract was changed, so a test fails.** Run `ShopCentralApiTest`, the test that has watched the API
   since Day 1:

   ```bash
   ./mvnw -pl shopcentral-app -am test -Dtest=ShopCentralApiTest -Dsurefire.failIfNoSpecifiedTests=false
   ```

   ```
   [ERROR] Tests run: 12, Failures: 1, Errors: 0, Skipped: 0 … <<< FAILURE! -- in com.shopcentral.ShopCentralApiTest
   [ERROR] com.shopcentral.ShopCentralApiTest.theCatalogueHasEightCategoriesAndTenProducts
   Expected size: 10 but was: 5 in:
   {"items":[{"key":"cotton-kurta", …
   ```

   The answer is an object with five members now, not an array of ten. This is what every client of the old
   API would see. The change is intended, so change the test, in
   `shopcentral-app/src/test/java/com/shopcentral/ShopCentralApiTest.java`. Replace the two lines under the
   `TODO(lab-2.4)` comments (and the comments):

   ```java
           assertThat(http.get("/api/products").body().get("totalItems").asInt()).isEqualTo(10);
           assertThat(http.get("/api/products").body().get("items")).hasSize(10);
   ```

   ```java
           assertThat(fashion.body().get("items").findValuesAsString("key"))
   ```

### Verify

In `shopcentral-app/src/test/java/com/shopcentral/rest/ProductResourceDesignTest.java` delete the line
`@Disabled("enable in Lab 2")` **above the class**. Leave the four `@Disabled("enable in Lab 3")` on methods:
they need `POST`, `PUT` and `DELETE`. Run both classes:

```bash
./mvnw -pl shopcentral-app -am test -Dtest=ProductResourceDesignTest,ShopCentralApiTest -Dsurefire.failIfNoSpecifiedTests=false
```

(PowerShell: `"-Dtest=ProductResourceDesignTest,ShopCentralApiTest"` in quotes.)

```
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0, … -- in com.shopcentral.ShopCentralApiTest
[WARNING] Tests run: 7, Failures: 0, Errors: 0, Skipped: 4, … -- in com.shopcentral.rest.ProductResourceDesignTest
[INFO] BUILD SUCCESS
```

Restart the application and ask for the second page of four (the first two requests of `http/products.http`
and of the Postman folder *Products* are the same idea):

```bash
curl 'http://localhost:8080/api/products?page=1&size=4'
```

```
{"items":[{"key":"rain-jacket","name":"Rain Jacket", … four products … ],"page":1,"size":4,"totalItems":10,"totalPages":3}
```

The four keys are `rain-jacket`, `boom-speaker`, `studio-headphones`, `cast-iron-pan`. And
`curl 'http://localhost:8080/api/products?category=fashion&status=PUBLISHED'` answers `"totalItems":4`.

### Watch out

- **Changing an array into an object is a breaking change.** We can do it because the only client so far is
  our own test. With real clients it would need a new version of the API or a new resource.
- `page` counts from 0. Say so in the design; half of all paging bugs are an off-by-one between two teams.
- Try `curl -i 'http://localhost:8080/api/products?size=0'` now: a `500` (a division by zero in the page
  arithmetic), and in a JSON that looks different from every other error. A request parameter is input like
  a body and must be validated; Lab 4 does it.
- An unknown `status` (`?status=SOLD`) is already a `400`: the conversion to the enum fails before your
  method is called.

### Challenge

Add sorting to the design, on paper only: which query parameter, which values, what happens for a field that
cannot be sorted by, and is the default order part of the contract? Write your decision into
`docs/api-design.md`. (Sorting is implemented in the next session, when the database can do it.)

### In the real world

Teams write this document, or its machine-readable form (an OpenAPI description), before the code and review
it with the people who will call the API. For large or fast-changing collections, paging by page number is
replaced by a cursor ("the 20 after this key"), because `page=5000` makes a database count and skip every
row before it, and because rows inserted meanwhile shift the pages.

## Lab 3 · Product CRUD with `ResponseEntity`, `Location`, `204` and `404` (30 min)

### Problem

The design says what `POST`, `PUT` and `DELETE` on a product answer. None of them exists:
`DELETE /api/products/desk-lamp` is a `405` today. The back office needs to create a product, correct it and
remove it, and to get the status codes the design promises.

### Concept

`ResponseEntity` is the response as an object, for when the status or a header is decided in the method:
`created(uri).body(…)` for `201` with `Location`, `noContent().build()` for `204`. `404` and `409` are not
decided in the controller: the service throws, and one class translates.
[Study notes §3 · CRUD in a controller](#3--crud-in-a-controller-responseentity-location-204-and-404)

### Steps

1. **The use cases.** In `ProductService.java` replace the three `TODO(lab-3.1)` comments by:

   ```java
       /** A new product without variants. The key is the caller's choice and must be free. */
       public Product create(String key, ProductDetails details) {
           if (products.existsByKey(key)) {
               throw new ConflictException("A product with the key '" + key + "' already exists");
           }
           requireCategory(details.categoryKey());
           Product product = new Product(key, details.name(), details.description(), details.brand(),
                   details.categoryKey(), details.status(), List.of());
           products.save(product);
           return product;
       }

       /** Replaces the details of an existing product; its variants stay. */
       public Product replace(String key, ProductDetails details) {
           Product existing = get(key);
           requireCategory(details.categoryKey());
           Product replaced = existing.withDetails(details);
           products.save(replaced);
           return replaced;
       }

       public void delete(String key) {
           get(key);
           products.deleteByKey(key);
       }
   ```

   Nothing here knows HTTP. `get(key)` throws `NotFoundException` when there is no such product, so
   `replace` and `delete` refuse an unknown key without an `if`. `ProductDetails`, `ConflictException`,
   `Product.withDetails` and the repository's `existsByKey` and `deleteByKey` are in the starter.

2. **`POST` creates.** In `ProductController.java`, in place of `TODO(lab-3.2)` (keep the `TODO(lab-4.2)`
   lines):

   ```java
       /** POST on the collection creates: 201, and {@code Location} says where the new product is. */
       // TODO(lab-4.2): validate the body.
       @PostMapping
       public ResponseEntity<ProductResponse> create(@RequestBody CreateProductRequest request) {
           Product created = products.create(request.key(), request.details());
           return ResponseEntity.created(URI.create("/api/products/" + created.key()))
                   .body(ProductResponse.from(created));
       }
   ```

   Imports: `java.net.URI`, `com.shopcentral.catalog.product.domain.Product`,
   `org.springframework.http.ResponseEntity`, and `PostMapping`, `RequestBody` from
   `org.springframework.web.bind.annotation`. `CreateProductRequest` is in the starter: the six things a
   client may say about a new product.

3. **`PUT` replaces.** In place of `TODO(lab-3.3)`:

   ```java
       /** PUT replaces what is at this URI. Sending it twice leaves the same product: idempotent. */
       // TODO(lab-4.2): validate the body.
       @PutMapping("/{key}")
       public ProductResponse replace(@PathVariable String key, @RequestBody ReplaceProductRequest request) {
           return ProductResponse.from(products.replace(key, request.details()));
       }
   ```

   Import `PutMapping`. The answer is always `200` with a body, so the method returns the object;
   `ReplaceProductRequest` has no `key`, because the key is in the URI and cannot be changed.

4. **`DELETE` removes.** In place of `TODO(lab-3.4)`:

   ```java
       /** DELETE answers 204 without a body; the second DELETE finds nothing and answers 404. */
       @DeleteMapping("/{key}")
       public ResponseEntity<Void> delete(@PathVariable String key) {
           products.delete(key);
           return ResponseEntity.noContent().build();
       }
   ```

   Import `DeleteMapping`.

5. **A conflict is a `409`.** `NotFoundException` already has a handler; `ConflictException` is new, and an
   exception nobody translates is answered with `500`. In
   `shopcentral-app/src/main/java/com/shopcentral/shared/api/ApiExceptionHandler.java` replace
   `TODO(lab-3.5)` by:

   ```java
       @ExceptionHandler(ConflictException.class)
       ResponseEntity<Object> conflict(ConflictException exception, WebRequest request) {
           return problem(HttpStatus.CONFLICT, "conflict", exception.getMessage(), exception, request);
       }
   ```

   Everything it needs is imported already. The rest of this class is Lab 4.

### Verify

Delete `@Disabled("enable in Lab 3")` in two files: above the class in
`shopcentral-app/src/test/java/com/shopcentral/rest/ProductCrudTest.java`, and above four methods in
`ProductResourceDesignTest.java`. Run both:

```bash
./mvnw -pl shopcentral-app -am test -Dtest=ProductCrudTest,ProductResourceDesignTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, … -- in com.shopcentral.rest.ProductResourceDesignTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, … -- in com.shopcentral.rest.ProductCrudTest
[INFO] BUILD SUCCESS
```

Then restart the application and live the life of a product: send the requests of `http/products.http` from
"Create" to "Delete it" in order (in Postman: the folder *Products*, from "Create a product" to "Delete it
again: 404"). With `curl`:

```bash
curl -i -X POST http://localhost:8080/api/products -H 'Content-Type: application/json' \
  -d '{"key": "desk-lamp", "name": "Desk Lamp", "description": "A dimmable LED desk lamp.", "brand": "Hearth", "categoryKey": "home", "status": "DRAFT"}'
```

```
HTTP/1.1 201
Location: /api/products/desk-lamp
Content-Type: application/json

{"key":"desk-lamp","name":"Desk Lamp","description":"A dimmable LED desk lamp.","brand":"Hearth","categoryKey":"home","status":"DRAFT","variants":[]}
```

| Then send | Expect |
|---|---|
| `GET /api/products/desk-lamp` | `200`, the lamp |
| `PUT /api/products/desk-lamp` with the "Desk Lamp Pro" body | `200`, `"name":"Desk Lamp Pro"`, `"status":"PUBLISHED"` |
| the same `PUT` again | `200`, the identical body: idempotent |
| the first `POST` again | `409`, `{"detail":"A product with the key 'desk-lamp' already exists","instance":"/api/products","status":409,"title":"Conflict"}` |
| `DELETE /api/products/desk-lamp` | `204`, no body, no `Content-Type` |
| the same `DELETE` again | `404`, `{"detail":"Product 'desk-lamp' was not found","instance":"/api/products/desk-lamp","status":404,"title":"Not Found"}` |
| `DELETE /api/products` | `405` with the header `Allow: POST, GET` (the order may differ) |

### Watch out

- `ResponseEntity.created(…)` and `noContent()` return **builders**: without `.body(…)` or `.build()` the
  code does not compile, and that is the usual puzzle.
- `204` means *no body*. Do not return `ResponseEntity.noContent()` with a "deleted" message; clients are
  entitled to ignore anything after a 204.
- `Location` here is `/api/products/desk-lamp`, relative to the host. Do not build an absolute URI from
  `localhost` and the port: behind the gateway of Day 6 it would be wrong.
- The service loads the product before it deletes or replaces it. In memory that costs nothing; with a
  database it is a second query, and between the two another request can get in. Day 3 comes back to this
  with transactions and locking.
- Send the "Validation" request of `http/products.http` (a `POST` without `status`, with an empty `name`):
  the answer is a `500`. Nothing checks the body yet: the service even saves a product with the key `Not A Key`
  and an empty name, and the 500 comes only afterwards, when the spaces in the key cannot become a `Location`
  address. That product stays in the catalogue until you reset the database. Checking the body is the next lab.

### Challenge

Some APIs let `PUT` create: `PUT /api/products/desk-lamp` on a free key answers `201` with `Location`.
Implement it in a copy of `replace` and its controller method (hint: the controller now needs
`ResponseEntity`, because the status depends on what happened). Then decide which behaviour you would ship,
and look at what `ProductCrudTest.whatDoesNotExistIs404ForGetPutAndDelete` says about this API's decision.

### In the real world

Real `POST`s get retried by clients and gateways after a timeout. This API is protected by the
client-chosen key: the retry gets a `409` and the client knows the first attempt arrived. Where the server
assigns the identifier, as for orders, the same protection needs an `Idempotency-Key` header; Day 5 adds one
to checkout. Production APIs also protect `PUT` and `DELETE` against lost updates with `ETag` and
`If-Match`, answering `412 Precondition Failed` to a stale client.

## Lab 4 · Validation, and one error contract with `ProblemDetail` (25 min)

### Problem

Ask the API for three things that are wrong and you get three different kinds of answer:

```bash
curl http://localhost:8080/api/products/no-such-product
curl http://localhost:8080/api/nothing-here
curl -X POST http://localhost:8080/api/products -H 'Content-Type: application/json' \
  -d '{"key": "Not A Key", "name": "", "brand": "Hearth", "categoryKey": "home"}'
```

```
{"detail":"Product 'no-such-product' was not found","instance":"/api/products/no-such-product","status":404,"title":"Not Found"}
{"detail":"No static resource api/nothing-here.","status":404,"title":"Not Found"}
{"timestamp":"…","status":500,"error":"Internal Server Error","path":"/api/products"}
```

Ours has an `instance`, Spring MVC's has none, and the third is not a problem document at all, and it is a
`500` for a mistake of the client. None says *which kind* of problem it is in a form a program can compare.
A client team cannot write one piece of error handling against this. And the only field checks that exist
are `if` statements in two services.

### Concept

Constraints on the request types, `@Valid` at the door. One `@RestControllerAdvice` that extends
`ResponseEntityExceptionHandler`, so that our exceptions and Spring MVC's leave through the same method and
come out as the same RFC 9457 problem document: `type`, `title`, `status`, `detail`, `instance`, plus
`requestId` and, for validation, `errors`.
[Study notes §4 · Validation and one error contract](#4--validation-and-one-error-contract-with-problemdetail)

### Steps

1. **Say the rules on the types.** In
   `shopcentral-app/src/main/java/com/shopcentral/catalog/product/api/CreateProductRequest.java`:

   ```java
   public record CreateProductRequest(
           @NotBlank @Size(max = 64)
           @Pattern(regexp = "[a-z0-9]+(-[a-z0-9]+)*", message = "must be lower-case words joined by hyphens")
           String key,
           @NotBlank @Size(max = 120) String name,
           @Size(max = 2000) String description,
           @NotBlank @Size(max = 80) String brand,
           @NotBlank String categoryKey,
           @NotNull ProductStatus status) {
   ```

   and in `ReplaceProductRequest.java`, the same without the key:

   ```java
   public record ReplaceProductRequest(
           @NotBlank @Size(max = 120) String name,
           @Size(max = 2000) String description,
           @NotBlank @Size(max = 80) String brand,
           @NotBlank String categoryKey,
           @NotNull ProductStatus status) {
   ```

   Imports: `NotBlank`, `NotNull`, `Pattern`, `Size` from `jakarta.validation.constraints`. Delete the
   `TODO` comments.

2. **Ask for validation in `ProductController`.** Put `@Valid` in front of both `@RequestBody` parameters
   and constrain the two paging parameters, then delete the three `TODO(lab-4.2)` lines:

   ```java
       public ResponseEntity<ProductResponse> create(@Valid @RequestBody CreateProductRequest request) {
   ```

   ```java
       public ProductResponse replace(@PathVariable String key, @Valid @RequestBody ReplaceProductRequest request) {
   ```

   ```java
                                               @RequestParam(defaultValue = "0") @Min(0) int page,
                                               @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
   ```

   Imports: `jakarta.validation.Valid`, and `Max`, `Min` from `jakarta.validation.constraints`.

3. **The other two bodies, and the end of the hand-written checks.** Open `PlaceOrderCommand` (package
   `com.shopcentral.order.order.application`) and `QuoteRequest` (`com.shopcentral.pricing.discount.application`).
   Their constraints are in the starter; read them, especially `@NotEmpty List<@Valid Line> lines`: the
   `@Valid` inside the list is what makes validation go into each line. They do nothing yet, because nobody
   asks. Ask:

   - `OrderController.place`: `place(@Valid @RequestBody PlaceOrderCommand command)`
   - `PricingController.quote`: `quote(@Valid @RequestBody QuoteRequest request)`

   (import `jakarta.validation.Valid` in both), and delete what they replace:

   - in `OrderService.place`, the two `if` statements at the top;
   - in `PricingService.quote`, the `if` at the top **and** the `if` inside the `for` loop;
   - in both, the import of `InvalidRequestException` and the `TODO` comment;
   - the `TODO(lab-4.3)` comments in `OrderController` and `PricingController` as well.

   Restart and send the invalid product again (the "Validation" request of `http/products.http`, "Invalid
   product: 400" in Postman):

   ```
   {"detail":"Invalid request content.","status":400,"title":"Bad Request"}
   ```

   A `400` now, and your method was not called. But the answer does not say which fields, and it comes from
   Spring Boot's handler, not ours.

4. **One door.** In `ApiExceptionHandler.java`:

   a. Extend the base class that knows Spring MVC's exceptions (and delete the `TODO` line above):

   ```java
   public class ApiExceptionHandler extends ResponseEntityExceptionHandler {
   ```

   b. Replace the `TODO(lab-4.4)` "one door" comment by the method that every error response passes:

   ```java
       /** The one door: every problem document passes here and is completed to the contract. */
       @Override
       protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
               HttpStatusCode status, WebRequest request) {
           ResponseEntity<Object> response = super.handleExceptionInternal(exception, body, headers, status, request);
           if (response != null && response.getBody() instanceof ProblemDetail problem) {
               if (problem.getType() == null || "about:blank".equals(problem.getType().toString())) {
                   problem.setType(URI.create(TYPE_BASE + slug(problem.getTitle())));
               }
               if (request instanceof ServletWebRequest servlet) {
                   HttpServletRequest http = servlet.getRequest();
                   problem.setInstance(URI.create(http.getRequestURI()));
               }
               problem.setProperty("requestId", MDC.get("requestId"));
           }
           return response;
       }
   ```

   `slug` and `TYPE_BASE` are in the class already; the request id is the one the starter of Day 1 puts
   into the logging context.

   c. Send our own exceptions through the same door. In the helper `problem(…)` replace the `TODO` and the
   two lines under it, so that the method reads:

   ```java
           ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
           problem.setType(URI.create(TYPE_BASE + type));
           return handleExceptionInternal(exception, problem, new HttpHeaders(), status, request);
   ```

   d. In `shopcentral-app/src/main/resources/application.yml` delete the `TODO(lab-4.4)` comment and the
   four lines under it (`mvc:` to `enabled: true`). Spring Boot's handler steps back for ours.

   All imports are in the file already. Restart and look at Spring MVC's own 404
   (`curl http://localhost:8080/api/nothing-here`):

   ```
   {"detail":"No static resource api/nothing-here.","instance":"/api/nothing-here","status":404,"title":"Not Found","type":"https://api.shopcentral.example/problems/not-found","requestId":"f3d478bb-3512-4ced-900f-f736d7b94f1d"}
   ```

5. **Validation errors name their fields.** Replace the first two `TODO(lab-4.5)` comments by:

   ```java
       /** {@code @Valid} on a request body failed. */
       @Override
       protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
               HttpHeaders headers, HttpStatusCode status, WebRequest request) {
           List<FieldProblem> errors = exception.getBindingResult().getFieldErrors().stream()
                   .map(error -> new FieldProblem(error.getField(), error.getDefaultMessage()))
                   .sorted(java.util.Comparator.comparing(FieldProblem::field))
                   .toList();
           return validation(errors, exception, request);
       }

       private ResponseEntity<Object> validation(List<FieldProblem> errors, Exception exception, WebRequest request) {
           ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                   errors.size() == 1 ? "1 field is not valid" : errors.size() + " fields are not valid");
           problem.setType(URI.create(TYPE_BASE + "validation"));
           problem.setTitle("Validation failed");
           problem.setProperty("errors", errors);
           return handleExceptionInternal(exception, problem, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
       }
   ```

   Then switch on the two pre-built overrides below it: delete the third `TODO(lab-4.5)` comment and the two
   lines `/*` and `*/` around the block. Read what you uncovered: the same shape for a constraint on a
   request parameter (`size=0`), and a fixed sentence for a body that cannot be parsed.

6. **Everything nobody thought of.** Replace `TODO(lab-4.6)` by:

   ```java
       /** Everything nobody thought of: logged with its stack trace, answered without any of it. */
       @ExceptionHandler(Exception.class)
       ResponseEntity<Object> unexpected(Exception exception, WebRequest request) {
           log.error("Unexpected failure", exception);
           return problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "Something went wrong on our side",
                   exception, request);
       }
   ```

### Verify

Delete `@Disabled("enable in Lab 4")` in
`shopcentral-app/src/test/java/com/shopcentral/rest/ErrorContractTest.java` and run it:

```bash
./mvnw -pl shopcentral-app -am test -Dtest=ErrorContractTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0, … -- in com.shopcentral.rest.ErrorContractTest
[INFO] BUILD SUCCESS
```

Restart and send the invalid product a last time, with a request id of your own:

```bash
curl -i -X POST http://localhost:8080/api/products -H 'Content-Type: application/json' -H 'X-Request-Id: lab4-demo' \
  -d '{"key": "Not A Key", "name": "", "brand": "Hearth", "categoryKey": "home"}'
```

```
HTTP/1.1 400
X-Request-Id: lab4-demo
Content-Type: application/problem+json

{"detail":"3 fields are not valid","instance":"/api/products","status":400,"title":"Validation failed","type":"https://api.shopcentral.example/problems/validation","errors":[{"field":"key","message":"must be lower-case words joined by hyphens"},{"field":"name","message":"must not be blank"},{"field":"status","message":"must not be null"}],"requestId":"lab4-demo"}
```

The last three requests of `http/products.http` ("Validation", "Not JSON", "A page size that is not
allowed") show the family. Compare the `type` of each:

| Request | Status | `type` ends in | Note |
|---|---|---|---|
| `GET /api/products?size=0` | 400 | `validation` | `errors`: `[{"field":"size","message":"must be greater than or equal to 1"}]` |
| `POST /api/orders` with `"email": "not-an-email"` and a line with `"quantity": 0` | 400 | `validation` | fields `email` and `lines[0].quantity` |
| `POST /api/products` with the body `{ this is not JSON` | 400 | `malformed-body` | the parser's words are not in the answer |
| `GET /api/products?status=SOLD` | 400 | `bad-request` | Spring MVC's own, completed at the door |
| `POST /api/products` with the key `cotton-kurta` | 409 | `conflict` | |
| `POST /api/products` with `"categoryKey": "garden"` | 400 | `invalid-request` | a rule only the service can check |
| `DELETE /api/stores` | 405 | `method-not-allowed` | |

### Watch out

- **Constraints without `@Valid` do nothing**, silently. After step 1 alone, the invalid product is still a
  `500`. And `@Valid` on the body does not reach into a list unless the element type says `@Valid` too.
- A constraint on a `@RequestParam` raises a different exception (`HandlerMethodValidationException`) from a
  constraint inside a body (`MethodArgumentNotValidException`). The pre-built override maps the first to the
  same shape; without it `size=0` would be a `400` without `errors`.
- Bean Validation reports field errors in no fixed order. The handler sorts them by field, otherwise the
  answer (and the test) would change from run to run.
- A wrong enum value **in a body** (`"status": "SOLD"`) is not a validation error: the converter cannot
  build the object at all, so it is `malformed-body`. In a query parameter it is `bad-request`.
- With the checks gone from the services, `PricingService.quote` called from Java with an empty list is no
  longer refused. Validation happens where requests enter; what must hold for every caller belongs in the
  domain.
- If the build fails after step 4 with *method does not override*, the class does not extend
  `ResponseEntityExceptionHandler` yet. If `validation(…)` cannot be found, you uncommented the block
  before adding the helper of step 5.

### Challenge

`ErrorContractTest.anUnexpectedFailureIs500AndTellsTheCallerNothingAboutTheInside` proves the catch-all with
a controller that exists only in the test. Prove it on the running application: make
`SystemController.database()` throw `new IllegalStateException("jdbc:mysql://db.internal refused")`, request
`/api/system/database`, and find the stack trace in the log by the `requestId` of the answer. Then undo it.

### In the real world

The `type` URIs are a published vocabulary: clients switch on them, so they are documented and changed as
carefully as the routes. Many organisations fix one problem format for all services; in this course the
handler moves into the shared starter when there is more than one service, so that every service answers
alike. The `requestId` in the document is what a support engineer asks a caller for, and from Day 4 the same
id travels through every service a request touches.

## Lab 5 · Testing with Postman and `.http` files: a collection that grows with the course (15 min)

### Problem

You have typed or pasted the same requests all morning. Tomorrow a colleague joins and has to find them
again, and by Day 4 there are five services. The requests need a home in the repository, in a form that can
be run again by anybody and that cannot quietly fall out of step with the routes.

### Concept

A Postman collection groups requests in folders, takes the server address from a variable and checks each
answer with a small script. An `.http` file holds the same requests as text for the IDE. Both live in the
repository, and a test checks that every request in them still has a controller method.
[Study notes §5 · Testing an API by hand](#5--testing-an-api-by-hand-postman-and-http-files)

### Steps

The starter has both: `postman/ShopCentral.postman_collection.json` with its environment, and six files in
`http/`. Which requests belong to which lab:

| Lab | Postman folder · requests | `.http` file · requests |
|---|---|---|
| 1 | *Supplier feed* · Import a feed; *Catalog* · One store | `supplier-feed.http` · both; `catalog.http` · One store |
| 2 | *Products* · A page of products, Published products in fashion | `products.http` · One page of the collection, Filtered |
| 3 | *Products* · Create a product, Read the product, Replace the product, Create it again: 409, Delete the product, Delete it again: 404 | `products.http` · Create, Read it, Replace it, Create it again, Delete it |
| 4 | *Products* · Invalid product: 400 | `products.http` · Validation, Not JSON, A page size that is not allowed; `orders.http` · An order without lines |
| Day 1 | *Catalog*, *Pricing*, *Orders*, *System* | `catalog.http`, `pricing.http`, `orders.http`, `system.http` |

Do steps 1 to 4 if you use Postman, step 5 in any case, step 6 with the client you prefer.

1. **Import.** In Postman choose **Import** (top left of the sidebar) and drop both files from the
   `postman/` folder. A collection *ShopCentral* with six folders appears under *Collections*, and an
   environment *ShopCentral local* under *Environments*.

2. **Set the base URL.** Choose *ShopCentral local* in the environment selector (top right). Every request
   reads `{{baseUrl}}`; hover over it in a request's URL to see the value in use. If your application is not
   on 8080, open the environment, change `baseUrl` (for example `http://localhost:18080`) and save. The
   collection has a variable of the same name as a default (collection → *Variables*); the environment's
   value wins.

3. **Run the folder *Products*.** Open the menu (…) of the folder and choose **Run**, then **Run
   ShopCentral**. The runner sends the nine requests in order and shows each test:

   ```
   A page of products              status is 200 · is a page
   Published products in fashion   status is 200
   Create a product                status is 201 · Location points at the product
   Read the product                status is 200
   Replace the product             status is 200 · is published now
   Create it again: 409            status is 409 · is a problem document of type conflict
   Delete the product              status is 204
   Delete it again: 404            status is 404 · is a problem document of type not-found
   Invalid product: 400            status is 400 · is a problem document of type validation · names the fields
   ```

   16 tests pass, and the folder leaves nothing behind: run it again and the result is the same. Open
   "Create a product" and read its **Scripts** tab (*Post-response*) to see how the checks are written.
   Then run the whole collection: 20 requests, 30 tests.

4. **Add a request with a test.** The design says `PUT` does not create; nothing in the collection checks
   it. In the folder *Products* add a request (… → **Add request**) named
   `Replace a product that does not exist: 404`:

   - method `PUT`, URL `{{baseUrl}}/api/products/no-such-product`
   - **Body** → *raw* → *JSON*:

     ```json
     {"name": "Nobody", "description": null, "brand": "Hearth", "categoryKey": "home", "status": "DRAFT"}
     ```

   - **Scripts** → *Post-response*:

     ```javascript
     pm.test('status is 404', () => pm.response.to.have.status(404));
     pm.test('is a problem document of type not-found', () => {
       pm.expect(pm.response.headers.get('Content-Type')).to.include('application/problem+json');
       pm.expect(pm.response.json().type).to.eql('https://api.shopcentral.example/problems/not-found');
     });
     ```

   Save, **Send**, and read the *Test Results* tab of the response: two passed. To keep the request, export
   the collection (… on the collection → **Export**, *Collection v2.1*) over
   `postman/ShopCentral.postman_collection.json`.

5. **The same requests as text.** Open `http/products.http` in your IDE.

   - **IntelliJ IDEA** (Ultimate): a green arrow stands beside every request; the arrows at the top of the
     file run all of them. The response opens in the *Services* tool window.
   - **VS Code** with the REST Client extension: click **Send Request** above a request; the response opens
     beside the file.

   The first line, `@host = http://localhost:8080`, is the file's base URL; change it if your port differs.
   Send "Create", "Replace it", "Delete it" and watch the same statuses as in Postman.

6. **Add the request of step 4 as text.** Append to `http/products.http`:

   ```http

   ### Replace a product that does not exist: 404, PUT does not create
   PUT {{host}}/api/products/no-such-product
   Content-Type: application/json

   {"name": "Nobody", "description": null, "brand": "Hearth", "categoryKey": "home", "status": "DRAFT"}
   ```

   Send it:

   ```
   HTTP/1.1 404
   Content-Type: application/problem+json

   {"detail":"Product 'no-such-product' was not found","instance":"/api/products/no-such-product","status":404,"title":"Not Found","type":"https://api.shopcentral.example/problems/not-found","requestId":"…"}
   ```

### Verify

Delete `@Disabled("enable in Lab 5")` in
`shopcentral-app/src/test/java/com/shopcentral/rest/ApiCollectionsTest.java` and run it:

```bash
./mvnw -pl shopcentral-app -am test -Dtest=ApiCollectionsTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, … -- in com.shopcentral.rest.ApiCollectionsTest
[INFO] BUILD SUCCESS
```

Now show that it guards something. In the request you added to `http/products.http` change `/api/products/`
to `/api/product/` and run the test again:

```
[ERROR] Tests run: 3, Failures: 1, Errors: 0, Skipped: 0, … <<< FAILURE! -- in com.shopcentral.rest.ApiCollectionsTest
```

The failure lists the requests and points at `Call[source=products.http, method=PUT, path=/api/product/no-such-product]`:
no controller method answers it. Put the `s` back and the test is green again.

### Watch out

- An environment must be **selected**, not just imported. With "No environment" the collection's own
  `baseUrl` (port 8080) is used.
- Postman saves nothing to your project folder. A request you add lives in Postman until you export the
  collection; an `.http` file is saved like any source file.
- Requests in a folder depend on their order: "Read the product" needs "Create a product" before it. Sent
  alone after a restart it is a 404, and rightly.
- In an `.http` file the blank line between the headers and the body is required, and so is the `###`
  between two requests.
- `ApiCollectionsTest` checks that a route exists for each request, not what the route answers. The answers
  are checked by the scripts in Postman and by the tests of Labs 1 to 4.
- The orders folder stores the order number of "Place an order" in the collection variable `orderNumber` for
  the next request. After a restart of the application the numbers start at `SC-1001` again.

### Challenge

Run the collection without Postman's window, as a pipeline would. With Node.js installed:

```bash
npx newman run postman/ShopCentral.postman_collection.json -e postman/ShopCentral-local.postman_environment.json
```

It ends with a table: 21 requests, 32 assertions, 0 failed, with the request you exported in step 4
(20 and 30 without it). Add `--env-var baseUrl=http://localhost:18080`
if your port differs, and `--folder Products` to run one folder.

### In the real world

Teams keep one collection per system in the repository, organised like this one, and run it with Newman
against a deployed test environment after every release as a smoke test. The `.http` files tend to be the
developer's own tool, because they sit beside the code and show up in reviews. Neither replaces the build's
tests; they answer a different question: "does the thing that is running right now behave?"

## Ship it

1. Stop the application. Run the whole build; with every lab's test switched on, nothing is skipped:

   ```bash
   ./mvnw verify
   ```

   ```
   [INFO] Tests run: 99, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

   If a number in the `Skipped` column remains, search the test sources for `@Disabled`.

2. Search `shopcentral-app/src` and `docs` for `TODO(lab-`: nothing is left.

3. Start the application and run the Postman collection (or send the requests of `http/products.http` from
   top to bottom) one more time against the final code.

4. Go through the acceptance criteria of the feature brief and tick each one against a test or a request
   you have seen pass: 1 `MvcMachineryTest`; 2 `ProductResourceDesignTest`; 3 to 5 `ProductCrudTest`;
   6 to 8 `ErrorContractTest`; 9 the build above.

5. If you keep your work in Git, commit it now with a message that says what a client can do that it could
   not do this morning. In a team this would be a pull request with `docs/api-design.md` at the top of the
   review, because the design is what the reviewers must agree with.

6. Leave MySQL running if the next session follows directly. Otherwise stop it:

   ```bash
   docker compose down
   ```

   (`docker compose down -v` also deletes its data.)

## Wrap-up: what you can now do

- Follow a request through `DispatcherServlet`, the handler mapping and the message converters, and say
  which station produced a `404`, a `415` or a `406`.
- Explain what `@RestController`, `@RequestBody` and `@ResponseBody` each do, and what happens without them.
- Design a resource: URIs, the meaning of `GET`, `POST`, `PUT` and `DELETE`, which are safe and idempotent,
  which status each answer has, and why a collection is a page.
- Write the controller for it with `ResponseEntity`, `Location` and `204`, keeping `404` and `409` out of
  the controller.
- Validate request bodies and parameters with Bean Validation.
- Give an API one error contract with `ProblemDetail` and a `@RestControllerAdvice`, including the errors
  Spring MVC raises itself.
- Keep a Postman collection and `.http` files in the repository and run them.

## Next session

**D2-S2 · Spring Data JPA on MySQL.** The catalogue moves out of memory into the `catalog` database: the
first `@Entity`, Flyway migrations with the seed data, `JpaRepository` with derived queries and paging, and
the product API of today served from the database. The API you built does not change; `ProductCrudTest` and
`ErrorContractTest` stay green while everything underneath them is replaced. That is what the request and
response types and the repository interface were for.

Start from the starter of D2-S2: it is this session, finished.

## Troubleshooting

| What you see | Cause and fix |
|---|---|
| `Access denied for user 'shopcentral'@'%' to database 'catalog'` when the application starts | MySQL's set-up script did not run. Either the project folder is outside what your Docker engine shares (keep it in your home folder), or the data volume is from an earlier start. Run `docker compose down -v`, then `docker compose up -d --wait`. |
| `Communications link failure` at start-up | MySQL is not running or not on the port the application expects. `docker compose ps` must show `healthy`; with another port, `MYSQL_PORT` must be set in the terminal that starts the application too. |
| `port is already allocated` from `docker compose up` | Something else holds 3306. Use `MYSQL_PORT` as in *Before the session*. |
| `Web server failed to start. Port 8080 was already in use.` | An earlier run of the application is still alive, or another program holds 8080. Stop it, or set `SERVER_PORT`. |
| `Could not find a valid Docker environment` when a test starts | The tests start their own MySQL and cannot find Docker. Start your Docker engine. On Colima, from the terminal the build finds the socket by itself; in the IDE set `DOCKER_HOST=unix://<your home>/.colima/default/docker.sock` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` in the run configuration of the test. |
| `No tests matching pattern "…" were executed!` | The class name after `-Dtest=` is misspelt, or `-Dsurefire.failIfNoSpecifiedTests=false` is missing. |
| PowerShell: `Unknown lifecycle phase ".failIfNoSpecifiedTests=false"` | PowerShell split the argument at the dot. Put each `-D…` argument in double quotes. |
| A test is green in the terminal but the request to the running application still shows the old behaviour | The application was not rebuilt. Stop it, `./mvnw -q -DskipTests package`, start it again. |
| Windows: the build fails with *Unable to rename … shopcentral.jar* | The application is still running and holds the JAR. Stop it before `package`. |
| Lab 1: `404` although the controller is there | `@ResponseBody` is missing (with `@Controller`), or the class has no `@Controller`/`@RestController` at all and is not a bean. |
| Lab 1: `415` for the feed | The request has no `Content-Type: application/json` header. |
| Lab 2: `ShopCentralApiTest` fails with `Expected size: 10 but was: 5` | The intended break of step 4: change the two assertions. |
| Lab 3: `409` expected, `500` received | The handler for `ConflictException` of step 5 is missing. |
| Lab 3: `ProductResourceDesignTest` reports `Skipped: 4` | Four methods still carry `@Disabled("enable in Lab 3")`. |
| Lab 4: the invalid product is still a `500` | `@Valid` is missing in front of `@RequestBody`. |
| Lab 4: `400` but without `errors` | `handleMethodArgumentNotValid` is missing or lacks `@Override` (a different signature is a new method that nobody calls). |
| Lab 4: `ErrorContractTest` fails on `$.type` for a 404 of Spring MVC | `handleExceptionInternal` is not overridden, or `spring.mvc.problemdetails.enabled` is still in `application.yml` while the class does not extend the base class. |
| Lab 4: compile error `method does not override or implement a method from a supertype` | `extends ResponseEntityExceptionHandler` is missing. |
| Lab 5: every request in Postman fails with `ECONNREFUSED` | The application is not running, or `baseUrl` has the wrong port, or no environment is selected. |
| Lab 5: `ApiCollectionsTest` fails after an export from Postman | A request in the collection names a path that no controller has. The failure prints the request's folder and name. |

<!-- /portal:hands-on-lab -->
