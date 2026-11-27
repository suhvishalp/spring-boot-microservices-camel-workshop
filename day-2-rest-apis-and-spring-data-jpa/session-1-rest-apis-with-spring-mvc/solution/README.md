# ShopCentral: the reference application

The finished code behind the course "Microservices with Spring Boot and Apache Camel". ShopCentral is an online
store that sells in several categories; it starts as a plain-Java backend and grows session by session. Every
session's end state is a tag (`d0`, `d1-s1`, `d1-s2`, `d2-s1`, `d2-s2`, …).

- `docs/DESIGN.md`: the domain, the modules, the routes and how the system evolves over the eight days.
- `docs/versions.md`: the versions, and the evidence that they work together.
- `SESSION-NOTES.md`: for every session and lab, the files, the test that proves it and what to watch out for.

## This tag: `d2-s1`, a REST API with one error contract

`shopcentral-starter` (our own starter: a request id on every request) and `shopcentral-app` (Spring MVC on an
embedded Tomcat). Products have a full REST resource (`GET`, `POST`, `PUT`, `DELETE`, a paged collection), every
request body is validated, and every error is the same `application/problem+json` document. The catalogue,
prices and orders are still in memory. `docs/api-design.md` has the design; `http/` and `postman/` the requests.

```
docker compose up -d                                  # MySQL 8.4 with one database per service
./mvnw verify                                         # every module, with its tests (they start their own MySQL)
java -jar shopcentral-app/target/shopcentral.jar      # http://localhost:8080
```

Other ports, when 3306 or 8080 are taken:

```
MYSQL_PORT=13306 docker compose up -d
MYSQL_PORT=13306 SERVER_PORT=18080 java -jar shopcentral-app/target/shopcentral.jar
```

Profiles: `--spring.profiles.active=dev` (debug logging, imports `feeds/northfield.json` at start-up),
`--spring.profiles.active=sale` (a fourth discount rule). `--debug` prints the conditions report.

Try it with the requests in `http/`.

Needs a JDK 17 or newer and Docker. Maven is not needed: `./mvnw` downloads it.
