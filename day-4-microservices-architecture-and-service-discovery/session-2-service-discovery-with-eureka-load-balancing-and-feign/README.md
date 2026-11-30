# D4-S2 · Service discovery with Eureka, load balancing and Feign

**The services find each other through a registry.** Day 4 · Session 2 · 110 minutes · about 95 minutes of
labs · runs: the registry on port 8761, four services on 8081 to 8084, a second catalogue instance on 8091,
MySQL 8.4 in a container on port 3306

<!-- portal:study-notes -->

## 1 · Spring Cloud and the service registry: Eureka Server and `@EnableEurekaServer`

### Fixed addresses, and where they stop working

Until now every service knows the others by an address in its configuration: the catalogue is
`http://localhost:8081`. That is one fixed address per service, and it carries three assumptions that do not
survive production:

| Assumption | What happens to it |
|---|---|
| A service has one instance | Two instances are the minimum for a rolling deployment, and load needs more |
| An instance keeps its address | Containers get a new address at every start; autoscaling adds and removes instances all day |
| Somebody updates the configuration | Every caller of a moved service has to be reconfigured and restarted, in the right order |

The answer is one more level of indirection. A caller knows a **name** (`catalog-service`), and something
answers the question "where is `catalog-service` right now?" at run time. That something is a **service
registry**, and using it is **service discovery**.

### Client-side and server-side discovery

There are two places to put the answer.

```
Client-side discovery                              Server-side discovery

 order-service ──(1) where is catalog?──▶ registry   order-service ──▶ load balancer ──▶ catalog :8081
       │      ◀──(2) :8081 and :8091 ───                              (it asks the     ──▶ catalog :8091
       │                                                               registry, or is
       └──(3) the request, to the one it chose ──▶ catalog :8091       told by the platform)
```

| | Client-side | Server-side |
|---|---|---|
| Who chooses the instance | The caller, with a library | A load balancer or the platform, outside the caller |
| Extra network hop per request | None | One |
| What the caller needs | A registry client and a load-balancing library, in every language you use | Nothing: a stable host name |
| Examples | Eureka with Spring Cloud LoadBalancer, Consul with a client library | A Kubernetes `Service`, an AWS load balancer, a service mesh sidecar |

Today's session is client-side discovery: no request between two services passes through the registry. The
registry is asked *about* instances; the caller then talks to the instance directly. On Kubernetes most teams
use the platform's server-side discovery instead and need no Eureka at all; the ideas of this session
(registration, health, a list that is always a little out of date, a rule that picks an instance) are the
same there, only somebody else implements them.

### Spring Cloud: what it is, and how it relates to Spring Boot

Spring Boot makes **one** application easy to build and run. **Spring Cloud** is a family of projects for the
problems that appear when there are **many** applications that have to work together: finding each other,
sharing configuration, routing, surviving each other's failures. Each project is an ordinary set of Spring
Boot starters and auto-configurations; none of it is a server product you install.

| Problem | Spring Cloud project | Where in this course |
|---|---|---|
| Where is the other service? | Spring Cloud Netflix (Eureka server and client); also Consul, Zookeeper, Kubernetes | Today |
| Which instance gets the request? | Spring Cloud LoadBalancer (part of Spring Cloud Commons) | Today |
| Calling another service declaratively | Spring Cloud OpenFeign | Today |
| What if the other service is slow or down? | Spring Cloud CircuitBreaker with Resilience4j | Day 5 |
| One place for configuration | Spring Cloud Config | Day 5 |
| One entry point | Spring Cloud Gateway | Day 6 |

Underneath them sits **Spring Cloud Commons**: a small set of interfaces (`DiscoveryClient`,
`ServiceRegistry`, `ServiceInstance`, the load-balancer abstractions) that the other projects implement or
use. That layer is why the code you write today does not mention Eureka outside the registry itself: replace
the Eureka starter with the Consul one and the services compile unchanged.

The relation to Spring Boot in three sentences: Spring Cloud is built **on** Spring Boot and cannot be used
without it. It is released **separately**, on its own schedule. And each Spring Cloud release works with
exactly one or two Spring Boot release lines, so the two versions are chosen together, never one at a time.

### Release trains

The Spring Cloud projects have version numbers of their own (Spring Cloud Netflix 5.1, Spring Cloud OpenFeign
5.1, Spring Cloud Gateway something else again). Nobody can be asked to know which of them fit together, so
they are published as a **release train**: one named set of versions that were tested together, and one bill
of materials (BOM) that pins them.

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.springframework.cloud</groupId>
      <artifactId>spring-cloud-dependencies</artifactId>
      <version>2026.0.0</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
```

After that import, a module names a Spring Cloud starter **without a version**, exactly as it names a Spring
Boot starter.

| Train | Name | Spring Boot line |
|---|---|---|
| Hoxton | (the last train with only a name) | 2.2, 2.3 |
| 2020.0 | Ilford | 2.4, 2.5 |
| 2021.0 | Jubilee | 2.6, 2.7 |
| 2022.0 | Kilburn | 3.0, 3.1 |
| 2023.0 | Leyton | 3.2, 3.3 |
| 2024.0 | Moorgate | 3.4 |
| 2025.0 | Northfields | 3.5 |
| 2025.1 | Oakwood | 4.0 |
| 2026.0 | (this course) | the Spring Boot 4 line this course uses, 4.2 |

- The old trains were named after London Underground stations in alphabetical order (Angel, Brixton, …
  Hoxton). Since 2020 the name of a train is its **calendar version**, year first; the station names live on
  as code names.
- The rule that matters: **pick the train from the Spring Boot version**, using the compatibility table on
  the Spring Cloud project page, and change both together when you upgrade. A train on the wrong Boot line
  usually fails at start-up, with a message that says so; sometimes it fails later and less clearly.
- Service releases within a train (`2026.0.1`, `2026.0.2`) are bug fixes and are safe to take.
- Trains also **remove** things. Netflix Ribbon, Hystrix and Zuul left with 2020.0; their replacements are
  Spring Cloud LoadBalancer, Resilience4j and Spring Cloud Gateway. Much material on the web still shows the
  old three; this session and the next two name the old term where you are likely to meet it.

### Eureka Server: a table of leases

Eureka is the registry that Netflix wrote for its own services and published. The server is small: an
in-memory table, a REST API under `/eureka` for services, and a dashboard at `/` for people.

```
CATALOG-SERVICE
    catalog-service:8081   localhost:8081   UP   lease renewed 3 s ago
    catalog-service:8091   localhost:8091   UP   lease renewed 1 s ago
PRICING-SERVICE
    pricing-service:8082   localhost:8082   UP   lease renewed 4 s ago
```

- The first level is the **application** (the service's name, in capitals). The second is the **instance**,
  with an id that is unique within the application.
- An entry is a **lease**: it is valid for a limited time and has to be renewed. Nobody "removes a dead
  instance"; a dead instance stops renewing and its lease runs out. Topic 5 is about how long that takes.
- The table is kept in memory only. A restarted server starts empty and is filled again within one heartbeat
  interval, because every heartbeat from an instance the server does not know is answered with "register
  again".
- The server does not call the services. It never checks whether port 8081 really answers. Everything it
  knows, it was told by the instances themselves.

The whole REST API is four operations, and every Eureka client is a loop around them:

| Operation | Request | Answer |
|---|---|---|
| Register | `POST /eureka/apps/{APP}` with the instance record | `204` |
| Renew (the heartbeat) | `PUT /eureka/apps/{APP}/{instanceId}` | `200`, or `404`: "I do not know you, register" |
| Cancel (the goodbye) | `DELETE /eureka/apps/{APP}/{instanceId}` | `200` |
| Read | `GET /eureka/apps`, `GET /eureka/apps/{APP}` | The registry, as XML unless JSON is asked for |

### What `@EnableEurekaServer` does

```java
@SpringBootApplication
@EnableEurekaServer
public class RegistryApplication {
    public static void main(String[] args) {
        SpringApplication.run(RegistryApplication.class, args);
    }
}
```

That is a complete registry, given `spring-cloud-starter-netflix-eureka-server` on the classpath. The
annotation itself does very little: it imports a configuration class that registers one empty **marker
bean**. The Eureka server's auto-configuration is conditional on that marker
(`@ConditionalOnBean(EurekaServerMarkerConfiguration.Marker.class)`), so the annotation is the switch that
lets the auto-configuration run. It then creates the instance registry, the REST resources under `/eureka`,
the dashboard controller, and the timers for eviction and for the response cache.

This is the `@Enable…` pattern from Day 1 again: an annotation that imports configuration. It is needed here,
and not replaced by "the starter is on the classpath", because the server starter also contains the Eureka
*client*, and a classpath alone could not say which of the two the application is meant to be.

### A server that is also a client

In production there is never one Eureka server: the registry would be a single point of failure for
discovery. Two or three servers run, each configured with the addresses of the others, and they replicate
registrations, renewals and cancellations among themselves. For that, **a Eureka server contains a Eureka
client**: it registers with its peers and fetches their registry at start-up.

A server that stands alone has no peers to talk to, and says so:

```yaml
eureka:
  client:
    register-with-eureka: false     # do not register with a peer
    fetch-registry: false           # do not fetch a peer's registry at start-up
```

Without those two lines a single server spends its life trying to register with itself and logging the
failures.

Eureka chooses availability over consistency. Peers replicate without any agreement protocol; during a
network problem two servers may hold different tables, and each keeps answering with what it has. Clients
keep working from their last copy when no server answers at all. A registry that is briefly wrong is
preferred to a registry that refuses to answer, and every caller is expected to cope with an address that
turns out to be dead. Keep that sentence in mind for topic 5.

## 2 · Eureka clients: registration, heartbeats and `@EnableDiscoveryClient`

### What a Eureka client does, on its own threads

A service becomes a Eureka client by having `spring-cloud-starter-netflix-eureka-client` on its classpath
and knowing where the server is. From then on a library inside the service does four things, none of them on
a request thread:

| When | What | Default interval |
|---|---|---|
| At start-up, once the web server is listening | **Registers**: sends its instance record | once |
| For as long as it lives | **Renews** its lease: the heartbeat | every 30 s |
| For as long as it lives | **Fetches** the registry and keeps a copy in memory (after the first full fetch, only the changes) | every 30 s |
| At a proper shutdown | **Cancels** its lease | once |

Two consequences follow from that table and are easy to miss:

- A service asks **its own copy** when it needs an address. No call to the registry is made per request, so
  the registry is not a bottleneck and not a single point of failure for calls: when it is down, services
  keep calling each other with the copy they have. What stops working is *change*: new instances are not
  found and dead ones are not forgotten.
- The copy is up to one fetch interval old. Every statement about "what the registry knows" has to be
  followed by "and when did this caller last ask?".

### The instance record: name, id, host, port, status

What an instance sends at registration is a small document:

| Field | Comes from | Example |
|---|---|---|
| Application name | `spring.application.name`, upper-cased by Eureka | `CATALOG-SERVICE` |
| Instance id | `eureka.instance.instance-id`; by default host name, application name and port | `catalog-service:8081` |
| Host name, IP address | The machine's own name and address, or `eureka.instance.hostname` / `prefer-ip-address` | `localhost` |
| Port | `server.port` | `8081` |
| Status | `UP`, `DOWN`, `STARTING`, `OUT_OF_SERVICE` | `UP` |
| Lease information | `eureka.instance.lease-renewal-interval-in-seconds` and `lease-expiration-duration-in-seconds` | 30 and 90 |
| Metadata | `eureka.instance.metadata-map.*`: free key-value pairs | `zone=a`, `version=2` |

Three of these deserve care.

- **The application name is the key of everything.** It is what callers write in their URLs. A service
  without `spring.application.name` registers as `UNKNOWN`. Use lower-case names with hyphens; they are also
  host names in URLs, and an underscore is not valid in a host name.
- **The instance id must be unique per instance**, or two instances overwrite each other's lease and the
  registry shows one. Two instances on one machine differ only in their port, so the port belongs in the id.
- **The host name must be reachable by the callers**, not just known to the instance. On a laptop behind a
  VPN the machine's own name often resolves to nothing; in containers it is the container id. That is what
  `eureka.instance.hostname` and `eureka.instance.prefer-ip-address: true` are for.

```yaml
spring:
  application:
    name: shipping-service
eureka:
  client:
    service-url:
      defaultZone: http://registry-1:8761/eureka/,http://registry-2:8761/eureka/
  instance:
    prefer-ip-address: true
    instance-id: ${spring.application.name}:${random.value}
```

`defaultZone` is a list: the client tries the servers in order and stays with one that answers.

### `@EnableDiscoveryClient`: optional today, still worth knowing

```java
@SpringBootApplication
@EnableDiscoveryClient
public class ShippingServiceApplication { }
```

The annotation says: this application takes part in service discovery, with whichever implementation is on
the classpath.

**It is optional.** Since the Edgware release train of 2017, having a discovery starter on the classpath is
enough: the application registers itself and gets a `DiscoveryClient` bean without any annotation. Remove
the annotation and nothing changes.

It is still worth knowing, for four reasons:

1. **You will read it.** It is in most existing code bases and nearly every tutorial, usually without a
   comment, and somebody will ask whether it can go.
2. **It documents an intent.** An application class that says `@EnableDiscoveryClient` tells the reader that
   the service appears in a registry, without making them read the POM.
3. **It has one attribute that does something:** `@EnableDiscoveryClient(autoRegister = false)` gives an
   application that can *look services up* but does not *register itself*. That is right for a batch job or
   a command-line tool. The same switch as a property is
   `spring.cloud.service-registry.auto-registration.enabled=false`.
4. **It is implementation-neutral.** It lives in Spring Cloud Commons, not in the Netflix project. Older
   code has `@EnableEurekaClient` instead, which did the same for Eureka only; that annotation was removed in
   the 2022.0 train, so code that still has it does not compile on Spring Boot 3 or 4. Replace it with
   `@EnableDiscoveryClient` or delete it.

To switch discovery off altogether, for tests or for a run without a registry, the property is
`eureka.client.enabled=false` (or the general `spring.cloud.discovery.enabled=false`).

### `DiscoveryClient`: asking the registry yourself

The abstraction every implementation provides:

```java
@RestController
class WhereIsController {

    private final DiscoveryClient discovery;      // org.springframework.cloud.client.discovery

    WhereIsController(DiscoveryClient discovery) {
        this.discovery = discovery;
    }

    @GetMapping("/where-is/{service}")
    List<URI> whereIs(@PathVariable String service) {
        return discovery.getInstances(service).stream().map(ServiceInstance::getUri).toList();
    }
}
```

`getServices()` lists the names, `getInstances(name)` the instances of one, each a `ServiceInstance` with
host, port, URI and metadata. You rarely call it in application code: picking one instance of the list for
each request is the load balancer's job, and the next topic is about not doing it by hand. `DiscoveryClient`
is for diagnostics, for admin screens and for the frameworks themselves.

(There are two classes called `DiscoveryClient`. The Spring Cloud interface above is the one to inject.
`com.netflix.discovery.DiscoveryClient` is Eureka's own client, which you see in log lines.)

### Registration in the logs

A service that registers says so at start-up, and the registry confirms it:

```
service:   DiscoveryClient_SHIPPING-SERVICE/shipping-service:8090 - registration status: 204
registry:  Registered instance SHIPPING-SERVICE/shipping-service:8090 with status UP (replication=false)
```

And at a proper shutdown:

```
service:   Unregistering application SHIPPING-SERVICE with eureka with status DOWN
registry:  Cancelled instance SHIPPING-SERVICE/shipping-service:8090 (replication=false)
```

No `registration status: 204` in the log of a service means it never reached the registry: wrong address in
`defaultZone` (the path `/eureka/` is part of it), the registry not running, or discovery switched off.

## 3 · Client-side load balancing and configurable load-balancing rules

### The caller chooses

With two instances of the catalogue in the registry, somebody has to decide which one gets the next request.
In client-side load balancing that somebody is a library **inside the calling service**:

```
order-service
┌──────────────────────────────────────────────────────────────┐
│  code:      GET http://catalog-service/api/variants/KURTA-M  │
│                          │                                   │
│  interceptor:  "catalog-service" is not a host, it is a name │
│                          ▼                                   │
│  load balancer:  instances of catalog-service?  ◀── its list, from the local copy of the registry
│                  [localhost:8081, localhost:8091]            │
│                  rule: round robin  →  localhost:8091        │
│                          ▼                                   │
│  request:   GET http://localhost:8091/api/variants/KURTA-M   │──────▶ catalog-service :8091
└──────────────────────────────────────────────────────────────┘
```

No machine stands between the two services. The cost is that every caller balances on its own: ten instances
of the order service each run their own round robin and know nothing of each other's choices. For spreading
load evenly that is good enough; for anything that needs a global view (least connections across all
callers) it is not.

### `@LoadBalanced`: a qualifier that adds an interceptor

Spring's HTTP clients know nothing about service names. Spring Cloud teaches them with one annotation on the
bean that builds or is the client:

```java
@Bean
@LoadBalanced
RestTemplate restTemplate(RestTemplateBuilder builder) {
    return builder.build();
}
```

`@LoadBalanced` is a `@Qualifier`. Spring Cloud collects every bean that carries it and adds an interceptor
to each. For every request the interceptor takes the **host part of the URL**, treats it as a service name,
asks the load balancer for an instance, and rewrites the URL with that instance's host and port before the
request goes out.

| Client | What carries `@LoadBalanced` |
|---|---|
| `RestTemplate` | The `RestTemplate` bean itself |
| `RestClient` | A `RestClient.Builder` bean; every client built from it is balanced |
| `WebClient` | A `WebClient.Builder` bean |
| An `@HttpExchange` interface | Nothing of its own: it is balanced when the client behind its proxy is |
| An OpenFeign client | Nothing: Feign uses the load balancer by itself (topic 4) |

Three things go wrong often enough to name them:

- **A `@LoadBalanced` client cannot call a real host any more.** `http://localhost:8081/…` is looked up as a
  service called `localhost`, which the registry does not have, and the call is answered with `503` by the
  load balancer itself. Keep a second, plain client for addresses outside the registry.
- **`new RestTemplate()` inside a method is not a bean**, so nothing intercepts it, and
  `http://catalog-service` becomes an `UnknownHostException`.
- **Declaring your own `RestClient.Builder` bean makes Spring Boot's own step back**, together with
  everything Boot had put on it (message converters, observation, your customizers). Build yours with Boot's
  `RestClientBuilderConfigurer` to get all of that back, and make it a prototype as Boot's is, so that each
  client that asks for a builder gets one of its own.

### Spring Cloud LoadBalancer: a list supplier and a rule

The library behind the interceptor is **Spring Cloud LoadBalancer**. It has two parts with long names and
simple jobs.

| Part | Job | Default |
|---|---|---|
| `ServiceInstanceListSupplier` | **Which instances are candidates?** Starts from the `DiscoveryClient`, optionally filters (same zone, healthy, a subset) and caches | The instances the `DiscoveryClient` returns, cached for 35 seconds |
| `ReactorLoadBalancer<ServiceInstance>` | **Which of the candidates gets this request?** The load-balancing *rule* | `RoundRobinLoadBalancer` |

For each service name it is asked about, the library creates a small **child application context** that
holds these two beans for that one service. That is what makes per-service configuration possible, and it is
also why the first call to a service is slower than the rest: the child context is built then
(`spring.cloud.loadbalancer.eager-load.clients` builds it at start-up instead).

The cache of the list supplier is one more place where the truth is delayed: for up to
`spring.cloud.loadbalancer.cache.ttl` (35 s by default) the load balancer does not even look at the local
copy of the registry.

### The rules, and how to configure one per service

Two rules ship with the library.

| Rule | How it picks | Use |
|---|---|---|
| `RoundRobinLoadBalancer` | The instances in turn. Each caller starts at a random position | The default, and right for instances that are alike |
| `RandomLoadBalancer` | One at random for every request | The same spread over many requests; no pattern that could fall in step with something else |

**Choosing the rule is done with a bean, per service.** There is no property that says "random". You write a
small class that declares the load balancer, and name it for the service it applies to:

```java
// Deliberately NOT annotated with @Configuration.
public class ShippingLoadBalancerRule {

    @Bean
    ReactorLoadBalancer<ServiceInstance> shippingRule(Environment environment,
                                                      LoadBalancerClientFactory factory) {
        String name = environment.getProperty(LoadBalancerClientFactory.PROPERTY_NAME);
        return new RoundRobinLoadBalancer(
                factory.getLazyProvider(name, ServiceInstanceListSupplier.class), name);
    }
}

@Configuration
@LoadBalancerClient(name = "shipping-service", configuration = ShippingLoadBalancerRule.class)
class ClientsConfiguration { }
```

- `@LoadBalancerClient(name, configuration)` configures **one** called service;
  `@LoadBalancerClients({...})` holds several, and its `defaultConfiguration` attribute applies a class to
  **all** of them.
- The rule class is loaded into the child context of the service it is named for.
  `LoadBalancerClientFactory.PROPERTY_NAME` is a property that exists only there and holds that service's
  name.
- **The rule class must not be a `@Configuration` that component scanning finds.** If it is, its bean lands
  in the main application context and silently becomes the rule for every service.
- A rule of your own is a class that implements `ReactorServiceInstanceLoadBalancer`: one method that
  receives the request and returns an instance. Twenty lines, for example to prefer instances whose metadata
  says `version=2`.

**Choosing the candidates is done with properties.** The other half, the list supplier, has ready-made
variants that are switched on by name, for all services or for one:

```yaml
spring:
  cloud:
    loadbalancer:
      configurations: zone-preference          # for every service
      clients:
        shipping-service:
          configurations: health-check         # for this one only
```

| `configurations` value | Effect |
|---|---|
| `default` | All instances from the registry, cached |
| `zone-preference` | Instances in the caller's own zone (`spring.cloud.loadbalancer.zone`) if there are any, otherwise all |
| `health-check` | The load balancer itself calls each instance's health endpoint on a timer and offers only those that answer |
| `same-instance-preference` | Stay with the instance chosen last time for as long as it is there |
| `request-based-sticky-session` | Follow a cookie that names an instance |
| `weighted` | More requests to instances whose metadata carries a higher `weight` |
| `subset` | Each caller uses only a fixed subset of a large number of instances |

One more property belongs to this topic and gets its own session tomorrow:
`spring.cloud.loadbalancer.retry.*` makes a failed call try again **on another instance**.

### What older material means by "load-balancing rules": Ribbon and `IRule`

Until 2020 the client-side load balancer of Spring Cloud was **Netflix Ribbon**, and its rule was an
interface called `IRule`. Course outlines, interview questions and a great deal of running code still use
those words.

| Ribbon (`IRule`) | Spring Cloud LoadBalancer |
|---|---|
| `RoundRobinRule` | `RoundRobinLoadBalancer` (the default) |
| `RandomRule` | `RandomLoadBalancer` |
| `WeightedResponseTimeRule` | The `weighted` configuration (static weights from metadata, not measured response times) |
| `ZoneAvoidanceRule` (Ribbon's default) | The `zone-preference` configuration |
| `AvailabilityFilteringRule`, `BestAvailableRule` | No direct equivalent: `health-check`, or a circuit breaker around the call |
| `RetryRule` | `spring.cloud.loadbalancer.retry.*` |
| `@RibbonClient(name, configuration)` | `@LoadBalancerClient(name, configuration)` |
| `catalog-service.ribbon.NFLoadBalancerRuleClassName=…` | A bean in the configuration class; no property |

Ribbon went into maintenance at Netflix in 2018 and was removed from Spring Cloud with the 2020.0 train. The
idea is unchanged: a pluggable rule, chosen per called service, on the client side. Any property that starts
with `ribbon.` or `<service>.ribbon.` is ignored by a current application without a warning, which is the
usual way a migrated project loses its timeouts.

### Without Eureka: the same list from properties

The load balancer asks the `DiscoveryClient` abstraction, not Eureka. Spring Cloud Commons contains an
implementation that reads the instances from configuration, the **simple discovery client**:

```yaml
spring:
  cloud:
    discovery:
      client:
        simple:
          instances:
            shipping-service:
              - uri: http://localhost:9101
              - uri: http://localhost:9102
```

It is how the tests of a calling service work without a registry: the Eureka client is switched off with
`eureka.client.enabled=false`, the stand-ins for the other services are listed by name, and the
`@LoadBalanced` clients, the rules and Feign behave exactly as in production. It is also a legitimate way to
run a small fixed installation with client-side load balancing and no registry at all.

## 4 · The Feign proxy: OpenFeign and service discovery with Feign

### An interface that is the client

Yesterday's `@HttpExchange` showed the idea of a declarative client: you write an interface that describes
the HTTP requests, and a proxy does the sending. **OpenFeign** is the library that made that idea popular in
Java, at Netflix, years before Spring had its own. **Spring Cloud OpenFeign** integrates it with Spring: the
interface is described with the Spring MVC annotations you already use on controllers.

```java
@FeignClient(name = "shipping-service")
public interface ShippingClient {

    @GetMapping("/api/shipments/{id}")
    Shipment byId(@PathVariable("id") String id);

    @PostMapping("/api/shipments")
    Shipment create(@RequestBody NewShipment shipment);
}
```

```java
@SpringBootApplication
@EnableFeignClients
public class OrderApplication { }
```

Nothing else. No bean method, no base URL, no builder. `ShippingClient` can be injected anywhere, and
`byId("42")` sends `GET /api/shipments/42` to an instance of `shipping-service`.

### How the proxy is built

"The Feign proxy" is a JDK dynamic proxy, the same mechanism as behind `@HttpExchange`, Spring Data
repositories and `@Transactional` on an interface. What is specific is who builds it and from what.

```
@EnableFeignClients
   └─ imports FeignClientsRegistrar
        └─ scans the packages for interfaces with @FeignClient          (at start-up)
             └─ registers one FeignClientFactoryBean per interface
                  └─ builds, in a child context of this client's own:
                        Contract    reads the annotations of each method      (Spring MVC's, via SpringMvcContract)
                        Encoder     turns a @RequestBody into bytes           (the application's message converters)
                        Decoder     turns the response into the return type   (the same converters)
                        ErrorDecoder turns a 4xx or 5xx into an exception     (default: FeignException)
                        Client      sends the request                         (load-balanced, see below)
                  └─ returns Proxy.newProxyInstance(ShippingClient.class, handler)

a call:  shippingClient.byId("42")
   └─ the handler finds the method's template: GET /api/shipments/{id}
        └─ fills in the arguments, runs the RequestInterceptors
             └─ Client.execute(...)  →  Decoder or ErrorDecoder  →  the return value or an exception
```

Points that follow from the picture:

- **`@EnableFeignClients` is not optional.** Unlike `@EnableDiscoveryClient`, nothing happens without it:
  there is no auto-configuration that scans for `@FeignClient`. It scans the package of the class it is on
  and below; `basePackages` or `clients` name others.
- **The annotations are the controller's, but the reading is stricter.** `@PathVariable("id")` and
  `@RequestParam("q")` should carry their names explicitly: Feign reads the interface by reflection and only
  sees parameter names when the code was compiled with `-parameters`. A parameter without any annotation is
  taken to be the request body.
- **Each client has a child context**, like each load-balanced service. A class named in
  `@FeignClient(configuration = …)` is loaded there and applies to that client alone, with the same warning
  as before: do not make it a scanned `@Configuration`.
- **An error status is an exception.** The default `ErrorDecoder` throws `FeignException` with the status;
  an `ErrorDecoder` of your own turns statuses into your application's exceptions.
- **No answer at all** (connection refused, timeout) is a `RetryableException`. Despite its name it is not
  retried: Spring Cloud configures Feign with `Retryer.NEVER_RETRY`.

### Service discovery with a Feign proxy

The `name` of a `@FeignClient` is a service name in the registry. With Spring Cloud LoadBalancer on the
classpath, the `Client` that Feign uses is a wrapper, `FeignBlockingLoadBalancerClient`. For every call it
asks the load balancer for an instance of that name, puts the instance's host and port into the URL, and
hands the request to the real HTTP client.

So the same machinery as in topic 3 is at work, **the same rule and the same cached list**: a
`@LoadBalancerClient` configuration for `shipping-service` applies to the Feign client for
`shipping-service` too. What Feign adds is that you configure nothing to get there. There is no
`@LoadBalanced` and no URL.

| `@FeignClient(…)` | Where requests go |
|---|---|
| `name = "shipping-service"` | To an instance from the registry, chosen by the load balancer for each call |
| `name = "shipping-service", url = "http://localhost:9101"` | To that address, always. No registry, no load balancing. For external APIs and for some tests |
| `name = "shipping-service", path = "/api"` | As the first, with a prefix for every method |

### Feign beside `@HttpExchange`

Both are interfaces turned into HTTP clients by a proxy. They come from different projects and differ where
that shows.

| | `@HttpExchange` | `@FeignClient` |
|---|---|---|
| Comes from | Spring Framework 6 and later; no extra dependency beyond a Spring HTTP client | Spring Cloud OpenFeign, a separate dependency on the release train |
| Method annotations | `@GetExchange`, `@PostExchange`, … (their own) | `@GetMapping`, `@PostMapping`, … (the controller's) |
| Who creates the proxy | You, in a `@Bean` method, with `HttpServiceProxyFactory` (current Spring versions can also register groups of interfaces for you) | `@EnableFeignClients` finds the interface and registers the bean |
| What sends the request | A `RestClient`, a `WebClient` or a `RestTemplate` that you configure | Feign's own `Client`: the JDK's `HttpURLConnection` by default, Apache HttpClient 5 or the JDK `HttpClient` when configured |
| Where the service is | The base URL of the client behind the proxy | The `name` in the annotation |
| Load balancing | When the builder behind it is `@LoadBalanced` | Built in |
| Timeouts, interceptors, error mapping | Those of the `RestClient` you built: one set of mechanisms for all your clients | Feign's own: `spring.cloud.openfeign.client.config.*`, `feign.RequestInterceptor`, `ErrorDecoder` |
| Reactive | Yes, with a `WebClient` behind it | No |

The last-but-one row has a practical consequence. Whatever your application attaches to its `RestClient`
builders (a correlation id header, an authentication token, metrics) does **not** apply to Feign calls. Feign
needs each of them once more in its own form, and a header that silently stops travelling is the typical bug
of an application that mixes both.

### Timeouts and other configuration of a Feign client

Configuration is per client name, with `default` for all:

```yaml
spring:
  cloud:
    openfeign:
      client:
        config:
          default:
            connect-timeout: 1000        # milliseconds
            read-timeout: 2000
            logger-level: basic          # none, basic, headers, full
          shipping-service:
            read-timeout: 5000
```

- Feign's defaults are a connect timeout of 10 seconds and a read timeout of 60. A caller that waits a
  minute for an answer is itself down for that minute; always set both.
- `logger-level` only has an effect when the logger of the client interface is at `DEBUG`
  (`logging.level.com.example.ShippingClient: debug`).
- Properties win over a `configuration` class by default
  (`spring.cloud.openfeign.client.default-to-properties`).
- A header for every request of every client is a bean of type `feign.RequestInterceptor`.

### Feature-complete: what that means for new code

The Spring Cloud team has declared Spring Cloud OpenFeign **feature-complete**. In their words, the project
gets bug fixes and possibly small community contributions, and no new features; the recommended way forward
is Spring's own HTTP interface clients, `@HttpExchange`.

What that does and does not mean:

- It is **not deprecated and not unsupported**. It is on the current release train, it works with the
  current Spring Boot, and it will be maintained. Code that uses Feign has no deadline.
- It **will not follow new developments**: what Spring adds to `RestClient` and to HTTP interface clients
  from here on (new configuration models, API versioning, improved observability) arrives there and not in
  Feign.
- **For new code, prefer `@HttpExchange` with a `@LoadBalanced` builder.** It needs no extra dependency, it
  shares interceptors, timeouts and error handling with every other `RestClient` in the application, and it
  is where the work goes.
- **Learn Feign anyway**, because you will read far more Feign than you write: it has been the standard
  declarative client of Spring microservices for close to ten years. Migrating an existing client is
  mechanical (the interfaces look alike) and can be done one client at a time; nothing forces it.

## 5 · Fault tolerance, first contact: leases, caches and self-preservation

### "UP" means "sent a heartbeat", nothing more

A heartbeat is sent by a timer thread inside the instance. It proves that the process is alive and can reach
the registry. It does **not** prove that the instance can serve a request: its connection pool may be
exhausted, its database gone, every request thread stuck. By default the status in Eureka is `UP` for as long
as heartbeats arrive.

Two refinements exist. `eureka.client.healthcheck.enabled: true` makes the instance report its own Actuator
health as its Eureka status, so that an instance whose health is `DOWN` is registered as `DOWN` and callers
skip it. And the load balancer's `health-check` configuration (topic 3) makes each *caller* probe the
instances. Both help, and neither changes the basic fact of this topic: the registry learns of a death late.

### Lease renewal, expiry and eviction

An instance that shuts down properly cancels its lease and is gone from the registry at once. An instance
that crashes, loses its network or is killed says nothing. For that case there is the lease:

| Step | Property | Default |
|---|---|---|
| The instance renews its lease | `eureka.instance.lease-renewal-interval-in-seconds` (on the instance) | every 30 s |
| A lease that was not renewed for this long has expired | `eureka.instance.lease-expiration-duration-in-seconds` (on the instance, sent to the server at registration) | 90 s |
| The server looks for expired leases and removes them (**eviction**) | `eureka.server.eviction-interval-timer-in-ms` | every 60 s |

Three missed heartbeats, then the next run of the eviction timer: that is the design.

One detail is not in any table of properties. Eureka's server counts a lease as expired only after **twice**
the configured duration since the last heartbeat. It is a long-standing quirk in the class `Lease`, admitted
in a comment in its source and left as it is because too many installations rely on the timing. With the
default of 90 seconds an instance is evicted about three minutes after its last heartbeat; with 15 seconds
configured, after about thirty.

### Every hop has a cache: why a dead instance keeps receiving calls

The eviction is not the end. The news then has to travel to every caller, through three more caches:

```
 the instance dies
        │   no more heartbeats
        ▼
 (1)(2) the lease expires ....................... 2 × lease-expiration-duration
        ▼
 (3)    the eviction timer runs ................. eviction-interval-timer-in-ms
        ▼   the instance is out of the registry
 (4)    the server's response cache is refreshed  response-cache-update-interval-ms
        ▼   GET /eureka/apps no longer lists it
 (5)    the caller fetches the registry ......... registry-fetch-interval-seconds
        ▼   the caller's local copy no longer has it
 (6)    the load balancer's list expires ........ spring.cloud.loadbalancer.cache.ttl
        ▼
 the caller stops choosing the dead instance
```

| # | What | Property | Where | Default | In this course |
|---|---|---|---|---|---|
| 1 | A heartbeat every … | `eureka.instance.lease-renewal-interval-in-seconds` | each service | 30 s | 5 s |
| 2 | A lease without a heartbeat expires after … (twice that, in effect) | `eureka.instance.lease-expiration-duration-in-seconds` | each service | 90 s | 15 s |
| 3 | The eviction timer runs every … | `eureka.server.eviction-interval-timer-in-ms` | registry | 60 s | 5 s |
| 4 | `GET /eureka/apps` is answered from a copy refreshed every … | `eureka.server.response-cache-update-interval-ms` | registry | 30 s | 3 s |
| 5 | A client fetches the registry every … | `eureka.client.registry-fetch-interval-seconds` | each service | 30 s | 5 s |
| 6 | The load balancer keeps its list of instances for … | `spring.cloud.loadbalancer.cache.ttl` | each caller | 35 s | 5 s |

Add the defaults up: 180 seconds until the lease has expired, up to 60 for the eviction timer, up to 30, 30
and 35 for the three caches. **With the defaults, a crashed instance can keep receiving its share of the
requests for three to five and a half minutes.** During that time the load balancer hands it every second
request (with two instances), and every one of those fails.

This course shortens all six so that the mechanism can be watched in a lab: about thirty seconds to the
eviction, about forty until the callers have noticed. The shortened values cost six times the heartbeats and
registry fetches. For five instances that is nothing; for five thousand it is a real load on the registry,
which is why the defaults are what they are. In production, shorten with care and never to classroom values.

A proper shutdown skips steps 1 to 3 and still pays for 4 to 6: even after a goodbye, callers keep the
instance for up to a minute and a half with the defaults. Rolling deployments deal with that by keeping the
old instance serving for a while after it has deregistered.

### Self-preservation

Imagine the network between the registry and half of the instances breaks for two minutes. The instances are
fine and are serving their callers; only their heartbeats do not arrive. A registry that follows the rules
above evicts half the system, and every caller that fetches the registry afterwards loses instances that
were working. The cure would be worse than the disease.

Eureka's protection against this is **self-preservation**, and it is on by default:

- The server works out how many renewals per minute it should be receiving: the number of registered
  instances (plus one) times the renewals each should send in a minute.
- It compares the renewals that actually arrived in the last minute with **85%** of that expectation
  (`eureka.server.renewal-percent-threshold`).
- When fewer arrive, it concludes that *the network* is at fault, not the instances, and **stops evicting
  anybody** until the renewals recover. The dashboard then shows, in red, "EMERGENCY! EUREKA MAY BE
  INCORRECTLY CLAIMING INSTANCES ARE UP WHEN THEY'RE NOT". That text appears only once the registry has run
  for five minutes (`eureka.server.wait-time-in-ms-when-sync-empty`); before that the dashboard shows no
  warning at all.

| Dashboard line | Meaning |
|---|---|
| `Renews threshold` | 85% of the renewals per minute the server expects |
| `Renews (last min)` | What actually arrived |
| `Lease expiration enabled` | `true`: expired leases are evicted. `false`: self-preservation is active and nobody is evicted |

The reasoning is sound for a data centre. Of five hundred instances, one dead instance is noise and is
evicted normally; a sudden loss of a fifth of all heartbeats really is far more likely a network partition
than a hundred simultaneous crashes. It is unsound for a small system: with five instances one dead instance
**is** a fifth of all heartbeats, the server concludes "network problem", and the dead instance stays
registered for ever.

So for a small or a demonstration system there are two honest choices: switch self-preservation off
(`eureka.server.enable-self-preservation: false`), as this course does by default, or leave it on and know
that a crash will not be noticed by the registry. For it to work as intended at all, the server has to be
told how often clients renew when that is not every 30 seconds
(`eureka.server.expected-client-renewal-interval-seconds`), or its arithmetic is wrong from the start.

Either way the conclusion for the caller is the same, and it is the registry's own design statement: **the
registry may list instances that are dead, and the caller has to cope.**

### A goodbye and a crash, side by side

| | Stopped properly (`SIGTERM`, Ctrl+C, a deployment) | Crashed (`kill -9`, power, network) |
|---|---|---|
| What the instance does | Sets its status to `DOWN`, sends `DELETE` (cancel) | Nothing |
| The registry | Removes it at once | Waits for the lease to expire, then for the eviction timer; with self-preservation active, does not remove it at all |
| The callers | Notice after the response cache, their next fetch and the load balancer's cache | The same three, afterwards |
| Requests in flight | Finish, when graceful shutdown is on (Spring Boot's default) | Are lost |

### What discovery protects against, and what it does not

| Situation | Does discovery help? |
|---|---|
| An instance gets a new address or port | **Yes.** Nobody is reconfigured |
| A second instance is added | **Yes.** Callers find it within a fetch interval and a cache lifetime |
| An instance is stopped for a deployment | **Mostly.** It leaves the registry at once; callers still send it requests for a few seconds to a minute and a half |
| An instance crashes | **Eventually.** Until the news has arrived, every request that the rule gives to it fails |
| An instance is alive and slow, or alive and answering `500` | **No.** It sends heartbeats and stays `UP`; it keeps getting its share |
| Every instance of a service is down | **No.** The load balancer has nobody to choose and answers `503` itself |
| The called service is overloaded | **No.** Round robin spreads load evenly, including onto instances that are drowning |
| The registry is down | **Partly.** Existing callers work from their copy; nothing new is learnt, and a caller that starts now knows nobody |

Discovery answers "where?". It does not answer "what do I do when the answer was wrong, or the instance is
slow, or the call fails?". Those answers live in the caller, and they are the subject of the next session:

| Protection | What it does about the dead instance of this topic |
|---|---|
| A **timeout** | Bounds how long each doomed call takes. (A refused connection fails fast; a machine that vanished from the network does not) |
| A **retry on the next instance** | The caller's request succeeds on the second attempt, and the customer notices nothing. Only safe for requests that may be repeated |
| A **circuit breaker** | Stops sending requests to something that keeps failing, and gives it time |
| A **fallback** | An answer of lower quality instead of an error |

## Interview questions

1. **What is Spring Cloud, and how does it relate to Spring Boot?**
   A family of projects for systems of many services: discovery, load balancing, configuration, gateway,
   circuit breakers. Each is a set of Spring Boot starters and auto-configurations. It is built on Spring
   Boot, released separately, and each release works with specific Spring Boot lines.

2. **What is a release train?**
   A named, tested set of versions of all Spring Cloud projects (`2025.0`, `2026.0`; formerly `Hoxton`,
   `Greenwich`), pinned by the `spring-cloud-dependencies` BOM. You import the BOM once, name starters
   without versions, and pick the train that matches your Spring Boot version.

3. **What is service discovery, and what are its two styles?**
   Finding the network location of a service by its name at run time. Client-side: the caller asks a
   registry and chooses an instance itself (Eureka with Spring Cloud LoadBalancer). Server-side: the caller
   uses a stable name and a load balancer or the platform chooses (a Kubernetes `Service`).

4. **What does a Eureka server store, and where?**
   A table of applications and their instances, each entry a lease that must be renewed, in memory.
   A restarted server starts empty and is refilled by the clients' next heartbeats.

5. **What does `@EnableEurekaServer` do?**
   It imports a marker bean on which the Eureka server's auto-configuration is conditional. With it, the
   application gets the registry, its REST API under `/eureka` and the dashboard.

6. **Why does a stand-alone Eureka server set `register-with-eureka` and `fetch-registry` to `false`?**
   A Eureka server contains a client, meant for registering with peer servers and copying their registry.
   A single server has no peers and would otherwise keep trying to register with itself.

7. **Which four things does a Eureka client do?**
   It registers at start-up, renews its lease with a heartbeat (30 s by default), fetches the registry into
   a local copy (30 s by default), and cancels its lease at a proper shutdown.

8. **Is `@EnableDiscoveryClient` required?**
   No, not since the Edgware train: the discovery starter on the classpath is enough. It still documents
   the intent, it is implementation-neutral, and `autoRegister = false` gives a client that looks services
   up without registering. `@EnableEurekaClient`, its Eureka-only predecessor, has been removed.

9. **Does every call to another service go through the registry?**
   No. The caller keeps a copy of the registry and asks that. The registry is asked about instances, on a
   timer; requests go directly from instance to instance. That is why services keep working when the
   registry is down.

10. **What does `@LoadBalanced` do?**
    It marks a `RestTemplate`, `RestClient.Builder` or `WebClient.Builder` bean. Spring Cloud adds an
    interceptor that treats the host of each request URL as a service name, asks the load balancer for an
    instance and rewrites the URL.

11. **Which load-balancing rules does Spring Cloud LoadBalancer have, and how do you change the rule for one
    service?**
    `RoundRobinLoadBalancer` (default) and `RandomLoadBalancer`; a custom one implements
    `ReactorServiceInstanceLoadBalancer`. A class that declares the `ReactorLoadBalancer` bean is named in
    `@LoadBalancerClient(name = "…", configuration = …)`. The class must not be a scanned `@Configuration`.

12. **Somebody asks you about Ribbon's `IRule`. What do you say?**
    Ribbon was the client-side load balancer of Spring Cloud until the 2020.0 train removed it; `IRule` was
    its pluggable rule (`RoundRobinRule`, `RandomRule`, `WeightedResponseTimeRule`, `ZoneAvoidanceRule`).
    Spring Cloud LoadBalancer replaced it, with the same idea and different class names; `ribbon.*`
    properties are ignored today.

13. **How does a Feign client get its implementation?**
    `@EnableFeignClients` scans for interfaces with `@FeignClient` and registers a factory bean for each.
    The factory builds a JDK dynamic proxy whose handler turns a method call into an HTTP request, using a
    contract that reads the Spring MVC annotations, an encoder, a decoder, an error decoder and a client.

14. **How does a Feign client find the service?**
    Its `name` is a service name. With Spring Cloud LoadBalancer present, Feign's client is wrapped in a
    load-balancing client that asks for an instance of that name for every call. With `url` set, the call
    goes to that address and discovery is not used.

15. **`@FeignClient` or `@HttpExchange` for a new service?**
    `@HttpExchange` with a `@LoadBalanced` builder. Spring Cloud OpenFeign is feature-complete: maintained,
    not extended. Feign is still everywhere in existing code and needs no urgent migration.

16. **Your `RestClient` calls carry a correlation id header, your Feign calls do not. Why?**
    Feign does not use `RestClient`, so its interceptors and customizers do not apply. Feign needs a
    `feign.RequestInterceptor` bean of its own.

17. **How does Eureka notice that an instance has crashed, and how long does it take with the defaults?**
    It notices missing heartbeats: the lease expires (configured 90 s, in effect about 180), then the
    eviction timer (every 60 s) removes the instance. Callers learn of it through the response cache (30 s),
    their own registry fetch (30 s) and the load balancer's cache (35 s): three to five and a half minutes
    in all.

18. **What is self-preservation?**
    When the renewals received in the last minute fall below 85% of what the server expects, it assumes a
    network problem and stops evicting instances. It protects a large system from emptying its registry
    during a partition, and it makes a small system keep dead instances for ever.

19. **An instance is `UP` in Eureka and every request to it fails. How can that be?**
    `UP` only means that heartbeats arrive, and they are sent by a timer thread that has nothing to do with
    serving requests. Or the instance is dead and has not been evicted, or the caller's copy is old.

20. **What does service discovery not protect against?**
    The time between a crash and the callers knowing; slow or failing instances that still send heartbeats;
    all instances being down; overload. Those need timeouts, retries on another instance, circuit breakers
    and fallbacks in the caller.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

ShopCentral with a registry. The four services do what they did this morning, and behind them:

- A new application, `discovery-server`, is a Eureka registry on port 8761 with a dashboard.
- catalog-service, pricing-service, inventory-service and order-service register themselves there at
  start-up, renew their leases every five seconds, and say goodbye when they are stopped.
- order-service no longer has an address of any other service in its configuration. It calls
  `http://catalog-service`, `http://pricing-service` and `http://inventory-service`, and a client-side load
  balancer puts an instance in place of the name for every request.
- A second instance of the catalogue runs on port 8091, and order-service's calls alternate between the two.
  Calls to pricing-service are spread by a rule you configured: random instead of round robin.
- The checkout looks SKUs up through an OpenFeign client that knows the catalogue only by its name.
- You have killed an instance and measured how long the system kept sending requests to it, with and without
  Eureka's self-preservation.

Nothing protects the callers yet during that time. That is tomorrow.

## Feature brief

**As** the team that runs ShopCentral, **we want** the services to find each other by name through a
registry, **so that** we can run more than one instance of a service, move or restart an instance without
reconfiguring its callers, and have a crashed instance leave the rotation without anybody editing a file.

Acceptance criteria:

1. `./mvnw verify` is green with **230 tests, none skipped**: 17 in the starter, 8 in discovery-server, 109
   in catalog-service, 24 in pricing-service, 12 in inventory-service, 60 in order-service.
2. `http://localhost:8761/` shows four applications, and `CATALOG-SERVICE` with two instances once the second
   one is started.
3. `order-service/src/main/resources/application.yml` contains no host and no port of another service.
4. `GET http://localhost:8083/api/diagnostics/catalog-instances?calls=6` answers with the two catalogue
   instances in turn, and so does the same request with `&client=feign`.
5. A checkout (`POST /api/orders`) is `201`, and its request id is in the logs of both catalogue instances.
6. The load balancer for `pricing-service` is a `RandomLoadBalancer`; the one for `catalog-service` is the
   default.
7. After one catalogue instance is killed, calls stop failing by themselves in under a minute. You can say
   which six settings that minute is made of.

How you work: a copy of the starter (or a branch), a green build after every lab, a commit after every lab if
you use Git.

## Before the session

**You need** JDK 17 or newer, your IDE, and a running Docker engine with the `mysql:8.4` image, as installed
with the course's [set-up guide](../../SETUP.md).

**Stop this morning's system first** (`./stop.sh` or `stop.cmd` in the morning's copy). A service still
running on its port answers the run script's health check in place of the new one, so the script reports it
as up while the new one has failed with `Port … was already in use`.

**Open the starter.** Copy this session's `starter/` folder to a place of your own **inside your home
directory** (Colima and Rancher Desktop share only that with containers), and open the copy in your IDE as a
Maven project. The starter is the previous session, finished, plus some code that is not today's lesson.

In zsh (the macOS terminal), put addresses with `?` in quotes when you use `curl`:
`curl "http://localhost:8083/api/diagnostics/catalog-instances?calls=6"`. Without the quotes zsh answers
`no matches found`.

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
| Run one test class | `./mvnw test -pl order-service -am -Dtest=LoadBalancingTest -Dsurefire.failIfNoSpecifiedTests=false` | `.\mvnw.cmd test -pl order-service -am "-Dtest=LoadBalancingTest" "-Dsurefire.failIfNoSpecifiedTests=false"` |
| Build the JARs without tests | `./mvnw -q package -DskipTests` | `.\mvnw.cmd -q package -DskipTests` |
| Start the registry and the four services | `./run.sh` | `.\run.cmd` |
| Build again, then start | `./stop.sh` then `./run.sh --build` | `.\stop.cmd` then `.\run.cmd --build` |
| Start a second catalogue instance | `./second-catalog.sh` | `.\second-catalog.cmd` |
| Kill it without a goodbye | `./second-catalog.sh --kill` | `.\second-catalog.cmd --kill` |
| Stop everything except MySQL | `./stop.sh` | `.\stop.cmd` |

`-pl order-service -am` builds one module and the modules it needs; the last option keeps Maven from
complaining that those other modules have no test of that name. For a test in the registry the module is
`discovery-server`. Running a test class from your IDE is equivalent and quicker. In PowerShell, put every
`-D…` argument that contains a dot in double quotes.

**Run the first build.** The tests start a MySQL container of their own, so they need Docker but not the
Compose container. The first build of today also downloads the Spring Cloud libraries (Eureka, the load
balancer, OpenFeign), which earlier days did not use: do it before the session, with a network. Expected,
after about a minute and a half once the libraries are there:

```
[INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
[WARNING] Tests run: 8, Failures: 0, Errors: 0, Skipped: 8
[INFO] Tests run: 109, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0
[WARNING] Tests run: 60, Failures: 0, Errors: 0, Skipped: 11
[INFO] BUILD SUCCESS
```

The 19 skipped tests are today's work: four test classes carry `@Disabled("enable in Lab N")`, on the class
or on single tests, and each lab's Verify removes some.

**How the system is run today.** Six JVMs is too many to start one by one every time, so there are scripts.

- `run.sh` / `run.cmd` build the JARs if they are missing, start MySQL, start the registry and wait for it,
  then start the four services and wait until each answers its health endpoint. Logs go to `logs/`. A service
  that is already running is left alone. **In the starter as shipped, the registry is not a registry yet and
  does not start: the scripts work from the end of Lab 1.**
- After a change to the code: **stop first, then `--build`**. A JAR that is running cannot be replaced on
  Windows, and on macOS and Linux the script would find the old process and leave it alone.
- `stop.sh` stops the services first, waits until they are gone, then stops the registry, so that each
  service can cancel its lease. `stop.cmd` ends all of them at once.
- **By hand**, without any script: build the JARs once, then one terminal per application, the registry
  first.

  ```
  ./mvnw -q package -DskipTests                               (Windows: .\mvnw.cmd -q package -DskipTests)

  terminal 1:   java -Xmx256m -jar discovery-server/target/discovery-server.jar
  terminal 2:   java -Xmx256m -jar catalog-service/target/catalog-service.jar
  terminal 3:   java -Xmx256m -jar pricing-service/target/pricing-service.jar
  terminal 4:   java -Xmx256m -jar inventory-service/target/inventory-service.jar
  terminal 5:   java -Xmx256m -jar order-service/target/order-service.jar
  terminal 6:   java -Xmx256m -jar catalog-service/target/catalog-service.jar --server.port=8091      (from Lab 3)
  ```

  Stop one with Ctrl+C in its terminal. The services are started from JARs, not with `spring-boot:run`: in a
  build of several modules that goal also runs in the parent and in the two library modules, which have no
  `main` class, and fails there.
- **The Windows scripts have not been run on a Windows machine by the authors.** If `run.cmd`,
  `second-catalog.cmd` or `stop.cmd` misbehaves on yours, use the by-hand way; every lab says how.

**Memory.** Each JVM is started with `-Xmx256m`, a heap of at most 256 MB; that is the scripts' default and
can be changed with the variable `JVM_ARGS`. Measured with everything running: 190 to 250 MB per process,
about 1.5 GB for the six, beside MySQL's container, the IDE and the browser. On a laptop with 8 GB, close
what you do not need before Lab 2.

**Ports and other settings.** Every port can be set from the environment, and the tests are not affected by
any of it.

| Variable | Default | Read by |
|---|---|---|
| `MYSQL_PORT` | 3306 | `compose.yaml` (the port published on your machine) and the four services |
| `DISCOVERY_PORT` | 8761 | discovery-server, and the four services to find it |
| `CATALOG_PORT`, `PRICING_PORT`, `ORDER_PORT`, `INVENTORY_PORT` | 8081, 8082, 8083, 8084 | each service, for its own port |
| `CATALOG2_PORT` | 8091 | `second-catalog.sh` / `.cmd` |
| `EUREKA_SELF_PRESERVATION` | `false` | discovery-server (Lab 5) |
| `JVM_ARGS` | `-Xmx256m` | the scripts: options for every JVM they start |
| `MYSQL_HOST`, `MYSQL_USER`, `MYSQL_PASSWORD` | `localhost`, `shopcentral`, `shopcentral` | the services; the last two also `compose.yaml` |

```
macOS, Linux:    export MYSQL_PORT=13306 DISCOVERY_PORT=18761 CATALOG_PORT=18081
                 ./run.sh

PowerShell:      $env:MYSQL_PORT=13306; $env:DISCOVERY_PORT=18761; $env:CATALOG_PORT=18081
                 .\run.cmd
```

Set them **once per terminal window, in every terminal you use**: `second-catalog` and a `java -jar` typed by
hand read them from their own terminal, not from the one `run` was started in. With other ports, change the
`@host` and `@registry` lines at the top of the files in the `http/` folders and the `…Url` variables of the
Postman environment.

**What is already there.** So that the labs stay on today's subject, the starter has:

- The module `discovery-server`: its POM with the Eureka server starter, an application class that is not a
  registry yet, and its two test classes.
- `run`, `stop` and `second-catalog` scripts that know the registry.
- The `eureka:` block in the `application.yml` of pricing-service, inventory-service and order-service. It is
  the same in all four services; you write it once, for the catalogue.
- In `shopcentral-starter`: `ServedByFilter`, which adds the header `X-Served-By: catalog-service:8081` to
  every answer of every service, and the request id for Feign calls.
- In order-service: the two dependencies for the load balancer and for OpenFeign in the POM (the disabled
  tests need them to compile), the route `GET /api/diagnostics/catalog-instances` that makes the load
  balancer visible, the error mapping of the Feign client (`CatalogFeignConfiguration`), and the switch
  between the two adapters for the SKU lookup.
- In the tests: `eureka.client.enabled=false` on every service's test annotation, because no registry runs
  during `./mvnw verify`.
- `docs/discovery.md`: every setting of today with its default, and timings measured on one laptop.

**Finding your way.** The starter has `TODO(lab-x.y)` comments, x the lab and y the step. IntelliJ IDEA lists
them under *View → Tool Windows → TODO*; in VS Code search for `TODO(lab-`. Reload the Maven project in the
IDE after every change to a POM.

**For the trainer: the clock.** Lab minutes include the few minutes of teaching from the study notes that
open each lab.

| Time | Block |
|---|---|
| 11:40 | Opening: three fixed addresses in order-service, the feature brief (5) |
| 11:45 | Lab 1 (15) |
| 12:00 | Lab 2 (15) |
| 12:15 | Lab 3 (25) |
| 12:40 | **Break.** `./mvnw verify` is green, two catalogue instances are running |
| 12:55 | Lab 4 (20) |
| 13:15 | Lab 5 (20) |
| 13:35 | Ship it and wrap-up (10) |
| 13:45 | The day's checkpoint |

The break comes 60 minutes into the session, at the end of Lab 3. If the room is behind at 12:30, do steps 1
to 5 of Lab 3, the restart and the alternating request before the break, and steps 6 to 8 (the rule for
pricing-service and the test) after it: the test class is still disabled until then, so the build is green
either way. In Lab 5, the second half (self-preservation switched on) can be done on the trainer's screen
alone if time is short.

## Lab 1 · The discovery server with `@EnableEurekaServer` (15 min)

### Problem

Open `order-service/src/main/resources/application.yml` and find `shopcentral.clients`. Three addresses:
`http://localhost:8081`, `http://localhost:8082`, `http://localhost:8084`. One fixed address per service
means one instance per service, and a restart of order-service whenever another service moves. Before any
service can ask "where is the catalogue?", something has to exist that knows the answer.

### Concept

Spring Cloud is the family of Spring Boot starters for systems of several services; its versions come from
one BOM, the release train. A Eureka server is a table of leases kept in memory, with a REST API under
`/eureka` and a dashboard. `@EnableEurekaServer` is the switch that lets its auto-configuration run. Recap in
[Study notes §1 · Spring Cloud and the service registry](#1--spring-cloud-and-the-service-registry-eureka-server-and-enableeurekaserver).

### Steps

Read first. In the parent `pom.xml`, find `spring-cloud.version` and the import of
`spring-cloud-dependencies`: the release train has been there since Day 1 and nothing has used it until now.
In `discovery-server/pom.xml`, find `spring-cloud-starter-netflix-eureka-server`: no version, because the BOM
has it.

1. **`TODO(lab-1.1)` The annotation.** In
   `discovery-server/src/main/java/com/shopcentral/discovery/DiscoveryServerApplication.java`, replace the
   TODO comment with the annotation and add its import:

   ```java
   import org.springframework.cloud.netflix.eureka.server.EnableEurekaServer;

   @EnableEurekaServer
   ```

2. **`TODO(lab-1.2)` The configuration.** In `discovery-server/src/main/resources/application.yml`, replace
   the TODO comment (two lines) with:

   ```yaml
   eureka:
     instance:
       hostname: localhost
     client:
       # A Eureka server is also a Eureka client. This one stands alone.
       register-with-eureka: false
       fetch-registry: false
       service-url:
         defaultZone: http://localhost:${server.port}/eureka/
     server:
       # Shortened for a classroom. Eureka's defaults: 60000, 30000 and 30.
       eviction-interval-timer-in-ms: 5000
       response-cache-update-interval-ms: 3000
       expected-client-renewal-interval-seconds: 5
       # Eureka's default: true.
       enable-self-preservation: ${EUREKA_SELF_PRESERVATION:false}
       renewal-percent-threshold: 0.85
   ```

   The first half says that this server has no peers. The second half is about Lab 5: how often the server
   looks for expired leases, how old its answers may be, how often it expects heartbeats, and whether it
   protects itself. Type it now and leave the meaning for then.

3. **Enable the test.** In
   `discovery-server/src/test/java/com/shopcentral/discovery/DiscoveryServerTest.java`, delete the line
   `@Disabled("enable in Lab 1")` above the class. Leave the three `@Disabled("enable in Lab 5")` lines
   further down.

### Verify

Run `DiscoveryServerTest`, from the IDE or with:

```
./mvnw test -pl discovery-server -am -Dtest=DiscoveryServerTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[WARNING] Tests run: 7, Failures: 0, Errors: 0, Skipped: 3, Time elapsed: 4.338 s -- in com.shopcentral.discovery.DiscoveryServerTest
[INFO] BUILD SUCCESS
```

Read the four tests that ran. They drive the registry with nothing but HTTP: a `POST` registers an instance,
a `PUT` is a heartbeat, and a `PUT` for an instance the registry does not know is answered `404`.

Now start it for real:

```
./mvnw -q package -DskipTests                               (Windows: .\mvnw.cmd -q package -DskipTests)
java -Xmx256m -jar discovery-server/target/discovery-server.jar
```

```
… e.s.EurekaServerInitializerConfiguration : Started Eureka Server
… o.s.boot.tomcat.TomcatWebServer          : Tomcat started on port 8761 (http) with context path '/'
… c.s.d.DiscoveryServerApplication         : Started DiscoveryServerApplication in 4.145 seconds
```

Open `http://localhost:8761/` in a browser. The dashboard says **No instances available** under "Instances
currently registered with Eureka", and in red "THE SELF PRESERVATION MODE IS TURNED OFF." Then ask the way a
service asks, with the first request of `discovery-server/http/registry.http` or:

```
curl -H "Accept: application/json" http://localhost:8761/eureka/apps
```

```
{"applications":{"versions__delta":"1","apps__hashcode":"","application":[]}}
```

An empty registry. Stop it with Ctrl+C; from the next lab the scripts start it.

### Watch out

- **The annotation forgotten:** the application does not start, and the message does not name the cause:
  `No qualifying bean of type 'com.netflix.discovery.shared.transport.jersey.TransportClientFactories<?>'`.
  Without the annotation only the Eureka *client* inside the server starter is configured, and it lacks a
  part that the server would have brought. This is also what happens to `./run.sh` in the starter as shipped.
- **`register-with-eureka` and `fetch-registry` left out:** the server starts, registers *itself* as
  `DISCOVERY-SERVER`, and logs `Connection refused` at start-up, when it tries to fetch a registry from a
  server that is not listening yet: itself.
- **`defaultZone` is a map key written in camel case**, and the only one. `default-zone` is silently
  ignored. The path `/eureka/` is part of the address.
- **Port 8761 is taken:** `DISCOVERY_PORT=18761` in every terminal of today (PowerShell:
  `$env:DISCOVERY_PORT=18761`). The services read the same variable to find the registry.
- A browser shows `http://localhost:8761/eureka/apps` as XML. That is Eureka's default format; the services
  ask for JSON.

### Challenge

With the registry running, send the fourth request of `registry.http`, the heartbeat for an instance that
never registered:

```
PUT http://localhost:8761/eureka/apps/CATALOG-SERVICE/catalog-service:8081
```

It is answered `404`, and the registry's log says `Not Found (Renew): CATALOG-SERVICE - catalog-service:8081`.
What does a real Eureka client do when its heartbeat gets that answer, and why does that make a registry
that keeps its table only in memory acceptable? (Lab 2's challenge shows it.)

### In the real world

Nobody runs one Eureka server. Two or three, in different availability zones, each with the others in
`defaultZone` and `register-with-eureka: true`, replicate to each other, and the services list all of them.
The registry is also the first thing to secure: anybody who can `POST` to it can register an instance of
`pricing-service` and receive its traffic, so in production it sits behind authentication or on a network
only the services can reach. And many teams have no Eureka at all, because their platform is the registry:
on Kubernetes a `Service` gives every set of pods a stable name, and Spring Cloud Kubernetes implements the
same `DiscoveryClient` interface on top of it.

## Lab 2 · Eureka clients: services register with `@EnableDiscoveryClient` (15 min)

### Problem

The registry is running and empty. Nothing tells it that a catalogue exists on port 8081, and nothing would
tell it when that catalogue stops.

### Concept

A Eureka client is a library inside each service. It registers the instance under
`spring.application.name`, renews its lease with a heartbeat, keeps a local copy of the registry, and cancels
the lease at a proper shutdown. The starter on the classpath is enough to switch it on;
`@EnableDiscoveryClient` is optional and says the same in the code. Recap in
[Study notes §2 · Eureka clients](#2--eureka-clients-registration-heartbeats-and-enablediscoveryclient).

### Steps

1. **`TODO(lab-2.1)` The dependency, four times.** In `catalog-service/pom.xml`, `pricing-service/pom.xml`,
   `inventory-service/pom.xml` and `order-service/pom.xml`, replace the TODO comment with:

   ```xml
       <dependency>
         <groupId>org.springframework.cloud</groupId>
         <artifactId>spring-cloud-starter-netflix-eureka-client</artifactId>
       </dependency>
   ```

   Reload the Maven project in your IDE.

2. **`TODO(lab-2.2)` The annotation, four times.** In `CatalogServiceApplication`,
   `PricingServiceApplication`, `InventoryServiceApplication` and `OrderServiceApplication`, replace the TODO
   comment with the annotation and add its import:

   ```java
   import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

   @EnableDiscoveryClient
   ```

   In `OrderServiceApplication`, leave the `TODO(lab-4.1)` line.

3. **`TODO(lab-2.3)` The configuration, once.** In `catalog-service/src/main/resources/application.yml`,
   replace the TODO comment (two lines) with:

   ```yaml
   eureka:
     client:
       service-url:
         defaultZone: http://localhost:${DISCOVERY_PORT:8761}/eureka/
       # Eureka's default: 30.
       registry-fetch-interval-seconds: 5
     instance:
       hostname: localhost
       instance-id: ${spring.application.name}:${server.port}
       # Eureka's defaults: 30 and 90.
       lease-renewal-interval-in-seconds: 5
       lease-expiration-duration-in-seconds: 15
   ```

   Then open the same block in `pricing-service/src/main/resources/application.yml`, which was already
   there, and read its comments. `hostname: localhost` is for laptops, whose own name often does not resolve
   behind a VPN. The instance id contains the port because two instances on one machine differ in nothing
   else.

4. **Enable the test.** In
   `discovery-server/src/test/java/com/shopcentral/discovery/ServiceRegistrationTest.java`, delete the line
   `@Disabled("enable in Lab 2")`.

### Verify

Run `ServiceRegistrationTest`:

```
./mvnw test -pl discovery-server -am -Dtest=ServiceRegistrationTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 8.309 s -- in com.shopcentral.discovery.ServiceRegistrationTest
[INFO] BUILD SUCCESS
```

Read it: the real registry, and beside it a service that consists of a name and the annotation. It
registers, finds itself by name with host and port, and is gone from the registry the moment it is closed.

Now the real services. Build and start everything (about 40 seconds):

```
./run.sh --build                                            (Windows: .\run.cmd --build)
```

```
Starting discovery-server on port 8761 ...
discovery-server is up: http://localhost:8761/actuator/health
Starting catalog-service on port 8081 ...
Starting pricing-service on port 8082 ...
Starting inventory-service on port 8084 ...
Starting order-service on port 8083 ...
catalog-service is up: http://localhost:8081/actuator/health
pricing-service is up: http://localhost:8082/actuator/health
inventory-service is up: http://localhost:8084/actuator/health
order-service is up: http://localhost:8083/actuator/health
The registry: http://localhost:8761/  (give the services ten seconds to find each other)
```

Reload `http://localhost:8761/`: four applications, `CATALOG-SERVICE`, `INVENTORY-SERVICE`, `ORDER-SERVICE`,
`PRICING-SERVICE`, each `UP (1)`. The same as a list:

```
macOS, Linux:    curl -s -H "Accept: application/json" http://localhost:8761/eureka/apps | grep -o '"instanceId":"[^"]*"'
PowerShell:      (Invoke-RestMethod http://localhost:8761/eureka/apps -Headers @{Accept='application/json'}).applications.application.instance.instanceId
```

```
"instanceId":"pricing-service:8082"
"instanceId":"catalog-service:8081"
"instanceId":"order-service:8083"
"instanceId":"inventory-service:8084"
```

(PowerShell prints the four ids without the field name.) Each service says it in its own log, and the
registry in its:

```
logs/catalog-service.log
… o.s.c.n.e.s.EurekaServiceRegistry        : Registering application CATALOG-SERVICE with eureka with status UP
… com.netflix.discovery.DiscoveryClient    : DiscoveryClient_CATALOG-SERVICE/catalog-service:8081 - registration status: 204

logs/discovery-server.log
… c.n.e.registry.AbstractInstanceRegistry  : Registered instance CATALOG-SERVICE/catalog-service:8081 with status UP (replication=false)
```

The second request of `discovery-server/http/registry.http`, `GET /eureka/apps/CATALOG-SERVICE`, shows the
whole instance record. Find `"renewalIntervalInSecs":5` and `"durationInSecs":15` in it: the lease terms are
the instance's, sent at registration.

Nothing uses the registry yet. A checkout (`order-service/http/checkout.http`, or the request below) is still
`201`, and still goes to the three fixed addresses:

```
POST http://localhost:8083/api/orders
Content-Type: application/json

{"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 1}, {"sku": "SPEAKER-BLK", "quantity": 1}]}
```

Leave the system running.

### Watch out

- **`run` says "discovery-server did not start":** Lab 1 is not finished; `logs/discovery-server.log` has the
  reason. On Windows, also check that no old window `sbmc-discovery-server` is left.
- **A service is missing from the dashboard.** Its log has no `registration status: 204`. Either its POM has
  no Eureka client (step 1; the IDE needs a Maven reload, and the JAR a rebuild), or its `eureka:` block is
  missing or wrongly indented (step 3, for the catalogue), or it looks for the registry on another port:
  `DISCOVERY_PORT` must be the same in the terminal of every `java` process.
- **The dashboard shows `UNKNOWN`** as an application name: that service has no `spring.application.name`.
  Ours all have one.
- **Two services, one instance in the registry:** two instances with the same instance id overwrite each
  other. That is what the port in `instance-id` prevents.
- **`@EnableDiscoveryClient` is not what made the services register.** The dependency did. Remove the
  annotation from one service, rebuild, restart: it registers as before. It stays in the code because it
  tells the reader of the class what the POM tells Spring.
- **The tests still pass with no registry running** because the test annotations of the four services set
  `eureka.client.enabled=false`. Without that line every test context would try to register, log connection
  errors for the length of the build, and still pass.

### Challenge

Kill the registry alone and send a checkout while it is down:

```
macOS, Linux:    kill "$(cat .run/discovery-server.pid)"; rm .run/discovery-server.pid
Windows:         close the minimised window "sbmc-discovery-server", or Ctrl+C in terminal 1
```

The checkout is still `201`: the services do not ask the registry per request. Their logs fill with
`Connection refused` for the heartbeats. Now start it again (`./run.sh` or `.\run.cmd` starts only what is
not running) and watch `logs/catalog-service.log`:

```
… com.netflix.discovery.DiscoveryClient    : DiscoveryClient_CATALOG-SERVICE/catalog-service:8081 - Re-registering apps/CATALOG-SERVICE
… com.netflix.discovery.DiscoveryClient    : DiscoveryClient_CATALOG-SERVICE/catalog-service:8081 - registration status: 204
```

The new registry started empty, answered the next heartbeat with `404`, and the client registered again.
Within one heartbeat interval all four are back.

### In the real world

In containers the two `instance` lines are the ones that hurt. An instance registers the host name it
believes it has, which inside a container is the container id; callers on other machines cannot resolve it.
`eureka.instance.prefer-ip-address: true` is the usual fix, and on a cloud platform the address has to be the
one that is routable from the other services, which is not always the one the instance sees. The second
classic is the instance id: with a random port (`server.port=0`), an id built from `${server.port}` is
`…:0` for every instance, and they overwrite each other; `${random.value}` is the way out.

## Lab 3 · Client-side load balancing: a `@LoadBalanced` client across two catalogue instances, and configurable load-balancing rules (25 min)

### Problem

The registry knows where everything is, and order-service still does not ask it. Start a second catalogue on
port 8091 and it will register and never receive a request, because order-service's configuration says
`http://localhost:8081`.

### Concept

In client-side load balancing the caller picks the instance. `@LoadBalanced` on a `RestTemplate` or a
`RestClient.Builder` adds an interceptor that reads the host of a URL as a service name and puts an instance
in its place. Spring Cloud LoadBalancer picks with a rule, round robin by default; another rule is configured
per called service with `@LoadBalancerClient`. Older material calls the rule Ribbon's `IRule`. Recap in
[Study notes §3 · Client-side load balancing](#3--client-side-load-balancing-and-configurable-load-balancing-rules).

### Steps

All of this lab is in order-service. Its POM already has `spring-cloud-starter-loadbalancer`; find it and
read the comment. `…/order/` below stands for `order-service/src/main/java/com/shopcentral/order/`.

1. **`TODO(lab-3.1)` A load-balanced builder.** Open `…/order/shared/infrastructure/LoadBalancingConfiguration.java`.
   The imports of this lab are already there, shown as unused. Replace the `TODO(lab-3.1)` comment inside the
   class with:

   ```java
       @Bean
       @LoadBalanced
       @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
       RestClient.Builder loadBalancedRestClientBuilder(RestClientBuilderConfigurer configurer) {
           return configurer.configure(RestClient.builder());
       }
   ```

   This bean replaces the `RestClient.Builder` that Spring Boot provided until now. The three places that
   inject a builder (`CatalogClientConfiguration`, and the configurations of the pricing and inventory
   clients) do not change: they now receive this one. `configurer.configure(…)` applies what Boot would have
   applied, including the request id of our own starter.

2. **`TODO(lab-3.2)` The `RestTemplate`.** In `…/order/catalog/infrastructure/CatalogClientConfiguration.java`,
   replace the TODO comment above `catalogRestTemplate` with the annotation and add its import:

   ```java
   import org.springframework.cloud.client.loadbalancer.LoadBalanced;

       @LoadBalanced
   ```

3. **`TODO(lab-3.3)` Names instead of addresses.** In `order-service/src/main/resources/application.yml`,
   replace the three comment lines above `clients:` and the three addresses, so that the section reads:

   ```yaml
     # The services this one calls, by NAME: the host of each URL is a service's name in the registry, and the
     # load balancer puts an instance's host and port in its place for every request.
     clients:
       catalog:
         base-url: http://catalog-service
       pricing:
         base-url: http://pricing-service
       inventory:
         base-url: http://inventory-service
   ```

   Leave the `TODO(lab-4.6)` line below it.

4. **`TODO(lab-3.4)` One more cache.** In the same file, replace the `TODO(lab-3.4)` comment, at the left
   margin, with:

   ```yaml
   spring.cloud:
     loadbalancer:
       cache:
         # How long the load balancer keeps a service's list of instances. Spring Cloud's default: 35s.
         ttl: 5s
   ```

   Leave the `TODO(lab-4.5)` line below it.

5. **`TODO(lab-3.5)` The tests ask by name too.** Open
   `order-service/src/test/java/com/shopcentral/order/testing/Upstreams.java`. In the tests, WireMock servers
   play the other services, and until now the tests pointed the three addresses at them. Above the TODO are
   three lines that list the same stand-ins **by service name**, for Spring Cloud's simple discovery client.
   Delete the TODO comment and the three `registry.add("shopcentral.clients.…` lines below it.

6. **`TODO(lab-3.6)` A rule.** In `…/order/shared/infrastructure/RandomLoadBalancerRule.java`, read the
   comment on the class, then replace the TODO comment with:

   ```java
       @Bean
       ReactorLoadBalancer<ServiceInstance> randomLoadBalancer(Environment environment,
                                                               LoadBalancerClientFactory clients) {
           // The name of the service this child context was made for.
           String service = environment.getProperty(LoadBalancerClientFactory.PROPERTY_NAME);
           return new RandomLoadBalancer(clients.getLazyProvider(service, ServiceInstanceListSupplier.class), service);
       }
   ```

7. **`TODO(lab-3.7)` The rule, for one service.** In `LoadBalancingConfiguration.java`, replace the
   `TODO(lab-3.7)` comment above the class with:

   ```java
   @LoadBalancerClients({
           @LoadBalancerClient(name = "pricing-service", configuration = RandomLoadBalancerRule.class)})
   ```

   The rule is given to pricing-service, and the alternation of the Verify is watched on catalog-service:
   only the catalogue has a second instance to alternate with, and alternation is the default rule, which
   needs no configuration.

8. **Enable the test.** In
   `order-service/src/test/java/com/shopcentral/order/discovery/LoadBalancingTest.java`, delete the line
   `@Disabled("enable in Lab 3")` above the class. Leave the two single tests that are disabled for Labs 4
   and 5.

### Verify

Run `LoadBalancingTest`:

```
./mvnw test -pl order-service -am -Dtest=LoadBalancingTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[WARNING] Tests run: 6, Failures: 0, Errors: 0, Skipped: 2, Time elapsed: 18.34 s -- in com.shopcentral.order.discovery.LoadBalancingTest
[INFO] BUILD SUCCESS
```

Read `aLoadBalancedClientTakesTheTwoInstancesInTurn`: two WireMock servers under the name `catalog-service`,
six calls, three each, strictly alternating. And `pricingServiceHasTheConfiguredRandomRuleAndTheCatalogueTheDefault`:
it asks the load balancer's factory which rule each service has.

Then with real instances. Restart with the new code, and add a second catalogue:

```
./stop.sh                                                   (Windows: .\stop.cmd)
./run.sh --build                                            (Windows: .\run.cmd --build)
./second-catalog.sh                                         (Windows: .\second-catalog.cmd)
```

```
Starting catalog-service-2 on port 8091 ...
catalog-service-2 is up: http://localhost:8091/actuator/health
```

By hand: Ctrl+C in terminal 5, rebuild with `./mvnw -q package -DskipTests -pl order-service -am`, start
order-service again, and start terminal 6 from the list in [Before the session](#before-the-session).

Wait ten seconds. The dashboard shows `CATALOG-SERVICE` with `UP (2)`. First see what tells the instances
apart, by asking each one directly:

```
curl -i http://localhost:8091/api/stores/in                 (PowerShell: curl.exe -i …)
```

```
HTTP/1.1 200
X-Served-By: catalog-service:8091
```

Now let order-service call the catalogue six times, with the second request of
`order-service/http/discovery.http`:

```
GET http://localhost:8083/api/diagnostics/catalog-instances?calls=6
```

```
{"client":"http-exchange","calls":6,"servedBy":["catalog-service:8081","catalog-service:8091","catalog-service:8081","catalog-service:8091","catalog-service:8081","catalog-service:8091"],"failed":0}
```

Send a checkout with a request id (the fourth request of `discovery.http`; its header is
`X-Request-Id: checkout-50`) and look for the id in both catalogue logs:

```
logs/catalog-service.log
… [checkout-50] http.requests   : GET /api/stores/in -> 200 (2 ms)
… [checkout-50] http.requests   : GET /api/variants/SPEAKER-BLK -> 200 (8 ms)

logs/catalog-service-2.log
… [checkout-50] http.requests   : GET /api/variants/KURTA-M -> 200 (11 ms)
```

One checkout, three calls to the catalogue, taken in turn by two instances. Which instance gets which call
differs from run to run.

Leave everything running for the break.

### Watch out

- **`second-catalog` needs the same `MYSQL_PORT` and `DISCOVERY_PORT` as `run`.** If you moved either, set
  the variable in the terminal you start the second instance from. Otherwise it fails with
  `Communications link failure`, or it starts, registers with nobody, and never appears on the dashboard.
- **A `503` with `"detail":"catalog-service could not be reached"` right after a start:** order-service has
  not fetched the registry yet, so its load balancer knows no instance of that name and answers `503` by
  itself. Wait ten seconds. The same answer later means the name in `base-url` is not a name in the registry.
- **Step 5 forgotten:** every test of order-service that calls another service fails with that `503`. The
  clients are load-balanced now, and `http://localhost:50123` is looked up as a service called `localhost`.
- **Step 2 forgotten:** the checkout fails at step 1 with `catalog-service could not be reached`, while the
  diagnostics request works. The `RestTemplate` that looks the store up is not load-balanced and tries to
  resolve `catalog-service` as a host name.
- **Do not put `@Configuration` on `RandomLoadBalancerRule`.** The component scan would find it and make
  random the rule for every service.
- **Two `LoadBalancerClient`s.** The annotation is
  `org.springframework.cloud.loadbalancer.annotation.LoadBalancerClient`. The IDE also offers an interface of
  the same name in `…cloud.client.loadbalancer`; with that one, step 7 does not compile. The import is
  already in the file; an IDE set to "optimise imports on save" may have removed it.
- **The answer starts with 8091, not 8081:** round robin starts at a random position. It alternates from
  wherever it starts.
- The log line `Spring Cloud LoadBalancer is currently working with the default cache` at start-up is a
  recommendation to add the Caffeine library in production. It is not an error.

### Challenge

See the random rule on something that has two instances. In `LoadBalancingConfiguration`, change
`name = "pricing-service"` to `name = "catalog-service"`, rebuild and restart order-service, and ask for
twelve calls:

```
GET http://localhost:8083/api/diagnostics/catalog-instances?calls=12
```

One run on the authors' machine: five times 8091, four times 8081, then 8091, 8081, 8081. No pattern, about
half each. Put the name back afterwards: `LoadBalancingTest` holds you to it.

### In the real world

Round robin is the default nearly everywhere, and it is rarely the problem. What teams tune is the *list*:
keep traffic in the caller's own zone (`zone-preference`) to save latency and cross-zone traffic cost, and
give each caller a subset when a service has hundreds of instances. What they migrate is Ribbon: an
application that came from Spring Cloud Hoxton has `ribbon.*` properties and perhaps an `IRule` bean, all of
which are ignored today without a warning. And many have moved the whole question out of the application:
with a Kubernetes `Service` or a service mesh, the platform balances, and the application calls a plain host
name with a plain client.

## Lab 4 · The Feign proxy: the same call with OpenFeign, and service discovery with Feign (20 min)

### Problem

Look at what it took to call the catalogue by name with `@HttpExchange`: an interface, a `@Bean` method that
builds a `RestClient` with a base URL and a proxy factory, a `@LoadBalanced` builder, and a property with the
URL. Most Spring microservices you will meet do the same with one annotated interface and nothing else,
because they use OpenFeign. You need to be able to read it, write it, and say when not to.

### Concept

A `@FeignClient` interface is described with the controller's own annotations; `@EnableFeignClients` finds
it and registers a proxy as a bean. Its `name` is a service name: Feign asks the load balancer for an
instance for every call, with the same rule and the same cached list as a `@LoadBalanced` client. Spring
Cloud OpenFeign is feature-complete: maintained, not extended. Recap in
[Study notes §4 · The Feign proxy](#4--the-feign-proxy-openfeign-and-service-discovery-with-feign).

### Steps

Still in order-service. Its POM already has `spring-cloud-starter-openfeign`.

1. **`TODO(lab-4.1)` Switch Feign on.** In `…/order/OrderServiceApplication.java`, replace the TODO comment
   with the annotation and add its import:

   ```java
   import org.springframework.cloud.openfeign.EnableFeignClients;

   @EnableFeignClients
   ```

2. **`TODO(lab-4.2)` The client.** Open `…/order/catalog/infrastructure/CatalogFeignClient.java` and, beside
   it, `CatalogHttpApi.java`, yesterday's `@HttpExchange` interface for the same request. Replace everything
   from the TODO comment to the end of the file with:

   ```java
   @FeignClient(name = "catalog-service", configuration = CatalogFeignConfiguration.class)
   public interface CatalogFeignClient {

       @GetMapping(value = "/api/variants/{sku}", headers = "Accept=application/json")
       SkuInfo variant(@PathVariable("sku") String sku);

       @GetMapping(value = "/api/variants/{sku}", headers = "Accept=application/json")
       ResponseEntity<SkuInfo> variantWithHeaders(@PathVariable("sku") String sku);
   }
   ```

   There is no URL. `catalog-service` is the name in the registry. The second method is the same request with
   the response headers, for the diagnostics route. `CatalogFeignConfiguration` was already there: open it
   and read its `ErrorDecoder`, which turns a `404` into the same `NotFoundException` as the other client
   does.

3. **`TODO(lab-4.3)` The adapter.** `…/order/catalog/infrastructure/FeignProductLookup.java` implements the
   port `ProductLookup`, as `HttpExchangeProductLookup` does. Replace the TODO comment and the `throw` line
   below it with:

   ```java
           try {
               return catalog.variant(sku);
           } catch (RetryableException e) {        // Feign's name for "no answer at all": refused, or too slow
               boolean tooSlow = e.getCause() instanceof SocketTimeoutException
                       || e.getCause() instanceof HttpTimeoutException;
               throw tooSlow ? UpstreamException.timeout(CatalogClientConfiguration.SERVICE, e)
                       : UpstreamException.unreachable(CatalogClientConfiguration.SERVICE, e);
           }
   ```

   Read the two annotations on the class and on `HttpExchangeProductLookup`: exactly one of the two adapters
   exists, chosen by the property of step 6.

4. **`TODO(lab-4.4)` Let the diagnostics route use it.** In `…/order/catalog/api/CatalogInstancesController.java`,
   replace the first TODO comment, the field and the constructor below it with:

   ```java
   import com.shopcentral.order.catalog.infrastructure.CatalogFeignClient;

       private final CatalogHttpApi httpExchange;
       private final CatalogFeignClient feign;

       public CatalogInstancesController(CatalogHttpApi httpExchange, CatalogFeignClient feign) {
           this.httpExchange = httpExchange;
           this.feign = feign;
       }
   ```

   (the first line is the import, at the top of the file) and the second TODO comment and the line below it
   with:

   ```java
                   ResponseEntity<?> answer = client.equals("feign") ? feign.variantWithHeaders("KURTA-M")
                           : httpExchange.variantWithHeaders("KURTA-M");
   ```

5. **`TODO(lab-4.5)` Feign's own timeouts.** In `order-service/src/main/resources/application.yml`, replace
   the `TODO(lab-4.5)` comment with the following, **under** `spring.cloud:` and at the same depth as
   `loadbalancer:`:

   ```yaml
     openfeign:
       client:
         config:
           # For every Feign client: the same two timeouts as shopcentral.clients.*, in milliseconds.
           default:
             connect-timeout: 1000
             read-timeout: 2000
   ```

   The timeouts of `shopcentral.clients.*` are set on a `RestClient`, and Feign does not use one.

6. **`TODO(lab-4.6)` The checkout uses Feign.** In the same file, delete the `TODO(lab-4.6)` comment and add
   the property to the catalogue's client:

   ```yaml
       catalog:
         base-url: http://catalog-service
         # Which client the checkout uses to look a SKU up: http-exchange or feign. They do the same.
         client: feign
   ```

7. **Enable the tests.** Delete `@Disabled("enable in Lab 4")` above the class in
   `order-service/src/test/java/com/shopcentral/order/discovery/FeignCatalogClientTest.java`, and above the
   test `theSameCallThroughFeignIsResolvedByNameAndBalancedToo` in `LoadBalancingTest.java`.

### Verify

Run both test classes:

```
./mvnw test -pl order-service -am -Dtest=FeignCatalogClientTest,LoadBalancingTest -Dsurefire.failIfNoSpecifiedTests=false
```

(PowerShell: `"-Dtest=FeignCatalogClientTest,LoadBalancingTest"` in quotes.)

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 17.01 s -- in com.shopcentral.order.discovery.FeignCatalogClientTest
[WARNING] Tests run: 6, Failures: 0, Errors: 0, Skipped: 1, Time elapsed: 0.897 s -- in com.shopcentral.order.discovery.LoadBalancingTest
[INFO] BUILD SUCCESS
```

Read `theInterfaceNamesAServiceNotAnAddressAndSpringMakesTheProxy` and `theRequestIdTravelsWithFeignCallsToo`.
The second one passes only because `shopcentral-starter` has a `feign.RequestInterceptor` for the request id;
the interceptor that does the same for `RestClient` never sees a Feign call.

Restart, with the second catalogue:

```
./stop.sh                                                   (Windows: .\stop.cmd)
./run.sh --build                                            (Windows: .\run.cmd --build)
./second-catalog.sh                                         (Windows: .\second-catalog.cmd)
```

Wait ten seconds, then the third request of `order-service/http/discovery.http`:

```
GET http://localhost:8083/api/diagnostics/catalog-instances?calls=6&client=feign
```

```
{"client":"feign","calls":6,"servedBy":["catalog-service:8091","catalog-service:8081","catalog-service:8091","catalog-service:8081","catalog-service:8091","catalog-service:8081"],"failed":0}
```

The same two instances in turn, through a client that was given a name and nothing else. Then a checkout
(the fourth request, `X-Request-Id: checkout-50`): `201`, and its two `GET /api/variants/…` lines in the
catalogue logs are Feign calls now.

### Watch out

- **`@EnableFeignClients` forgotten:** order-service does not start.
  `Parameter 0 of constructor in …FeignProductLookup required a bean of type '…CatalogFeignClient' that could not be found.`
  (or the same for `CatalogInstancesController`).
  Nothing scans for `@FeignClient` without it.
- **`@PathVariable` without `("sku")`:** it works here, because Spring Boot's Maven setup compiles with
  `-parameters`. In a project that does not, Feign fails at start-up with
  `PathVariable annotation was empty on param 0`. Write the name.
- **A parameter with no annotation is the request body**, and a `GET` with a body becomes a `POST`. The
  symptom is a `405` from the other service.
- **`CatalogFeignConfiguration` is not a `@Configuration`,** for the same reason as the load-balancer rule:
  found by the component scan, its `ErrorDecoder` would apply to every Feign client of the application.
- **Step 5 indented wrongly:** `openfeign:` at the left margin is ignored, and the Feign client waits up to
  60 seconds for an answer instead of 2. Nothing fails until an instance is slow.
- **The rule for pricing-service applies to Feign too.** A Feign client for `pricing-service` would be
  balanced at random, because Feign uses the same load balancer as the `@LoadBalanced` clients.
- `UnsupportedOperationException: TODO(lab-4.3)` on a checkout: step 3 is missing.

### Challenge

See a Feign call in the log. Stop order-service and start it by hand with two extra settings:

```
java -Xmx256m -jar order-service/target/order-service.jar --spring.cloud.openfeign.client.config.default.logger-level=basic --logging.level.com.shopcentral.order.catalog.infrastructure.CatalogFeignClient=debug
```

Send the `client=feign` request again and read the log:

```
… c.s.o.c.i.CatalogFeignClient : [CatalogFeignClient#variantWithHeaders] ---> GET http://catalog-service/api/variants/KURTA-M HTTP/1.1
… c.s.o.c.i.CatalogFeignClient : [CatalogFeignClient#variantWithHeaders] <--- HTTP/1.1 200 (95ms)
```

The URL Feign logs still has the name in it: the instance is chosen below this level. Try `full` instead of
`basic` to see the headers, the request id among them. Then stop it and start it the usual way.

### In the real world

Feign's attraction was always the size of this lab: one interface. The cost is a second HTTP stack beside the
one the rest of the application uses, with its own timeouts, its own interceptors, its own error handling and
its own metrics, and every cross-cutting concern has to be remembered for both. That, and the project being
feature-complete, is why new services tend to use `@HttpExchange` with a load-balanced `RestClient`. In
existing systems Feign is everywhere and nobody is in a hurry: teams migrate a client when they touch it, and
the two interfaces are close enough that the change is mostly renaming annotations. One habit to avoid in
either style: publishing the client interface as a shared library that the *called* service owns. It looks
like reuse and is a compile-time coupling between services that were split to be independent.

## Lab 5 · Fault tolerance, first contact: health, heartbeats, self-preservation, and what a dead instance costs (20 min)

### Problem

Two catalogue instances are running and every call alternates between them. One of them is about to crash.
It will not say goodbye. Who notices, when, and what happens to the requests in between?

### Concept

The registry knows an instance only by its heartbeats. A crashed instance leaves when its lease has expired
and the eviction timer has run; then the news passes the registry's response cache, each caller's copy of
the registry and each load balancer's cache. Until then the rule keeps choosing the dead instance. With
self-preservation active, the registry does not evict at all. Recap in
[Study notes §5 · Fault tolerance, first contact](#5--fault-tolerance-first-contact-leases-caches-and-self-preservation).

### Steps

There is no production code in this lab. You run an experiment and write down times.

1. **Enable the tests.** Delete the three `@Disabled("enable in Lab 5")` lines in `DiscoveryServerTest.java`
   and the one in `LoadBalancingTest.java`. Read `anInstanceThatStopsRenewingIsEvictedWhenItsLeaseHasExpired`
   and `aDeadInstanceThatIsStillInTheListCostsEverySecondCall`: the two halves of what you are about to
   watch, each in a few lines. Run them now or in Ship it.

2. **Check the starting position.** The system of Lab 4 is running with both catalogue instances, and
   `…/catalog-instances?calls=6` alternates. Open `docs/discovery.md` beside this guide: its first table is
   the six settings of the study notes with today's values.

3. **Start a loop of requests** in a terminal of its own, and leave it running. Every two seconds it prints
   the time and the result of four calls:

   ```
   macOS, Linux:
   while true; do date +%H:%M:%S; curl -s "http://localhost:8083/api/diagnostics/catalog-instances?calls=4"; echo; sleep 2; done

   PowerShell:
   while ($true) { Get-Date -Format HH:mm:ss; curl.exe -s "http://localhost:8083/api/diagnostics/catalog-instances?calls=4"; ""; Start-Sleep 2 }
   ```

   Stop it with Ctrl+C when the lab is over. Without a loop, send the last request of
   `order-service/http/discovery.http` by hand every few seconds.

4. **Kill the second instance without a goodbye,** and note the time the script prints:

   ```
   ./second-catalog.sh --kill                                  (Windows: .\second-catalog.cmd --kill)
   ```

   ```
   catalog-service-2 is dead (pid 98698, killed at 16:19:09). The registry does not know yet.
   ```

   By hand, when the instance runs in a terminal of yours, find its process id and kill that process. `jps`
   comes with the JDK and shows the port:

   ```
   jps -lm
   ```

   ```
   10194 catalog-service/target/catalog-service.jar --server.port=8081
   10429 catalog-service/target/catalog-service.jar --server.port=8091
   ```

   ```
   macOS, Linux:    kill -9 10429
   Windows:         taskkill /PID 10429 /F
   ```

   (On Windows `netstat -ano | findstr :8091` gives the same process id, in the last column of the
   `LISTENING` line.) **Ctrl+C and closing the window are not a crash:** both give the JVM a moment to shut
   down, and it uses it to deregister. That is step 6.

5. **Watch three places** and write down, in seconds after the kill: when the registry evicts the instance
   (`logs/discovery-server.log`), when the dashboard stops listing it, and when the loop stops printing
   `FAILED`.

6. **The goodbye, for contrast.** Start the second instance again (`./second-catalog.sh`,
   `.\second-catalog.cmd`, or terminal 6), wait until the loop alternates, and stop it *properly*:

   ```
   macOS, Linux:    kill "$(cat .run/catalog-service-2.pid)"; rm .run/catalog-service-2.pid
   by hand:         Ctrl+C in its terminal
   ```

   On Windows the scripts can only kill, so a proper stop needs the instance in a terminal of its own:
   `java -Xmx256m -jar catalog-service\target\catalog-service.jar --server.port=8091`, then Ctrl+C. Time it
   as in step 5.

7. **The same crash with self-preservation on.** Restart the system with Eureka's own default, and start the
   second instance:

   ```
   macOS, Linux:    ./stop.sh
                    EUREKA_SELF_PRESERVATION=true ./run.sh
                    ./second-catalog.sh

   PowerShell:      .\stop.cmd
                    $env:EUREKA_SELF_PRESERVATION="true"; .\run.cmd
                    .\second-catalog.cmd
   ```

   Wait a full minute, so that the dashboard's "last minute" is a real minute. Read three values at the top
   of `http://localhost:8761/` **before** you kill anything: `Lease expiration enabled`, `Renews threshold`,
   `Renews (last min)`. Then kill the second instance as in step 4 and watch the loop for two minutes.

8. **Put it back.** Stop everything, and in PowerShell remove the variable
   (`Remove-Item Env:EUREKA_SELF_PRESERVATION`); in bash it was set for one command only. Ship it starts the
   system again.

### Verify

**Step 5, self-preservation off.** The loop, from the moment of the kill:

```
16:19:09
{"client":"http-exchange","calls":4,"servedBy":["catalog-service:8081","FAILED: ResourceAccessException","catalog-service:8081","FAILED: ResourceAccessException"],"failed":2}
```

Every second call fails, for more than half a minute. The registry's log, 31 seconds after the kill:

```
16:19:40.619  INFO … AbstractInstanceRegistry  : Evicting 1 items (expired=1, evictionLimit=1)
16:19:40.619  WARN … AbstractInstanceRegistry  : DS: Registry: expired lease for CATALOG-SERVICE/catalog-service:8091
```

And the loop, from 40 seconds after the kill:

```
16:19:49
{"client":"http-exchange","calls":4,"servedBy":["catalog-service:8081","catalog-service:8081","catalog-service:8081","catalog-service:8081"],"failed":0}
```

Two runs on the authors' laptop, in seconds after the kill. Yours will differ by a few seconds either way,
because each of the six timers is somewhere in its cycle when the instance dies:

| What | Run 1 | Run 2 | Made of |
|---|---|---|---|
| The registry evicts the instance | 28 s | 31 s | Twice the lease duration of 15 s after the last heartbeat, then the next run of the eviction timer (every 5 s) |
| `GET /eureka/apps` no longer lists it | 30 s | 33 s | The response cache (3 s) |
| order-service's calls stop failing | 36 s | 40 s | Its registry fetch (5 s), then its load balancer's cache (5 s) |
| Calls that failed in between | 30 of 74 | 35 of 98 | Every second call, for as long as it took |

Nobody restarted or reconfigured anything: that is what discovery gives you. And for 36 to 40 seconds every
second call to the catalogue failed: that is what it does not.

**Step 6, the goodbye.** The instance's own log and the registry's:

```
logs/catalog-service-2.log
… o.s.c.n.e.s.EurekaServiceRegistry        : Unregistering application CATALOG-SERVICE with eureka with status DOWN

logs/discovery-server.log
… c.n.e.registry.AbstractInstanceRegistry  : Cancelled instance CATALOG-SERVICE/catalog-service:8091 (replication=false)
```

Measured once: the cancel reached the registry 3 seconds after the signal, `/eureka/apps` stopped listing
the instance after 7 seconds, and the loop was clean from 10 seconds. No lease had to expire; only the three
caches had to catch up. A quarter of the time, and still not zero.

**Step 7, self-preservation on.** The dashboard before the kill, in the authors' run:

```
Lease expiration enabled   false
Renews threshold           61
Renews (last min)          47
```

and in red: `EMERGENCY! EUREKA MAY BE INCORRECTLY CLAIMING INSTANCES ARE UP WHEN THEY'RE NOT. RENEWALS ARE
LESSER THAN THRESHOLD AND HENCE THE INSTANCES ARE NOT BEING EXPIRED JUST TO BE SAFE.`

The server is in self-preservation **before anything has died**. Five instances with a heartbeat every five
seconds can deliver 60 renewals a minute at best; the server expects one instance more than are registered
and wants 85% of that, 61. After the kill, in two runs watched for 112 and for 124 seconds: the dead instance
was still listed at the end, no `Evicting` line ever appeared, and every single poll of the loop had a failed
call (106 of 106 in the second run). It would have gone on until somebody restarted something.

### Watch out

- **The loop shows no failure after the kill:** the instance was not killed but stopped (Ctrl+C, a closed
  window, `stop`), or the second instance was not in the rotation yet when it died. Check that the loop
  alternates before you kill.
- **The times are much longer than the table:** the registry or the services are running with other
  settings. Compare the `eureka:` blocks with `docs/discovery.md`; a service started by hand from an old JAR
  has the old ones.
- **With self-preservation on, do not conclude "the kill caused it".** Read `Renews (last min)` against
  `Renews threshold` before the kill. If the first is already below the second, the server was never going
  to evict anybody.
- **`EUREKA_SELF_PRESERVATION` left set** in a PowerShell window makes every later `run.cmd` from that window
  start the registry in that mode. The red text on the dashboard says which mode it is in.
- **`FAILED: ResourceAccessException` is the fast kind of failure.** On one machine the dead port refuses
  the connection within a millisecond. An instance whose *machine* has gone does not refuse: each call then
  waits for the connect timeout, one second here, and by default much longer.
- `./stop.sh` after a kill prints nothing for `catalog-service-2`: its pid file was removed by `--kill`.

### Challenge

Work out, from the table in [Study notes §5](#5--fault-tolerance-first-contact-leases-caches-and-self-preservation),
the shortest and the longest time between a crash and the last failed call **with Eureka's and Spring
Cloud's defaults** and self-preservation off. Then name the one setting among the six that you would shorten
first in a production system, and what it costs. (The longest is about five and a half minutes. Most teams
start with the caller's side, the registry fetch and the load balancer's cache, because those cost only the
caller.)

### In the real world

Nobody solves this by turning the six timers down to classroom values. The registry is designed to be a
little wrong, and production systems accept that and protect the **caller**: a connect timeout so that a
vanished machine costs one second and not sixty, a retry on the *next* instance for requests that are safe
to repeat, and a circuit breaker that stops sending to something that keeps failing. With a retry alone, the
dead instance of this lab would have cost no failed call at all. Deployments use the goodbye: an instance is
taken out of the registry first, keeps serving for the time the caches need, and is stopped afterwards. And
self-preservation stays on in any system large enough for it to mean something, with an alert on "renewals
below threshold", because either a network partition or a miscalculated threshold is worth knowing about.

## Ship it

1. **The whole build from scratch**, with nothing skipped. Stop the system first on Windows, where a running
   JAR cannot be replaced:

   ```
   ./mvnw clean verify                              (Windows: .\mvnw.cmd clean verify)
   ```

   ```
   [INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 109, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 60, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

2. **No leftovers.** Search the project for `TODO(lab-` and for `@Disabled`: none should be found. Search
   `order-service/src/main/resources/application.yml` for `localhost`: the only hits are the database and the
   registry.

3. **The system, as the checkpoint wants it.** `EUREKA_SELF_PRESERVATION` is not set.

   ```
   ./stop.sh                                                   (Windows: .\stop.cmd)
   ./run.sh                                                    (Windows: .\run.cmd)
   ./second-catalog.sh                                         (Windows: .\second-catalog.cmd)
   ```

4. **The acceptance criteria.** Walk the seven of the [feature brief](#feature-brief) with your neighbour as
   reviewer. For criterion 6, show the test; for criterion 7, your three times from Lab 5 and the six
   settings.

5. **The documents.** `docs/architecture.md` has a paragraph on the registry and `docs/modules.md` a line for
   `discovery-server`; read both and correct what does not match what you built. Add your own times to the
   table in `docs/discovery.md`.

6. **Commit**, if you work in Git: one commit per lab is ideal.

## Wrap-up: what you can now do

- Say what Spring Cloud is, pick the release train for a Spring Boot version, and explain why the two are
  upgraded together.
- Turn a Spring Boot application into a Eureka server with `@EnableEurekaServer`, and say why a stand-alone
  server neither registers nor fetches.
- Make a service a Eureka client, read its registration in the logs and on the dashboard, and say what
  `@EnableDiscoveryClient` does and why it can be left out.
- Call a service by name through a `@LoadBalanced` `RestClient.Builder` or `RestTemplate`, and explain where
  the instance is chosen.
- Configure a load-balancing rule for one service with `@LoadBalancerClient`, and translate "Ribbon" and
  `IRule` when you meet them.
- Write an OpenFeign client, explain how its proxy is built and how it finds the service, and argue for
  `@HttpExchange` or Feign in a given code base.
- Name the six delays between a crash and the last failed call, read self-preservation off the dashboard,
  and say what discovery does not protect against.
- Test a calling service without a registry, with the simple discovery client.

Three questions to take home: Where do the services in your own system get each other's addresses from, and
who changes them? If one instance of your busiest service were killed now, how long would its callers keep
sending it requests, and which timers decide that? And which of your clients has no timeout?

**The day's checkpoint, 13:45.** On every machine, before the questions:

| Check | Expected |
|---|---|
| `docker compose ps` | `sbmc-mysql-1 … (healthy)` |
| `./mvnw verify` (already run in Ship it) | 230 tests, `Skipped: 0` in every module, `BUILD SUCCESS` |
| `http://localhost:8761/` | The dashboard of the discovery server, with "THE SELF PRESERVATION MODE IS TURNED OFF" |
| On the dashboard | Four applications: `CATALOG-SERVICE`, `INVENTORY-SERVICE`, `ORDER-SERVICE`, `PRICING-SERVICE` |
| `CATALOG-SERVICE` | `UP (2)`: `catalog-service:8081` and `catalog-service:8091` |
| `GET http://localhost:8083/api/diagnostics/catalog-instances?calls=6` | `8081` and `8091` in turn, `"failed":0` |
| The same with `&client=feign` | The same, with `"client":"feign"` |
| `POST http://localhost:8083/api/orders` (fourth request of `order-service/http/discovery.http`) | `201` |

If a machine is not there, the fastest way to be ready for tomorrow is tomorrow's starter, which is today,
finished. Stop the system with `./stop.sh` or `.\stop.cmd`; leave MySQL running or stop it with
`docker compose down` (without `-v`: the data stays).

## Next session

**D5-S1 · Fault tolerance with Resilience4j.** The system survives a slow or failing inventory service. You
saw today what a dead instance costs a caller that has no protection: every second call, for as long as the
news takes. Tomorrow the caller gets its protection, in the order in which it matters: you break the
inventory service on purpose, put timeouts everywhere, add retries with backoff and make a retried `POST`
safe with an idempotency key, then put a circuit breaker with a fallback around the calls and watch it open
and close in Actuator, and finish with bulkheads and rate limiters. Its starter is this session, finished.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `run` says `discovery-server did not start`; its log has `No qualifying bean of type '…TransportClientFactories<?>'` | `@EnableEurekaServer` is missing (Lab 1 step 1). The starter as shipped is in this state. |
| `docker compose up`: `port is already allocated`, or a service: `Port 8081 was already in use` | Something else holds the port; often a service of an earlier run. `./stop.sh` or `.\stop.cmd`, then look for stray `java` processes with `jps -lm`. For a port you cannot free, use the variables in [Before the session](#before-the-session), in every terminal. |
| A service: `Communications link failure` | MySQL is not running, or the service looks at another port than Compose published. `docker compose ps`; check `MYSQL_PORT` in **this** terminal. Typical for `second-catalog` started from a new terminal. |
| A service logs `Connection refused` for `http://localhost:8761/eureka/…` every few seconds | The registry is not running, or `DISCOVERY_PORT` differs between the registry and this service. The service keeps working with what it knows and registers as soon as the registry is there. |
| A service is running and not on the dashboard | No Eureka client in its POM, or the JAR is older than the POM (`--build`), or its `eureka:` block is missing or wrongly indented, or another `DISCOVERY_PORT`. Its log must contain `registration status: 204`. |
| `503` with `"detail":"catalog-service could not be reached"` | The load balancer has no instance of that name. In the first ten seconds after a start: wait. Later: the service is not registered, or the name in `base-url` or in `@FeignClient` is misspelt. In tests: Lab 3 step 5. |
| The checkout fails at step 1, the diagnostics request works | `@LoadBalanced` is missing on `catalogRestTemplate` (Lab 3 step 2). |
| `…/catalog-instances` shows only `8081` | The second instance is not running or not registered (`logs/catalog-service-2.log`), or it started less than ten seconds ago. |
| order-service does not start: `required a bean of type '…CatalogFeignClient' that could not be found` | `@EnableFeignClients` is missing (Lab 4 step 1). |
| order-service does not start: `No qualifying bean of type '…ProductLookup'`, or `expected single matching bean but found 2` | `shopcentral.clients.catalog.client` has a value other than `feign` or `http-exchange`, or one of the two `@ConditionalOnProperty` annotations was removed. |
| `UnsupportedOperationException: TODO(lab-4.3)` | A placeholder body is still there. The message is the step. |
| `LoadBalancingTest`: `pricingServiceHasTheConfiguredRandomRule…` fails | Lab 3 steps 6 and 7 are not done, or the name in `@LoadBalancerClient` is not `pricing-service`. |
| Step 7 of Lab 3 does not compile at `@LoadBalancerClient` | The wrong import. It must be `org.springframework.cloud.loadbalancer.annotation.LoadBalancerClient`. |
| The killed instance never leaves the registry | Self-preservation is on: the dashboard shows `Lease expiration enabled false` and the red EMERGENCY text. `EUREKA_SELF_PRESERVATION` is set in the terminal the registry was started from. Unset it, stop, start. |
| The machine slows to a crawl, a service ends with `OutOfMemoryError`, or a JVM is killed while starting | Six JVMs, MySQL, an IDE and a browser on 8 GB. Close what you can, the browser tabs first. Then give each JVM less: `JVM_ARGS=-Xmx192m ./run.sh` (PowerShell: `$env:JVM_ARGS="-Xmx192m"` before `.\run.cmd`; the same variable for `second-catalog`). If Docker has more than 4 GB reserved for it, MySQL alone does not need that: lower it in the Docker engine's settings. As a last resort start the second catalogue only for Labs 3 to 5, and run the tests with the system stopped. Never raise `-Xmx` to fix a slow machine. |
| `./mvnw verify` fails while the system is running, on Windows: `Failed to delete …\target\….jar`, or the repackage step fails | A running JAR cannot be replaced. `.\stop.cmd` first. |
| Windows: `run.cmd` starts nothing, or `stop.cmd` leaves processes behind | The scripts were not tested on Windows. Use the by-hand way of [Before the session](#before-the-session); `jps -lm` lists what is running and `taskkill /PID <id> /F` ends one. Tell the trainer what the script printed. |
| Windows: `second-catalog.cmd --kill` says the instance is dead and the loop shows no failure | The window title was not found and the fallback did not match. Kill by process id: `jps -lm`, then `taskkill /PID <id> /F` for the line with `--server.port=8091`. |
| Tests: `Could not find a valid Docker environment` | The Docker engine is not running, or Testcontainers cannot find it. With Colima, the build from a terminal finds it by itself (a Maven profile in the parent POM); for tests run from the IDE, set `DOCKER_HOST` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` as the comment in that profile says. |
| PowerShell: Maven reports an unknown lifecycle phase such as `.failIfNoSpecifiedTests=false` | The `-D` argument was split at the dot. Put it in double quotes. |
| PowerShell: `curl` prints an object, or fails on `-H` | `curl` is an alias there. Use `curl.exe`, the `http/` files or Postman. |
| The IDE shows errors that the terminal build does not | Reload the Maven project after the POM changes of Lab 2. The terminal build is the truth. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the session is in the `solution` folder on the `solution` branch, but parts of it only work once every lab is done. The next session starts from its own starter, so nothing is lost. |

<!-- /portal:hands-on-lab -->
