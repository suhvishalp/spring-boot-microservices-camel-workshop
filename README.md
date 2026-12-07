# Microservices with Spring Boot and Apache Camel

A hands-on course of eight half-days. You build one system, ShopCentral, an online store: it starts as a
plain-Java backend, becomes a Spring Boot application, is split into services with a registry, central
configuration, resilience and a gateway, and finally gets Apache Camel routes for files, messaging and the
enterprise integration patterns.

**Prerequisite:** good knowledge of Java and the Spring Framework.

## Schedule

09:00 to 14:00 each day, two sessions and three breaks of 15 minutes. The full plan, with every lab and its
minutes, is in [PLAN.md](PLAN.md). Each session links to its guide and to its **explainer**: one page with
what runs, the key flow, what each lab changes and the classes and methods each step touches. The explainers
open in the browser; no download needed.

| Day | Session 1 | Session 2 |
|---|---|---|
| 1 | [The plain-Java backend and the Spring container](day-1-spring-core-and-spring-boot/session-1-the-plain-java-backend-and-the-spring-container/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-1-spring-core-and-spring-boot/session-1-the-plain-java-backend-and-the-spring-container/session-explainer.html) | [Spring Boot: starters, auto-configuration and configuration](day-1-spring-core-and-spring-boot/session-2-spring-boot-starters-auto-configuration-and-configuration/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-1-spring-core-and-spring-boot/session-2-spring-boot-starters-auto-configuration-and-configuration/session-explainer.html) |
| 2 | [REST APIs with Spring MVC](day-2-rest-apis-and-spring-data-jpa/session-1-rest-apis-with-spring-mvc/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-2-rest-apis-and-spring-data-jpa/session-1-rest-apis-with-spring-mvc/session-explainer.html) | [Spring Data JPA on MySQL](day-2-rest-apis-and-spring-data-jpa/session-2-spring-data-jpa-on-mysql/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-2-rest-apis-and-spring-data-jpa/session-2-spring-data-jpa-on-mysql/session-explainer.html) |
| 3 | [Relationships and Actuator](day-3-relationships-actuator-transactions-and-rest-clients/session-1-relationships-and-actuator/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-3-relationships-actuator-transactions-and-rest-clients/session-1-relationships-and-actuator/session-explainer.html) | [Transactions and REST clients](day-3-relationships-actuator-transactions-and-rest-clients/session-2-transactions-and-rest-clients/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-3-relationships-actuator-transactions-and-rest-clients/session-2-transactions-and-rest-clients/session-explainer.html) |
| 4 | [Microservices architecture, applied](day-4-microservices-architecture-and-service-discovery/session-1-microservices-architecture-applied/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-4-microservices-architecture-and-service-discovery/session-1-microservices-architecture-applied/session-explainer.html) | [Service discovery with Eureka, load balancing and Feign](day-4-microservices-architecture-and-service-discovery/session-2-service-discovery-with-eureka-load-balancing-and-feign/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-4-microservices-architecture-and-service-discovery/session-2-service-discovery-with-eureka-load-balancing-and-feign/session-explainer.html) |
| 5 | [Fault tolerance with Resilience4j](day-5-resilience-and-central-configuration/session-1-fault-tolerance-with-resilience4j/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-5-resilience-and-central-configuration/session-1-fault-tolerance-with-resilience4j/session-explainer.html) | [Spring Cloud Config](day-5-resilience-and-central-configuration/session-2-spring-cloud-config/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-5-resilience-and-central-configuration/session-2-spring-cloud-config/session-explainer.html) |
| 6 | [Spring Cloud Gateway](day-6-the-api-gateway-and-the-system-end-to-end/session-1-spring-cloud-gateway/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-6-the-api-gateway-and-the-system-end-to-end/session-1-spring-cloud-gateway/session-explainer.html) | [The edge and the whole system](day-6-the-api-gateway-and-the-system-end-to-end/session-2-the-edge-and-the-whole-system/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-6-the-api-gateway-and-the-system-end-to-end/session-2-the-edge-and-the-whole-system/session-explainer.html) |
| 7 | [Getting started with Apache Camel](day-7-apache-camel-routes-files-and-messaging/session-1-getting-started-with-apache-camel/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-7-apache-camel-routes-files-and-messaging/session-1-getting-started-with-apache-camel/session-explainer.html) | [Messaging with Camel: ActiveMQ, Kafka and HTTP](day-7-apache-camel-routes-files-and-messaging/session-2-messaging-with-camel-activemq-kafka-and-http/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-7-apache-camel-routes-files-and-messaging/session-2-messaging-with-camel-activemq-kafka-and-http/session-explainer.html) |
| 8 | [Routing and transformation patterns](day-8-enterprise-integration-patterns-with-camel/session-1-routing-and-transformation-patterns/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-8-enterprise-integration-patterns-with-camel/session-1-routing-and-transformation-patterns/session-explainer.html) | [Aggregation, dynamic routing and best practices](day-8-enterprise-integration-patterns-with-camel/session-2-aggregation-dynamic-routing-and-best-practices/README.md) · [explainer](https://suhvishalp.github.io/spring-boot-microservices-camel-workshop/day-8-enterprise-integration-patterns-with-camel/session-2-aggregation-dynamic-routing-and-best-practices/session-explainer.html) |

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
    session-explainer.html   the session on one page (also linked in the schedule above)
    starter/      the project you open for this session
```

- Open the session's `starter/` in your IDE and follow its `README.md`. The starter has `TODO(lab-x.y)`
  markers in the order of the guide.
- Every lab ends with a **Verify** step that you run yourself: a test, a request or a log line.
- Every starter is the previous session, finished. If you fall behind or miss a session, start the next one
  from its starter and you have lost nothing.
- The finished code of every session is on the `solution` branch, in a `solution/` folder beside the starter.

The sessions are added to this repository day by day.
