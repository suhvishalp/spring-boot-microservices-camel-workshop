# Service discovery in ShopCentral: the settings and the timings

For D4-S2. What is configured where, why the numbers are what they are, and what was measured with them on
one laptop. The measurements are from one run each; expect a few seconds either way.

## Who talks to whom

```
catalog-service:8081  ---.                                     .--- order-service
catalog-service:8091  ---+--- register, heartbeat (PUT) --->  discovery-server:8761  <--- fetch the registry (GET)
pricing-service:8082  ---+                                     |
inventory-service:8084 --'                                     '--- order-service keeps a COPY of the registry;
                                                                    its load balancer picks an instance from the copy
order-service:8083 registers too
```

No request between two services passes through the registry. The registry is asked *about* instances; the
caller then talks to the instance directly. If the registry goes down, running services keep working with the
copy they have.

## The timings, and why they are shortened

Every hop caches. A dead instance stops getting requests only when the news has passed through all of them:

| # | What | Property | Where | Eureka's or Spring Cloud's default | Here |
|---|---|---|---|---|---|
| 1 | A heartbeat every … | `eureka.instance.lease-renewal-interval-in-seconds` | each service | 30 s | **5 s** |
| 2 | A lease without a heartbeat expires after … | `eureka.instance.lease-expiration-duration-in-seconds` | each service | 90 s | **15 s** |
| 3 | The eviction task runs every … | `eureka.server.eviction-interval-timer-in-ms` | discovery-server | 60 s | **5 s** |
| 4 | `GET /eureka/apps` is answered from a copy refreshed every … | `eureka.server.response-cache-update-interval-ms` | discovery-server | 30 s | **3 s** |
| 5 | A client fetches the registry every … | `eureka.client.registry-fetch-interval-seconds` | each service | 30 s | **5 s** |
| 6 | The load balancer keeps its list of instances for … | `spring.cloud.loadbalancer.cache.ttl` | order-service | 35 s | **5 s** |
| 7 | Renewals the server expects per client | `eureka.server.expected-client-renewal-interval-seconds` | discovery-server | 30 s | **5 s** (must match 1) |
| 8 | Self-preservation | `eureka.server.enable-self-preservation` | discovery-server | `true` | **`false`**, or `EUREKA_SELF_PRESERVATION=true` |

With the defaults a crashed instance can keep receiving its share of the requests for three to four minutes
(and for ever, with self-preservation). The shortened values are for seeing the mechanism in a lab; they cost
six times the heartbeats and registry fetches, which is nothing for five instances and a real load for five
thousand.

One thing the table does not show: Eureka's server counts a lease as expired only after **twice** the
expiration duration since the last heartbeat (a long-standing quirk of `Lease.isExpired`, documented in its
source). With 15 seconds configured, an instance is evicted about 30 seconds after its last heartbeat.

## The dead-instance lab, step by step

```
./run.sh                      # the registry and four services            (run.cmd)
./second-catalog.sh           # catalog-service:8091 registers            (second-catalog.cmd)
```

Open the dashboard, `http://localhost:8761/`: `CATALOG-SERVICE` has two instances. Then, from
`order-service/http/discovery.http`:

```
GET http://localhost:8083/api/diagnostics/catalog-instances?calls=6
{"client":"http-exchange","calls":6,"servedBy":["catalog-service:8091","catalog-service:8081",
 "catalog-service:8091","catalog-service:8081","catalog-service:8091","catalog-service:8081"],"failed":0}
```

Now the crash, and the same request every few seconds:

```
./second-catalog.sh --kill    # kill -9: no goodbye to the registry       (second-catalog.cmd --kill)
```

**Measured, self-preservation off (the setting in this repository):**

| Seconds after the kill | What |
|---|---|
| 0 to 28 | The registry still lists two instances. Every second call of order-service fails: `"FAILED: ResourceAccessException"`. |
| 28 | The registry's log: `Evicting 1 items (expired=1, evictionLimit=1)` and `DS: Registry: expired lease for CATALOG-SERVICE/catalog-service:18091`. |
| 30 | `GET /eureka/apps/CATALOG-SERVICE` shows one instance (the response cache caught up). |
| 36 | order-service's calls stop failing (its registry fetch, then its load balancer's cache). |

In those 36 seconds, 30 of 74 calls failed. That is what a dead instance costs with *no* protection in the
caller: Day 5 adds a retry on the next instance and a circuit breaker.

**Measured, self-preservation on** (`./stop.sh`, then `EUREKA_SELF_PRESERVATION=true ./run.sh`, the second
instance, wait a minute, kill it): the dead instance was still in the registry when the observation ended,
112 seconds after the kill, and every second call kept failing. The dashboard shows why:
`Lease expiration enabled false`, `Renews threshold 61`, `Renews (last min) 48` to `58`. The server expects 85% of the renewals it worked out
from the number of registered instances; five instances with a heartbeat every five seconds never quite
deliver that, so the server is in self-preservation from the start, concludes that the network must be at
fault, and evicts nobody. With five instances one dead instance is a fifth of all heartbeats; in a data
centre with five hundred it is noise, and a sudden loss of a fifth of all heartbeats really is a network
partition.

**The goodbye, for contrast:** start the second instance again and stop it properly (`kill` without `-9`,
which is what `./stop.sh` does; on Windows press Ctrl+C in its window). Its log says
`EurekaServiceRegistry : Unregistering application CATALOG-SERVICE with eureka with status DOWN`, the
registry's `Cancelled instance CATALOG-SERVICE/catalog-service:8091`; the instance is gone from the registry
at once, and only hops 4 to 6 of the table remain. (Both lines were seen when the system was stopped; how
long order-service then takes to notice was not measured.)

## Load-balancing rules

`order-service/…/shared/infrastructure/LoadBalancingConfiguration.java`:

- The default rule is `RoundRobinLoadBalancer`: the instances in turn. That is what the alternating answer
  above shows, for catalog-service.
- `@LoadBalancerClient(name = "pricing-service", configuration = RandomLoadBalancerRule.class)` gives
  pricing-service a `RandomLoadBalancer` instead. A rule is chosen per called service.
- Others that Spring Cloud LoadBalancer brings, switched on with a property instead of a class:
  `spring.cloud.loadbalancer.configurations=zone-preference`, `health-check`, `same-instance-preference`,
  `request-based-sticky-session`, `weighted`, `subset`.

The names differ from the older material: Netflix Ribbon had `IRule` with `RoundRobinRule`, `RandomRule`,
`WeightedResponseTimeRule`. Ribbon is gone from Spring Cloud; the idea, a pluggable rule on the client side,
is the same.

## Three ways to call catalog-service by name

| Client | Where the name is | Class |
|---|---|---|
| `@LoadBalanced RestClient.Builder` behind an `@HttpExchange` interface | `shopcentral.clients.catalog.base-url: http://catalog-service` | `CatalogHttpApi`, `LoadBalancingConfiguration` |
| `@LoadBalanced RestTemplate` | the same property, as the root URI | `CatalogClientConfiguration.catalogRestTemplate` |
| OpenFeign | `@FeignClient(name = "catalog-service")`, no URL anywhere | `CatalogFeignClient` |

`shopcentral.clients.catalog.client` (`feign` or `http-exchange`) chooses which one the checkout uses to look a
SKU up; `GET /api/diagnostics/catalog-instances?client=feign` shows either one at work.

## In tests

No registry runs during `./mvnw verify`. The services start with `eureka.client.enabled=false`, and
order-service finds its stand-ins through Spring Cloud's "simple" discovery client:
`spring.cloud.discovery.client.simple.instances.catalog-service[0].uri=http://localhost:<WireMock port>`.
The load balancer, the `@LoadBalanced` clients and Feign work exactly as with Eureka; only the source of the
list differs. The registry itself is tested in `discovery-server` (`DiscoveryServerTest`,
`ServiceRegistrationTest`).
