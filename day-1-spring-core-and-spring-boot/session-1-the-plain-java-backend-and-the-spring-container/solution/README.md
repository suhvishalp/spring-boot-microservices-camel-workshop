# ShopCentral: the reference application

The finished code behind the course "Microservices with Spring Boot and Apache Camel". ShopCentral is an online
store that sells in several categories; it starts as a plain-Java backend and grows session by session. Every
session's end state is a tag (`d0`, `d1-s1`, `d1-s2`, `d2-s1`, `d2-s2`, …).

- `docs/DESIGN.md`: the domain, the modules, the routes and how the system evolves over the eight days.
- `docs/versions.md`: the versions, and the evidence that they work together.
- `SESSION-NOTES.md`: for every session and lab, the files, the test that proves it and what to watch out for.

## This tag: `d1-s1`, on the Spring container

The same classes, created and wired by Spring: an `AnnotationConfigApplicationContext`, component scanning,
`@Bean` methods. No Spring Boot yet, and the HTTP layer is still the plain one on the JDK's `HttpServer`.

```
./mvnw -q compile exec:java                      # runs on http://localhost:8080
SERVER_PORT=18080 ./mvnw -q compile exec:java    # or on another port
./mvnw verify                                    # the tests
```

Try it with the requests in `http/`. To import the sample supplier feed at start-up:

```
SHOPCENTRAL_FEED_FILE=feeds/northfield.json ./mvnw -q compile exec:java
```

Needs a JDK 17 or newer. Maven is not needed: `./mvnw` downloads it.
