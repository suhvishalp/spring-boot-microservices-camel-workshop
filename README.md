# Microservices with Spring Boot and Apache Camel

A hands-on course of eight half-days. You build one system, ShopCentral, an online store: it starts as a
plain-Java backend, becomes a Spring Boot application, is split into services with a registry, central
configuration, resilience and a gateway, and finally gets Apache Camel routes for files, messaging and the
enterprise integration patterns.

**Prerequisite:** good knowledge of Java and the Spring Framework.

## Schedule

09:00 to 14:00 each day, two sessions and three breaks of 15 minutes. The full plan, with every lab and its
minutes, is in [PLAN.md](PLAN.md).

| Day | Session 1 | Session 2 |
|---|---|---|
| 1 | The plain-Java backend and the Spring container | Spring Boot: starters, auto-configuration and configuration |
| 2 | REST APIs with Spring MVC | Spring Data JPA on MySQL |
| 3 | Relationships and Actuator | Transactions and REST clients |
| 4 | Microservices architecture, applied | Service discovery with Eureka, load balancing and Feign |
| 5 | Fault tolerance with Resilience4j | Spring Cloud Config |
| 6 | Spring Cloud Gateway | The edge and the whole system |
| 7 | Getting started with Apache Camel | Messaging with Camel: ActiveMQ, Kafka and HTTP |
| 8 | Routing and transformation patterns | Aggregation, dynamic routing and best practices |

## What you need

- JDK 17 or newer (the code compiles for 17)
- Docker Desktop or an alternative such as Colima or Rancher Desktop, with 6 GB of memory or more
- IntelliJ IDEA or VS Code with the Java extensions
- Postman, or the HTTP client built into your IDE
- Git

Maven is not needed: every project carries the Maven wrapper (`./mvnw`).

**Before the first day, follow the [set-up guide](SETUP.md)** and run its check; nine steps, about 45 minutes.

## How to use this repository

Each session has its own folder with a guide and a starter project:

```
day-1-spring-core-and-spring-boot/
  session-1-…/
    README.md     study notes, then the labs step by step
    starter/      the project you open for this session
```

- Open the session's `starter/` in your IDE and follow its `README.md`. The starter has `TODO(lab-x.y)`
  markers in the order of the guide.
- Every lab ends with a **Verify** step that you run yourself: a test, a request or a log line.
- Every starter is the previous session, finished. If you fall behind or miss a session, start the next one
  from its starter and you have lost nothing.
- The finished code of every session is on the `solution` branch, in a `solution/` folder beside the starter.

The sessions are added to this repository day by day.
