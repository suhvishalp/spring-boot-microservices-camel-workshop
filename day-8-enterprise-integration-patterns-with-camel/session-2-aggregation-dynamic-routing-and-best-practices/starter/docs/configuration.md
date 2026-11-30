# Central configuration in ShopCentral: what is where, and who reads it when

For D5-S2. From this session on every service gets its configuration from one Git repository, through the config
server on port 8888.

## The three places

| Place | What is in it | Who reads it |
|---|---|---|
| `config-repo/` in this project | The configuration files as they are reviewed with the code. | `config-repo.sh` (to make the Git repository), and the tests, straight from the folder. |
| `local-config-repo/` (made by `./config-repo.sh` or `config-repo.cmd`, not in this project's Git) | A Git repository of its own: branch `main`, one commit of those files. **This is what the config server serves**, and what a participant edits and commits in the labs. | `config-server`. |
| each service's `src/main/resources/application.yml` | What the service must know before it can ask: its name, where the config server is, fail-fast and retry; and what belongs to its code: port, database URL, JPA. | The service itself. |

`./config-repo.sh --reset` throws `local-config-repo/` away and makes it again from `config-repo/`.

## The files

```
config-repo/
  application.yml             every service: eureka.*, management.*, logging.pattern.correlation, the database account
  application-dev.yml         every service with the profile dev: debug logging, SQL
  catalog-service.yml         its Actuator list, info, shopcentral.feed.*
  catalog-service-dev.yml     the dev profile's status period of the feed inbox
  pricing-service.yml         shopcentral.pricing.*: the discount settings
  pricing-service-sale.yml    the sale profile's percentage
  inventory-service.yml       its Actuator list (faults), the fault-injection switch
  order-service.yml           client timeouts, load balancer, Feign, resilience4j.*, shopcentral.order.*, shopcentral.checkout.*
  order-service-dev.yml       transaction logging
```

A service asks `GET /{application}/{profile}` and is sent the files that apply, most specific first:
`<service>-<profile>.yml`, `application-<profile>.yml`, `<service>.yml`, `application.yml`. A key in two of
them is taken from the first. Look at it: `GET http://localhost:8888/catalog-service/dev`.

In the service, what the server sent sits **above** the service's own `application.yml` and **below** the
command line and environment variables. So `--server.port=18081` and `CATALOG_PORT=18081` still win, and the
placeholders in the repository's files (`${DISCOVERY_PORT:8761}`, `${MYSQL_USER:shopcentral}`) are resolved in
the service, from the service's environment. The run scripts depend on exactly that.

`discovery-server` does not use the config server: it has four settings of its own and nothing shared.

## The client side

In every service's `application.yml`:

```yaml
spring:
  application:
    name: catalog-service
  config:
    import: optional:configserver:http://localhost:${CONFIG_PORT:8888}
  cloud:
    config:
      fail-fast: true
      retry:
        enabled: true
        max-attempts: 6
        initial-interval: 1000
        multiplier: 1.5
        max-interval: 5000
```

- `spring.config.import` makes the request at start-up, before any bean exists. The config server is found by
  address, not through Eureka ("config first"): the registry's address is itself configuration.
- `fail-fast: true`: without the server the service does not start
  (`Could not locate PropertySource and the fail fast property is set, failing`).
- `retry.enabled: true` with the four numbers: six attempts over about 13 seconds first, because the config
  server may still be starting. Without `enabled` there is one attempt. No extra dependency is needed.
- `optional:` does not make the server optional while fail-fast is on. It lets tests switch the client off
  (`spring.cloud.config.enabled=false`); a mandatory `configserver:` import with the client off is an error.

Start order: MySQL, `config-server`, `discovery-server`, the services. `run.sh` and `run.cmd` wait for the
first two before they go on.

## Pointing the same server at a remote repository

Only the address changes (`config-server/src/main/resources/application.yml`):

| | Classroom | A team |
|---|---|---|
| `CONFIG_GIT_URI` | `file:///home/asha/shopcentral/local-config-repo`; on Windows `file:///C:/Users/asha/shopcentral/local-config-repo` (three slashes, forward slashes; `run.cmd` builds it) | `https://github.com/<organisation>/<repository>.git` |
| credentials | none | `CONFIG_GIT_USERNAME`, `CONFIG_GIT_PASSWORD` (a personal access token), or an SSH key |
| how a change arrives | commit in the folder | a pull request merged into `main`; the server fetches before it answers (`refresh-rate: 0`), or every so many seconds |
| what is served | the folder as it is, **including changes that are not committed**; `version` names the last commit | what is committed on the branch; the server works on a clone of its own |

With a local repository the server logs `Could not merge remote for main remote: null` for every request (it
has no remote to fetch from); the level of that logger is set to `ERROR` in the server's `application.yml`.

## Secrets

`config-repo/application.yml`:

```yaml
shopcentral:
  database:
    password: '{cipher}66058677ac57d0efa715b0fb2e2753d67af28c28fcd6b64c4f8cb65c7be4875f'
spring:
  datasource:
    password: ${MYSQL_PASSWORD:${shopcentral.database.password}}
```

- `POST http://localhost:8888/encrypt` with the value as a `text/plain` body answers the cipher text;
  `'{cipher}<that>'` (quoted: `{` starts a mapping in YAML) goes into the file. `POST /decrypt` reverses it.
- The server decrypts before it answers a service: `GET /order-service/default` shows `shopcentral`. Between
  the server and the service the value travels readable, so that connection needs TLS outside a laptop.
- The key is `encrypt.key`, taken from the server's environment variable `ENCRYPT_KEY`. A server without the
  key serves `invalid.shopcentral.database.password: <n/a>` in the place of the value, and the service cannot
  log in to its database.
- **The classroom's key is written in `run.sh` and `run.cmd`** (`shopcentral-classroom-key-not-a-secret`), so
  that every machine can read the cipher value that is committed here. It protects nothing and is named
  accordingly. What the lab shows is the separation: the repository holds the cipher text, the key is given
  to one process from outside.

What never goes into Git: the key; a secret in clear text, in any file, on any branch, in any commit (history
keeps it); a `.env` file with real values; a private key or a certificate's key. And a secret that was
committed once is to be changed, not deleted.

## Refresh at runtime

A service reads its configuration at start-up. A commit in the repository changes nothing in a running
service until it is told to ask again:

```
POST http://localhost:8082/actuator/refresh        ->  ["config.client.version","shopcentral.pricing.bulk.percent"]
```

The answer lists the keys whose values changed. Then:

| Kind of bean | After a refresh | Example |
|---|---|---|
| in the refresh scope (`@RefreshScope`) | thrown away, and built again from the new values when it is next used | pricing-service's `bulkQuantityRule` and `basketThresholdRule` (`PricingConfiguration`) |
| `@ConfigurationProperties` class with setters | bound again, in place | order-service's `CheckoutProperties` (`when-inventory-is-unavailable`) |
| `@ConfigurationProperties` record | **not** bound again: it was built through its constructor | `PricingProperties`; the two rules therefore bind the settings afresh when they are rebuilt |
| any other singleton that copied a value at start-up | keeps the old value | |
| logging levels (`logging.level.*`) | applied | |

Not refreshed by this: the data source, the server port, anything a library read once at start-up. One
`POST` refreshes one instance; with two catalogue instances it is two requests (Spring Cloud Bus sends one
event to all; not used here).

## In tests

No config server runs during `./mvnw verify`. Each service has `src/test/resources/config/application.yml`,
which switches the client off and imports `../config-repo/application.yml` and `../config-repo/<service>.yml`
as files, so the tests run on the configuration the services really get. The server itself, a client, the
cipher values and a refresh after a commit are tested in the module `config-server`.
