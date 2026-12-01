# D5-S2 · Spring Cloud Config

**Every service reads its configuration from one Git repository.** Day 5 · Session 2 · 110 minutes · about 90
minutes of labs · runs: the config server on port 8888, the registry on port 8761, four services on 8081 to
8084, MySQL 8.4 in a container on port 3306

<!-- portal:study-notes -->

## 1 · Spring Cloud Config: a config server backed by a Git repository

### Configuration in every JAR, and where that stops working

Until now each service carries its configuration inside its JAR, in `application.yml`. That was right for one
application. With four services it has started to hurt, and the list grows with every service:

| What happens | Why it hurts |
|---|---|
| The same block is written in every service | The Eureka client settings, the Actuator settings and the logging pattern are identical in four files. A change is four edits, and the fourth is forgotten. |
| A setting changes | A new percentage for a discount means a new build and a new deployment of a JAR whose code did not change. |
| Somebody asks "what is production running with?" | The answer is spread over four repositories, plus whatever was overridden on a command line. |
| Somebody asks "who changed the timeout, and when?" | Nobody knows. A JAR has no history. |
| A password is needed | It is in a file in the source repository, readable by everybody who can read the code. |

Environment variables and command-line arguments solve the second row and none of the others: they move the
values into deployment scripts, where they are just as scattered and have even less history.

**Centralised configuration** takes the settings out of the applications and puts them in one place that has
versions, a history, reviews and access control. For text files that place already exists and every developer
knows it: a Git repository. What is missing is a way for a running service to read "its" files from that
repository. That is the config server.

### Server and client: who does what

Spring Cloud Config has two halves.

```
                                       (2) read the files that apply to
                                           "pricing-service", profile "default"
 pricing-service ──(1) GET /pricing-service/default──▶ config server ─────────────▶ Git repository
   (config client)                                       :8888                       application.yml
        ▲                                                  │                         pricing-service.yml
        └────(3) JSON: the property sources, most ─────────┘                         pricing-service-sale.yml
              specific first, and the commit id                                      order-service.yml  …

   (4) the property sources are added to the service's Environment;
       only then are its beans created
```

| | Config server | Config client |
|---|---|---|
| What it is | A Spring Boot application of its own, with the dependency `spring-cloud-config-server` and the annotation `@EnableConfigServer` | A library inside every service: `spring-cloud-starter-config` |
| What it does | Reads a repository of configuration files and answers HTTP requests of the form "application, profile, label" | Asks the server once at start-up, before any bean exists, and puts the answer into the `Environment` |
| What it knows | Where the repository is, and the key for encrypted values | Its own name, its active profiles, and where the server is |
| How many | One for the whole system (two or more behind a load balancer in production) | One per service instance |

Three things are worth noticing. The services never touch Git: they speak HTTP to one server, so they need no
Git client, no credentials for the repository and no network route to it. The server never pushes: a service
gets its configuration when it asks, at start-up and whenever it is told to ask again (topic 4). And to the
rest of the application nothing has changed: `@Value`, `@ConfigurationProperties` and `Environment` read
the values exactly as they read them from `application.yml`.

### What `@EnableConfigServer` switches on

The annotation imports a marker; the auto-configuration of `spring-cloud-config-server` runs only when the
marker is there. It then registers:

| Piece | What it is |
|---|---|
| An `EnvironmentRepository` | The back end. By default the Git one, built on JGit, a Git implementation in Java: no `git` program is needed on the server's machine. |
| The environment endpoints | `GET /{application}/{profile}` and its variants, see below |
| The resource endpoints | Plain files from the repository (`/{application}/{profile}/{label}/{path}`), for configuration that is not properties, such as an `nginx.conf` |
| The encryption endpoints | `POST /encrypt`, `POST /decrypt` (topic 3) |
| A health indicator | `configServer` in `/actuator/health`: can the repository be read? |

Without the annotation the same application starts, answers `/actuator/health`, and returns `404` for
everything else: it is an empty web application with an unused library on its class path.

### Addressing: application, profile and label

A request to the config server names three things.

| Part | What the client sends | What it selects |
|---|---|---|
| `{application}` | `spring.application.name`, for example `pricing-service` | The files `pricing-service*.yml`, and always `application*.yml` |
| `{profile}` | The active profiles, comma-separated; `default` when there are none | The files with that suffix: `-dev`, `-sale` |
| `{label}` | Optional: a branch, a tag or a commit id. Without it the server uses its `default-label` | Which version of the repository |

The endpoints:

```
GET /{application}/{profile}                     JSON, from the default label
GET /{application}/{profile}/{label}             JSON, from that branch, tag or commit
GET /{application}-{profile}.yml                 the same, merged into one YAML document (.properties and .json also)
GET /{label}/{application}-{profile}.yml         the merged document from that label
```

A label that contains a slash, such as the branch `feature/checkout`, is written `feature(_)checkout` in the
URL. The JSON form is what the config client uses; the merged forms are for people and for programs that are
not Spring applications. One difference between them is easy to trip over: the JSON form returns the values
as they are in the files, placeholders included (`http://localhost:${DISCOVERY_PORT:8761}/eureka/`), and the
service resolves them; the merged form resolves placeholders on the server, with the server's own
environment.

For `GET /catalog-service/dev` the server returns up to four files, the most specific first:

```
catalog-service-dev.yml      this application, this profile
application-dev.yml          every application, this profile
catalog-service.yml          this application, every profile
application.yml              every application, every profile
```

That list is the whole design of a configuration repository: **one file per service per profile, and
`application.yml` for what all services share.** A key that appears in two files is taken from the first one
in the list, so a service can override a shared value, and a profile can override both. The JSON answer keeps
the files apart, in that order:

```json
{
  "name": "catalog-service",
  "profiles": ["dev"],
  "label": null,
  "version": "361bcdaf479e1ffc56dad91fb1314e221a18dc20",
  "propertySources": [
    { "name": "…/catalog-service-dev.yml", "source": { "shopcentral.feed.file": "feeds/northfield.json" } },
    { "name": "…/application-dev.yml",     "source": { "logging.level.com.shopcentral": "DEBUG" } },
    { "name": "…/catalog-service.yml",     "source": { "shopcentral.feed.file": "" } },
    { "name": "…/application.yml",         "source": { "eureka.instance.hostname": "localhost" } }
  ]
}
```

`version` is the id of the commit the answer was read from. It is the most useful field for operations: a
service logs it when it starts, so "which configuration is this instance running with?" has an exact answer
that can be looked up with `git show`.

Instead of one file per profile, a single YAML file can hold several documents separated by `---`, each with
`spring.config.activate.on-profile`. Both work; a file per profile gives smaller diffs and simpler reviews.

### A Git repository as the back end

Why Git, and not a database or a folder:

| Git gives you | What that means for configuration |
|---|---|
| History | Every change has an author, a date and a message; `git log -p` answers "who changed the timeout" |
| Review | A change to production configuration is a pull request, like a change to code |
| Revert | A bad setting is undone by reverting a commit, not by remembering the old value |
| Branches and tags | A release can be pinned to a tag: `label` selects it |
| Access control | The Git host already knows who may read and who may merge |

The server is told where the repository is with one property.

```yaml
spring:
  cloud:
    config:
      server:
        git:
          uri: https://github.com/example-org/shop-configuration.git
          default-label: main
```

**A local repository, with a `file:` URI.** For a course, a demonstration or a test, the repository can be a
folder on the same machine: `uri: file:///home/asha/shop/local-config-repo`. The server then works **in that
folder directly**. It does not clone it. Two consequences: a commit is served with the very next request, and
so is a change that has *not* been committed, because the server reads the files in the working tree. On
Windows the documented form is `file:///C:/Users/asha/shop/local-config-repo`: three slashes, then the drive,
forward slashes throughout.

**A remote repository.** This is the real-life form. The settings that matter:

| Property (under `spring.cloud.config.server.git`) | What it does | Default |
|---|---|---|
| `uri` | `https://…`, `ssh://…` or `git@host:org/repo.git` | none |
| `username`, `password` | For HTTPS. The "password" is a personal access token or a deploy token, never a person's password | none |
| `private-key`, `host-key`, `ignore-local-ssh-settings` | For SSH with a key given as a property, instead of the `~/.ssh` of the user the server runs as | the local SSH settings |
| `default-label` | The branch served when the client names none | `main` |
| `search-paths` | Sub-folders to look in, when the files are not in the root. May contain `{application}`: `search-paths: '{application}'` gives every service a folder of its own | the root only |
| `clone-on-start` | Clone when the server starts, instead of at the first request | `false` |
| `basedir` | Where the server keeps its clone | a folder in the system's temporary directory |
| `refresh-rate` | Seconds between two fetches from the remote. `0`: fetch before every answer | `0` |
| `force-pull` | Throw away local changes in the clone if it has become "dirty" | `false` |
| `timeout` | Seconds to wait for the remote | `5` |

**What the server caches.** With a remote repository the server keeps **a clone on its own disk** and answers
from the clone's files. It does not keep the parsed result in memory: every request reads the files again.
Before it answers, it fetches from the remote unless it has done so within the last `refresh-rate` seconds.
That gives three numbers to choose with care:

- `clone-on-start: false` means the first service to ask after a server restart waits for a full clone, and
  a wrong URI or a wrong token is discovered by that first request, not when the server starts. In
  production set it to `true`: a config server that cannot reach its repository should fail at start-up.
- `refresh-rate: 0` means one fetch per request. With fifty instances starting together that is fifty fetches
  from the Git host in a few seconds. A value such as `30` trades up to thirty seconds of staleness for that
  load.
- `basedir` in the temporary directory can be emptied by the operating system's clean-up. Name a real folder
  on a long-running server.

If the remote cannot be reached, the server answers from the clone it already has. That is the reason for the
clone: a short outage of the Git host does not stop services from starting, they just get the configuration
as of the last successful fetch.

One repository for all services is the common layout and the one this course uses. The URI may also contain
`{application}` (one repository per service), and `repos:` can map name patterns to different repositories.

### Back ends other than Git

The same server, the same endpoints and the same clients work with other stores, chosen by profile or
property on the server:

| Back end | When |
|---|---|
| Git | The default and the usual choice |
| `native` (profile `native`, `spring.cloud.config.server.native.search-locations`) | Plain folders or the class path, without Git. For tests and demonstrations; there is no history and no `version` |
| HashiCorp Vault | Secrets; often combined with Git in a `composite` back end: settings from Git, secrets from Vault |
| JDBC, Redis, AWS S3, AWS Parameter Store and Secrets Manager, and others | When the organisation already keeps configuration there |

## 2 · The client side: `spring.config.import`, profiles, who wins, fail-fast and retry

### `spring.config.import`: asking before anything else exists

A service must have its configuration before its first bean is created: the data source needs its password,
the Eureka client its registry address. So the config client does not run as a bean. It plugs into Spring
Boot's own loading of configuration files, called *Config Data*, through one property in the service's own
`application.yml`:

```yaml
spring:
  application:
    name: inventory-service
  config:
    import: "configserver:http://config.internal.example:8888"
```

`spring.config.import` means "while loading this file, also load that", and `configserver:` is the kind of
location that the starter `spring-cloud-starter-config` adds. What happens at start-up:

1. Spring Boot reads the service's `application.yml` and finds the import.
2. The config client sends `GET /inventory-service/default` (name and profiles from what has been read so
   far) to that address.
3. The property sources of the answer are added to the `Environment`.
4. The application context is created, with everything in place.

The service's own file therefore shrinks to **what the service must know before it can ask** (its name, the
server's address, what to do when the server does not answer) and **what belongs to its code** rather than to
its environment.

Older projects do the same with a second file, `bootstrap.yml`, and the property `spring.cloud.config.uri`.
That is the mechanism from before Spring Boot 2.4. It still works when `spring-cloud-starter-bootstrap` is
added, and you will meet it in existing systems; new code uses `spring.config.import`.

### Config first or discovery first

The address of the config server is the one address a service cannot look up in configuration. There are two
ways to give it.

| | Config first | Discovery first |
|---|---|---|
| The service knows | The config server's address | The registry's address |
| It finds the config server | Directly | By asking the registry for `config-server` (`spring.cloud.config.discovery.enabled: true`) |
| Start order | Config server, registry, services | Registry, config server, services |
| Cost | The config server needs a stable address: a DNS name or a load balancer | One more round trip at every start-up, and the registry's address cannot itself come from the config server |

This course uses config first: the registry's address is one of the things the services get from the config
server. In both styles the start order of the infrastructure matters, and scripts or an orchestrator have to
respect it.

### Property source order: who wins

A Spring `Environment` is an ordered list of property sources; a key is taken from the first source that has
it. The config server's answer is inserted into that list at a fixed place. This is the list of a running
pricing-service, top to bottom, as `/actuator/env` prints it:

```
commandLineArgs                                             --server.port=8082
systemProperties                                            -Dkey=value
systemEnvironment                                           PRICING_PORT=8082, MYSQL_PASSWORD=…
configserver:…/local-config-repo/pricing-service.yml        from the config server: the service's own file
configserver:…/local-config-repo/application.yml            from the config server: the shared file
Config resource 'class path resource [application.yml]'     the file inside the JAR
```

| Rule | Consequence |
|---|---|
| What the server sends sits **above** the file in the JAR | A value in the repository beats the same key in the service's `application.yml`. The JAR can hold a default; the repository decides. |
| What the server sends sits **below** the command line, system properties and environment variables | The person who starts the process has the last word: `--server.port=9090` or `MYSQL_PASSWORD=…` win over the repository. |
| Among the server's sources, the most specific is first | `pricing-service-sale.yml` beats `pricing-service.yml` beats `application.yml` |
| Placeholders are resolved in the **service**, at the end | A file in the repository may say `${DISCOVERY_PORT:8761}`, and each instance fills it in from its own environment |

The last row is what makes one repository usable by many machines: the repository holds the shape of the
configuration, and the few values that differ per machine come from that machine's environment.

A team that wants the repository to be final, so that nobody can override production settings from a command
line, can declare overrides on the server (`spring.cloud.config.server.overrides`); these are sent to every
client as a source of their own. Use that sparingly: an operator who cannot override a setting during an
incident will find another way.

### Configuring different profiles

A profile names a variation of the configuration: `dev`, `test`, `prod`, or a business state such as `sale`.
With a config server, profiles work like this:

- **The profile is chosen where the process is started**, not in the repository: `--spring.profiles.active=dev`
  on the command line, or the environment variable `SPRING_PROFILES_ACTIVE=dev`.
- The client sends its active profiles in the request, and the server adds the matching files:
  `GET /pricing-service/sale` returns `pricing-service-sale.yml` on top of `pricing-service.yml` and
  `application.yml`.
- A profile file holds **only what differs**. Everything else falls through to the files below it.
- The profile also still does everything it did before in the service itself: `@Profile("sale")` on a bean
  decides whether the bean exists; the file from the server gives it its settings.

```
config repository                              asked by                           gets
  application.yml                              pricing-service (no profile)       pricing-service.yml, application.yml
  application-dev.yml                          pricing-service, profile sale      pricing-service-sale.yml, pricing-service.yml, application.yml
  pricing-service.yml                          catalog-service, profile dev       catalog-service-dev.yml, application-dev.yml,
  pricing-service-sale.yml                                                        catalog-service.yml, application.yml
  catalog-service.yml
  catalog-service-dev.yml
```

**Profiles or branches for environments?** Both can separate `test` from `prod`: a file per profile on one
branch, or one set of files on a branch per environment (`label`). Prefer profiles. With branches, the
difference between two environments is a diff between branches that drifts with every merge that is
forgotten; with profiles it is a handful of small files side by side on `main`. Keep `label` for what
branches are good at: trying a change (`spring.cloud.config.label: feature(_)new-timeouts` on one instance)
and pinning a release to a tag.

### Fail-fast, `optional:` and retry

What should a service do when the config server does not answer? Stop, or start without its configuration.
Three settings decide.

| Setting | Behaviour without a config server |
|---|---|
| `spring.cloud.config.fail-fast: true` | The service does not start: `Could not locate PropertySource and the fail fast property is set, failing`. |
| `fail-fast: false` (the default) with `optional:configserver:` | The service starts with whatever is in its JAR. |
| `fail-fast: false` with a mandatory `configserver:` import | The service does not start either: an import that is not optional and cannot be loaded is an error. |

Starting without configuration is rarely what anyone wants: the service comes up with defaults, registers
nowhere or in the wrong place, and fails later in a way that is harder to read. **Fail fast** is the rule for
services. An orchestrator restarts a service that failed to start; nothing repairs one that started wrong.

Failing at the *first* refusal is too strict, though. At a cold start of the whole system the config server
may be a few seconds behind. So fail-fast is paired with a retry:

```yaml
spring:
  cloud:
    config:
      fail-fast: true
      retry:
        enabled: true
        max-attempts: 6          # the first try and five more
        initial-interval: 1000   # milliseconds before the second attempt
        multiplier: 1.5          # each wait is this many times the one before
        max-interval: 5000       # and never longer than this
```

The waits are 1 s, 1.5 s, 2.25 s, 3.4 s and 5 s: about thirteen seconds in all before the service gives up.
It is the retry with backoff of this morning's session, applied to the first request a service ever makes.

`optional:` in front of the import says "if this location cannot be loaded, go on". With fail-fast on, the
config client still fails, so the prefix does not make the server optional. What it buys is a clean way to
switch the client off, for instance in tests: with `spring.cloud.config.enabled=false` an optional import is
skipped silently, while a mandatory one is an error.

### What the config server's availability means

The config server is needed at two moments: when a service **starts** and when a service is told to
**refresh**. Between those, a running service does not talk to it. If the server goes down:

- running services keep running with the configuration they have;
- no new instance can start. That includes the instances an autoscaler wants to add during a traffic peak,
  and every instance that is restarted after a crash.

So the config server needs the same care as the registry: at least two instances behind one address, a
readiness check, and `clone-on-start` so that a broken one never receives traffic.

## 3 · Encrypted values, and what never goes into Git

### The problem with secrets in a configuration repository

A configuration repository is meant to be read: by every developer who reviews a change, by the build server,
by anybody who clones it. A database password among the settings is then readable by all of them, and it
stays readable after it has been "removed", because Git keeps every version of every file. The two usual
answers are to keep secrets somewhere else entirely (a secret manager) or to keep them in the repository
**encrypted**. Spring Cloud Config supports the second out of the box.

### `{cipher}` values and the encryption endpoints

A value that starts with `{cipher}` is cipher text. The config server holds a key, decrypts such values
**before it answers a client**, and the client receives the plain value under the same property name.

```
     in the repository                              what the service receives

  mail:                                             mail.password = s3cret-value
    password: '{cipher}9f41c0…e77a'     ─────▶
                                        config server, with the key
```

The server also does the encrypting, so nobody needs a tool or the key on a laptop:

```
POST /encrypt     body: the plain value, Content-Type: text/plain     →  the cipher text, as hexadecimal
POST /decrypt     body: the cipher text                               →  the plain value
```

Things to know:

- In YAML the value must be in quotes, `'{cipher}9f41…'`, because `{` starts a mapping. In a `.properties`
  file it is written without quotes.
- Encrypting the same value twice gives two different texts. A random part goes into every encryption, so
  nobody can see from the repository that two services share a password.
- If the server cannot decrypt a value (no key, the wrong key, a damaged text), it does not fail. It removes
  the property and sends `invalid.<property name>` with the value `<n/a>` instead. The service then starts
  without the property and fails where it needs it, for instance at its first database connection.
- Decrypting on the server is the default. With `spring.cloud.config.server.encrypt.enabled: false` the
  server passes the cipher text through and the *client* decrypts, which means every service needs the key.
  That protects the value on the wire, at the price of spreading the key.

### Symmetric and asymmetric keys

| | Symmetric | Asymmetric |
|---|---|---|
| The key | One shared secret: a long random string | A key pair, RSA, in a keystore file |
| Configuration | `encrypt.key` | `encrypt.key-store.location`, `.alias`, `.password`, `.secret` |
| Who can encrypt | Whoever has the key | Whoever has the **public** key. It can be handed out freely. |
| Who can decrypt | Whoever has the key | Only the holder of the private key: the config server |
| Effort | One environment variable | Create a keystore with `keytool`, distribute it to the server, protect its two passwords |
| Choose it when | One team runs the server and writes the secrets | Many teams add secrets, and none of them should be able to read the others' |

A key pair for the asymmetric form is made with the JDK's own tool:

```
keytool -genkeypair -alias config-key -keyalg RSA -keysize 4096 \
        -dname "CN=Config Server" -keystore config-server.p12 -storetype PKCS12 -storepass <store password>
```

With either form, the property is read very early in the server's start-up, before most of the application
context exists. Give it as an environment variable or a system property; do not expect a late property
source to deliver it in time.

### Where the key lives

Encryption only moves the problem: the repository is safe to read exactly as long as the key is not in it.
**Whoever has the repository and the key has every secret.** So the key is kept apart from the repository,
by a different mechanism, readable by fewer people:

| Place | How it reaches the server |
|---|---|
| The orchestrator's secret store (a Kubernetes `Secret`, a Docker secret) | Injected as the environment variable `ENCRYPT_KEY` or mounted as a file |
| A cloud secret manager or key service (AWS Secrets Manager or KMS, Azure Key Vault, Google Secret Manager) | Read by the deployment pipeline or by the platform and passed to the process |
| HashiCorp Vault | The same, or used as the back end for secrets instead of `{cipher}` values altogether |
| The server's machine, set by the people who operate it | An environment variable in the service definition, readable by the service account only |

`ENCRYPT_KEY` works as an environment variable without any configuration: Spring Boot's relaxed binding maps
it to the property `encrypt.key`.

In a classroom there is a fourth place, and it is the wrong one: the start script. Every participant must be
able to read the same committed cipher text, so the key has to be on every machine, and a key that is written
in a script protects nothing. A course can show the *separation* (cipher text in the repository, key given to
one process from outside) honestly only by saying that its key is not a secret.

### What never goes into Git

- **The key**, in any repository: not the configuration repository, not the config server's source code.
- **A secret in clear text**, in any file, on any branch, in any commit. History keeps it: deleting the line
  in a later commit removes nothing.
- A `.env` file with real values, a private key (`*.pem`, `id_rsa`), a keystore together with its password,
  a cloud credentials file, a database dump with customer data.
- **And if it happened anyway:** change the secret. Rewriting history hides it from new clones; it does not
  take it back from the clones, forks, caches and build logs that already have it. A secret that was pushed
  once is a secret that has leaked.

### What encryption at rest does not protect

`{cipher}` protects the value **in the repository**. It does nothing for these:

| Exposure | What to do |
|---|---|
| The server sends the decrypted value to any client that asks: `GET /order-service/default` shows it | Put authentication in front of the config server (Spring Security with HTTP Basic or mutual TLS), and keep it on a network only the services reach |
| `/decrypt` turns any cipher text into plain text for whoever can call it | The same; some teams disable the endpoint outside development |
| The value travels from server to service in clear text | TLS between them |
| The service may print it | Actuator's `env` endpoint masks values by default; never log a whole configuration object |

For secrets with higher demands (rotation, short-lived database credentials, an audit trail of every read),
a secret manager such as Vault is the better tool, and Spring Cloud Config can serve from it. Encrypted
values in Git are the pragmatic middle: far better than clear text, simple to operate, and good enough for
many teams.

## 4 · Refresh at runtime: `@RefreshScope` and `/actuator/refresh`

### A service reads its configuration once

A service asks the config server at start-up, and then never again by itself. A commit in the repository
changes the server's next answer and nothing in any running service. That is deliberate: configuration that
changed under a running application at arbitrary moments would be impossible to reason about.

There are two ways to bring a change to a running system:

| | Restart | Refresh |
|---|---|---|
| How | A rolling restart: instances are replaced one by one | `POST /actuator/refresh` to each instance |
| What changes | Everything, guaranteed: the new instance is built from the new configuration | Only what is built to change: see the table further down |
| Cost | Seconds to minutes per instance, and the capacity to run one more | Milliseconds to a few seconds, no capacity |
| Right for | Infrastructure settings: pool sizes, ports, URLs of databases, anything a library reads once | Business and operational settings: a percentage, a limit, a feature switch, a log level |

Refresh is not a replacement for restart. It is a tool for the small class of settings that somebody wants
to change *now*, without a deployment.

### What a refresh does

The endpoint `refresh` comes from Spring Cloud (the config client brings it) and must be exposed like any
other Actuator endpoint. A `POST` to it runs these steps in that instance:

1. Build a fresh `Environment` the way start-up did, which includes asking the config server again.
2. Compare it with the current one. The keys whose values differ are the result, returned as a JSON array:
   `["config.client.version", "mail.sender.reply-to"]`. An empty array means "I asked, and nothing I had
   changed".
3. Replace the property sources in the running `Environment`.
4. Publish an `EnvironmentChangeEvent`. Two things react to it out of the box: `@ConfigurationProperties`
   beans are **bound again**, and log levels under `logging.level.*` are applied.
5. Clear the **refresh scope**: every bean in it is thrown away.

`config.client.version` is the commit id; it changes with every commit, even one that touched another
service's file, so it appears in nearly every non-empty answer.

### `@RefreshScope`: a bean that can be rebuilt

A singleton is built once. If its constructor copied a setting into a field, the field keeps that value
whatever happens to the `Environment` later. `@RefreshScope` puts a bean into a scope whose instances can be
discarded:

```
                    injected into every user, once
  ReplyAddress user ───────────▶ proxy ──────────▶ target bean, built from the settings of start-up
                                   │
        POST /actuator/refresh:    │   the target is thrown away
                                   │
                    next call ─────┴──────────────▶ a new target, built from the settings of now
```

```java
@Bean
@RefreshScope
ReplyAddress replyAddress(@Value("${mail.sender.reply-to}") String address) {
    return new ReplyAddress(address);
}
```

What is injected everywhere is a proxy, and it never changes, so nothing that holds a reference needs to
know. The object behind it is created on first use and again on first use after every refresh. Three
consequences:

- **Rebuilding is lazy.** A refresh only discards. If the new setting is invalid, the failure appears with
  the next call that uses the bean, not in the answer to the refresh.
- **State is lost.** A counter or a cache inside a refresh-scoped bean starts again from nothing. Keep such
  beans stateless.
- **It needs a proxy**, so the class must be proxyable (not `final`, or injected through an interface), and
  a call from inside the bean to itself does not go through it.

### Which beans see a new value, and the record that does not

| Kind of bean | After a refresh | Why |
|---|---|---|
| In the refresh scope | Rebuilt at its next use | The scope was cleared |
| `@ConfigurationProperties` **class with setters** | Has the new values, in place, with no annotation | It is bound again: the binder calls the setters on the existing object |
| `@ConfigurationProperties` **record**, or a class bound through its constructor | **Keeps the old values** | It is immutable. Binding again would need a new object, and every bean that holds the old one would still hold the old one |
| A singleton that copied a value in its constructor or a `@Value` field | Keeps the old value | Nobody rebuilds it |
| `logging.level.*` | Applied | Spring Cloud listens for it |
| A data source, the server port, thread pools, anything a library read at start-up | Unchanged | They were built once from the old values; changing them needs a restart |

The third row is a trap that costs real teams real hours, because two good practices collide. Records are
the recommended way to write `@ConfigurationProperties`: immutable, validated, impossible to modify by
accident. And a refresh-scoped bean that is rebuilt naturally takes its settings from "the properties bean".
Put together:

```java
@ConfigurationProperties("mail.sender")
public record SenderProperties(String replyTo) { }          // bound once, through its constructor

@Bean
@RefreshScope
ReplyAddress replyAddress(SenderProperties properties) {    // rebuilt after a refresh ...
    return new ReplyAddress(properties.replyTo());          // ... from the SAME record, with the OLD value
}
```

The refresh reports the changed key, the bean is rebuilt, and it still has the old value. Nothing fails and
nothing is logged. There are three ways out, and a code base should pick one and say so:

| Way out | Cost |
|---|---|
| Make the properties class mutable (setters), and read from it at the moment of use instead of copying | The properties object can now be changed by any code that holds it; no `@RefreshScope` is needed at all |
| Keep the record, and let the refresh-scoped bean read the `Environment` itself: `@Value` parameters, or `Binder.get(environment).bind("mail.sender", SenderProperties.class)` | The record that is injected elsewhere still shows the start-up values; only the rebuilt bean is current |
| Put the record itself in the refresh scope as well | A proxy around a record is not possible (records are final), so in practice this means giving up the record |

A setters class has its own trap in the other direction: if a bean **copies** a value out of it at
construction time, the copy is stale after a refresh although the properties object is current. Read from
the properties object when the value is needed.

### One instance at a time, and Spring Cloud Bus

`POST /actuator/refresh` refreshes the instance that receives it and no other. With three instances of a
service behind a load balancer, one request refreshes one of them, chosen by chance, and the system now
answers with two different configurations. Each instance must be addressed directly: a loop over the
registry's instance list, or a job in the deployment pipeline.

**Spring Cloud Bus** removes the loop. Every service gets one more starter and a connection to a message
broker (RabbitMQ or Kafka); one `POST /actuator/busrefresh` to any instance publishes an event on the
broker, and every instance that listens refreshes itself. With the config server's monitor module, a webhook
from the Git host can publish that event on every push, so that a merged pull request reaches all instances
without anybody sending a request. The price is a broker that every service depends on for its
configuration changes. This course does not use it: with one instance per service, one request per service
is enough.

And the refresh endpoint is an operation with consequences: anybody who can `POST` to it can make an
instance re-read its configuration and rebuild beans. Like every Actuator endpoint that changes something,
it belongs behind authentication or on a management port that only operators reach.

## Interview questions

1. **What problem does Spring Cloud Config solve?**
   Configuration scattered over many services' JARs: duplicated blocks, a rebuild for every changed value,
   no history and no single answer to "what is running with what". It moves configuration into one
   repository with versions, served to the services over HTTP.

2. **What are the two halves of Spring Cloud Config?**
   The config server, a Spring Boot application with `@EnableConfigServer` that reads a repository and serves
   it over HTTP; and the config client, a starter in every service that asks the server at start-up and adds
   the answer to the `Environment`.

3. **How does a client address its configuration?**
   By application, profile and label: `GET /{application}/{profile}/{label}`. The application is
   `spring.application.name`, the profile is the active profiles, the label is a branch, tag or commit and
   defaults to the server's `default-label`.

4. **Which files does `GET /catalog-service/dev` return, and in which order?**
   `catalog-service-dev.yml`, `application-dev.yml`, `catalog-service.yml`, `application.yml`: most specific
   first. A key in several of them is taken from the first.

5. **Why is Git the default back end?**
   History, review through pull requests, revert, branches and tags, and the access control of the Git host.
   The answer to a client carries the commit id as `version`.

6. **How do you connect the server to a private remote repository?**
   `spring.cloud.config.server.git.uri` with an HTTPS address plus `username` and a token as `password`, or
   an SSH address with a private key. `search-paths` if the files are in sub-folders, `clone-on-start: true`
   so that a wrong address fails at start-up.

7. **What does the server cache?**
   A clone of the remote repository on its disk (`basedir`). It reads the files for every request and fetches
   from the remote first unless it did so within `refresh-rate` seconds. If the remote is unreachable it
   answers from the clone. With a local `file:` repository there is no clone: it reads the folder in place,
   uncommitted changes included.

8. **What does `spring.config.import: configserver:…` do, and what did projects use before it?**
   It makes Spring Boot's configuration loading ask the config server while it reads `application.yml`,
   before any bean exists. Before Spring Boot 2.4 the same was done from `bootstrap.yml` with
   `spring.cloud.config.uri`.

9. **A key is in the repository, in the service's `application.yml` and in an environment variable. Which
   wins?**
   The environment variable. Order: command line, system properties, environment variables, then the config
   server's sources (most specific first), then the file in the JAR.

10. **How do profiles work with a config server?**
    The profile is chosen where the process starts (`--spring.profiles.active`). The client sends it, and the
    server adds `<application>-<profile>.yml` and `application-<profile>.yml` on top of the unprofiled files.
    A profile file holds only what differs.

11. **What is fail-fast, and why pair it with retry?**
    `spring.cloud.config.fail-fast: true` stops a service that cannot get its configuration instead of
    letting it start with defaults. The retry (`retry.enabled: true` and its intervals) gives a config server
    that is still starting a few seconds before the service gives up.

12. **What does `optional:` in front of `configserver:` mean?**
    That a location which cannot be loaded is skipped. With fail-fast on the client still fails, so it does
    not make the server optional; it allows the client to be switched off cleanly, for example in tests.

13. **How are secrets stored in a configuration repository?**
    As `{cipher}` values. The server encrypts with `POST /encrypt`, the cipher text is committed, and the
    server decrypts before answering a client. The key is `encrypt.key` (symmetric) or a keystore
    (asymmetric), and it is never in the repository.

14. **Symmetric or asymmetric key?**
    Symmetric: one shared secret encrypts and decrypts; simple. Asymmetric: an RSA key pair; anyone with the
    public key can encrypt, only the server can decrypt. Use it when many people add secrets they should not
    be able to read back.

15. **A secret was committed in clear text and removed in the next commit. Is that enough?**
    No. It is in the history and in every clone. The secret must be changed.

16. **What does `{cipher}` not protect?**
    The value in transit from server to service, the value served to anybody who can call the server, and the
    `/decrypt` endpoint. Those need TLS, authentication and network restrictions.

17. **What does `POST /actuator/refresh` do?**
    It rebuilds the instance's `Environment` (asking the config server again), returns the keys that changed,
    binds `@ConfigurationProperties` beans again, applies log levels, and clears the refresh scope.

18. **What does `@RefreshScope` do?**
    It puts a bean behind a proxy in a scope that a refresh clears. The bean is rebuilt, from the settings of
    that moment, the next time it is used.

19. **A `@RefreshScope` bean takes a `@ConfigurationProperties` record as a parameter and still shows the old
    value after a refresh. Why?**
    The record was bound once through its constructor and is not bound again. The rebuilt bean reads the same
    old record. Use a properties class with setters, or let the bean read the `Environment` itself.

20. **You have five instances of a service. How do you refresh them all?**
    One `POST /actuator/refresh` per instance, addressed directly, not through the load balancer. Or Spring
    Cloud Bus: one `POST /actuator/busrefresh`, delivered to all instances through a message broker.

21. **Which settings are not worth refreshing?**
    Anything a library reads once at start-up: data source and pool settings, the server port, thread pools.
    Change those with a rolling restart.

22. **What happens to running services when the config server goes down?**
    Nothing: they asked at start-up and keep what they got. But no instance can start or refresh, so the
    config server is run with at least two instances.

<!-- /portal:study-notes -->

<!-- portal:hands-on-lab -->

## What you ship today

ShopCentral with its configuration in one place. The services do what they did this morning, and behind
them:

- A new application, `config-server`, serves configuration files from a Git repository on port 8888.
- catalog-service, pricing-service, inventory-service and order-service ask it at start-up. Each service's
  own `application.yml` has shrunk to its name, the config server's address, its port and its database URL.
  The Eureka, Actuator and logging settings that were written four times are written once.
- A service that cannot reach the config server tries six times over thirteen seconds and then refuses to
  start.
- The database password is in the repository as cipher text. The config server decrypts it with a key that
  is not in the repository.
- The bulk discount of pricing-service and the checkout's `accept` or `refuse` decision of order-service
  change with a commit and one request, while the services keep running.
- You know why pricing-service needed an annotation and a second look for that, and order-service needed
  nothing.

There is still no single front door: a client has to know four ports. That is tomorrow.

## Feature brief

**As** the team that runs ShopCentral, **we want** every service to read its configuration from one Git
repository through a config server, **so that** a shared setting is written once, every change has an author
and a history, no password is readable in a repository, and a business setting can be changed without a
build or a restart.

Acceptance criteria:

1. `./mvnw verify` is green with **290 tests, none skipped**: 17 in the starter, 19 in config-server, 8 in
   discovery-server, 109 in catalog-service, 27 in pricing-service, 22 in inventory-service, 88 in
   order-service.
2. `GET http://localhost:8888/pricing-service/default` answers with two property sources,
   `pricing-service.yml` on top of `application.yml`, and a `version` that is the last commit of
   `local-config-repo/`.
3. No service's own `application.yml` contains a top-level `eureka:`, `management:` or `logging:` block, and
   all four services log `Located environment: name=<service> …` when they start.
4. A service started against an address where no config server listens logs six attempts and does not
   start.
5. No file in `config-repo/` or `local-config-repo/` contains a readable password or the key;
   `GET http://localhost:8888/order-service/default` shows `shopcentral.database.password` decrypted; the
   services log in to MySQL with it.
6. After a commit in `local-config-repo/` and `POST http://localhost:8082/actuator/refresh`, the bulk
   discount of pricing-service is 8% instead of 5%. The process id of pricing-service has not changed.
7. The same two steps switch the checkout of order-service from `accept` to `refuse`, and you can say why
   order-service needed no `@RefreshScope` and pricing-service needed more than one.

How you work: a copy of the starter (or a branch), a green build after every lab, a commit after every lab if
you use Git.

## Before the session

**Stop the previous session's system first.** Run `./stop.sh` (Windows: `.\stop.cmd`) in the folder of the
session you worked in last. Its processes keep their ports otherwise, and the run script would report today's
services as up because the old ones answer its health check, while today's have failed with `Port … was
already in use`.

**You need** JDK 17 or newer, your IDE, **Git on the command line** (`git --version` prints a version in a
plain terminal; on Windows that is Command Prompt or PowerShell, not only Git Bash), and a running Docker
engine with the `mysql:8.4` image, as installed with the course's [set-up guide](../../SETUP.md).

**Open the starter.** Copy this session's `starter/` folder to a place of your own **inside your home
directory** (Colima and Rancher Desktop share only that with containers), and open the copy in your IDE as a
Maven project. The starter is this morning's session, finished, plus some code that is not today's lesson.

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
| Run one test class | `./mvnw test -pl config-server -am -Dtest=GitBackendTest -Dsurefire.failIfNoSpecifiedTests=false` | `.\mvnw.cmd test -pl config-server -am "-Dtest=GitBackendTest" "-Dsurefire.failIfNoSpecifiedTests=false"` |
| Build the JARs without tests | `./mvnw -q package -DskipTests` | `.\mvnw.cmd -q package -DskipTests` |
| Make the configuration repository | `./config-repo.sh` | `.\config-repo.cmd` |
| Make it again from `config-repo/` | `./config-repo.sh --reset` | `.\config-repo.cmd --reset` |
| Start the config server, the registry and the four services | `./run.sh` | `.\run.cmd` |
| Build again, then start | `./stop.sh` then `./run.sh --build` | `.\stop.cmd` then `.\run.cmd --build` |
| Stop everything except MySQL | `./stop.sh` | `.\stop.cmd` |
| Search the logs | `grep -h "Located environment" logs/*.log` | `findstr /C:"Located environment" logs\*.log` |

`-pl config-server -am` builds one module and the modules it needs; the last option keeps Maven from
complaining that those other modules have no test of that name. For the test of Lab 4 the module is
`pricing-service`. Running a test class from your IDE is equivalent and quicker. In PowerShell, put every
`-D…` argument that contains a dot in double quotes.

**Requests.** Every request of today is in `config-server/http/config.http`, in the order of the labs, and in
the folder *Configuration (D5-S2)* of the Postman collection. The guide also shows them as `curl` lines. In
PowerShell type `curl.exe`, not `curl`. For the two requests with a JSON body (Lab 4), use the `.http` file
or Postman on Windows: quoting JSON on a PowerShell command line differs between versions.

**Run the first build.** The tests start a MySQL container of their own, so they need Docker but not the
Compose container. The first build of today downloads the config server's libraries, JGit among them: do it
before the session, with a network. Expected, after about a minute and a half once the libraries are there:

```
[INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 19
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 109, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 3
[INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 88, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

The 22 skipped tests are today's work: five test classes carry `@Disabled("enable in Lab N")`, and each
lab's Verify removes one or two.

**Where the configuration files are: two folders, on purpose.**

| Folder | What it is | Who reads it | When you edit it |
|---|---|---|---|
| `config-repo/` | The configuration files, as part of the project. They are reviewed and versioned with the code. | The tests, straight from the folder; and the `config-repo` script | Labs 1 and 3: what you change here is the lasting result of the session |
| `local-config-repo/` | **A Git repository of its own**, made from `config-repo/` by the script: branch `main`, one commit. It is not part of the project (`.gitignore` names it). | The config server. This is what it serves. | Lab 4: you change a setting and commit, the way a team changes configuration |

One Git repository cannot sit inside another, and the labs need one that you can commit to without touching
your project. The rule that follows: **after a change in `config-repo/`, run the script with `--reset`**. It
throws `local-config-repo/` away and makes it again. Commits you made in `local-config-repo/` are lost by
that, which is what you want at that moment.

**How the system is run today.** Six JVMs, and for the first time **the order matters**.

- `run.sh` / `run.cmd` build the JARs if they are missing, start MySQL, make `local-config-repo/` if it is
  not there, start **the config server and wait for it, then the registry and wait for it, then the four
  services**, and wait until each answers its health endpoint. Logs go to `logs/`. A process that is already
  running is left alone, so calling `run` again starts only what is missing. **In the starter as shipped the
  config server serves nothing and pricing-service has no config client: the scripts work from the end of
  Lab 2.**
- After a change to the code: **stop first, then `--build`**. A JAR that is running cannot be replaced on
  Windows, and on macOS and Linux the script would find the old process and leave it alone.
- `stop.sh` stops the services first, waits until they are gone, then stops the registry and the config
  server. `stop.cmd` ends all of them at once.
- **By hand**, without any script: build the JARs once, make the repository, then one terminal per
  application, **all started from the project folder**, in this order. Wait for `Started …Application` in a
  terminal before you start the next of the first two.

  ```
  ./mvnw -q package -DskipTests                               (Windows: .\mvnw.cmd -q package -DskipTests)
  ./config-repo.sh                                            (Windows: .\config-repo.cmd)

  terminal 1:   java -Xmx256m -jar config-server/target/config-server.jar
  terminal 2:   java -Xmx256m -jar discovery-server/target/discovery-server.jar
  terminal 3:   java -Xmx256m -jar catalog-service/target/catalog-service.jar
  terminal 4:   java -Xmx256m -jar pricing-service/target/pricing-service.jar
  terminal 5:   java -Xmx256m -jar inventory-service/target/inventory-service.jar
  terminal 6:   java -Xmx256m -jar order-service/target/order-service.jar
  ```

  From Lab 3 on, terminal 1 needs the key before the `java` line:

  ```
  macOS, Linux:    export ENCRYPT_KEY=shopcentral-classroom-key-not-a-secret
  PowerShell:      $env:ENCRYPT_KEY="shopcentral-classroom-key-not-a-secret"
  ```

  Started by hand, the config server finds the repository as `file:./local-config-repo`, relative to the
  folder it is started in; that is why the folder matters. Stop one with Ctrl+C in its terminal. The services
  are started from JARs, not with `spring-boot:run`: in a build of several modules that goal also runs in
  the parent and in the two library modules, which have no `main` class, and fails there.
- **The Windows scripts have not been run on a Windows machine by the authors**, and neither has the
  `file:///C:/…` address that `run.cmd` builds for the repository; its form is taken from the library's
  documentation. If `run.cmd`, `config-repo.cmd` or `stop.cmd` misbehaves on yours, use the by-hand way;
  [Troubleshooting](#troubleshooting) has the details.

**Memory.** Each JVM is started with `-Xmx256m`; that is the scripts' default and can be changed with the
variable `JVM_ARGS`. Six JVMs beside MySQL's container, the IDE and the browser are a lot for 8 GB. For such
a machine there is a light start: `START` names the processes to start, and Labs 2 to 4 can be done with
three, except for the checkout at the end of Lab 4.

```
macOS, Linux:    START="config-server discovery-server pricing-service" ./run.sh
PowerShell:      $env:START="config-server discovery-server pricing-service"; .\run.cmd
```

**Ports and other settings.** Every port can be set from the environment.

| Variable | Default | Read by |
|---|---|---|
| `MYSQL_PORT` | 3306 | `compose.yaml` (the port published on your machine) and the four services |
| `CONFIG_PORT` | 8888 | config-server, and the four services to find it |
| `DISCOVERY_PORT` | 8761 | discovery-server, and the four services to find it |
| `CATALOG_PORT`, `PRICING_PORT`, `ORDER_PORT`, `INVENTORY_PORT` | 8081, 8082, 8083, 8084 | each service, for its own port |
| `CONFIG_GIT_URI` | the folder `local-config-repo` of the project | config-server: the repository it serves |
| `ENCRYPT_KEY` | `shopcentral-classroom-key-not-a-secret`, set by the run scripts | config-server (Lab 3) |
| `RUN_ARGS` | empty | the scripts: arguments for every process they start |
| `START` | empty: everything | the scripts: the processes to start |
| `JVM_ARGS` | `-Xmx256m` | the scripts: options for every JVM they start |
| `MYSQL_HOST`, `MYSQL_USER`, `MYSQL_PASSWORD` | `localhost`, `shopcentral`, from the repository | the services; the last two also `compose.yaml` |

```
macOS, Linux:    export MYSQL_PORT=13306 CONFIG_PORT=18888 CATALOG_PORT=18081
                 ./run.sh

PowerShell:      $env:MYSQL_PORT=13306; $env:CONFIG_PORT=18888; $env:CATALOG_PORT=18081
                 .\run.cmd
```

Set them **once per terminal window, in every terminal you use for running the system**, and change the
`@host` lines at the top of the files in the `http/` folders and the `…Url` variables of the Postman
environment to match. **One exception to "the tests do not care": run `./mvnw verify` in a terminal where
`CONFIG_PORT` is not set.** Two tests of Lab 4 start a config server on a free port, and with the variable
set, their refresh asks at your port instead (see [Troubleshooting](#troubleshooting)).

**What is already there.** So that the labs stay on today's subject, the starter has:

- The module `config-server`: its POM with `spring-cloud-config-server`, an application class that is not a
  config server yet, a nearly empty `application.yml`, its request file and its five test classes with their
  helpers (a Git repository made with JGit under `target/`, a tiny client application).
- The scripts `config-repo`, `run` and `stop`, which know the config server.
- **Three of the four services already moved**: catalog-service, inventory-service and order-service have the
  config client in their POM, the client's block in their `application.yml`, and nothing else there that
  belongs in the repository. Their files are in `config-repo/`: `catalog-service.yml`,
  `inventory-service.yml`, `order-service.yml` (160 lines of timeouts and Resilience4j settings from this
  morning, moved unchanged), and the profile files. **pricing-service is the one you move by hand.**
- `config-repo/application.yml`, the shared file, with the Actuator settings (including `refresh` in the
  list of exposed endpoints), the logging pattern and the database account. Its Eureka block is missing, and
  its password is readable.
- In every service, `src/test/resources/config/application.yml`: no config server runs during
  `./mvnw verify`, so the tests switch the client off and import the same files straight from `config-repo/`.
- In pricing-service: the helper method `settingsOfThisMoment` in `PricingConfiguration`, for Lab 4.
- `docs/configuration.md`: where every setting lives after today, and what a refresh reaches.

**Finding your way.** The starter has `TODO(lab-x.y)` comments, x the lab and y the step. IntelliJ IDEA lists
them under *View → Tool Windows → TODO*; in VS Code search for `TODO(lab-`. Reload the Maven project in the
IDE after the POM change of Lab 2.

**For the trainer: the clock.** Lab minutes include the few minutes of teaching from the study notes that
open each lab.

| Time | Block |
|---|---|
| 11:40 | Opening: one block, four copies; the feature brief (5) |
| 11:45 | Lab 1 (25) |
| 12:10 | Lab 2 (20) |
| 12:30 | Lab 3, steps 1 to 3: the readable password, `/encrypt` and `/decrypt` (10) |
| 12:40 | **Break.** Nothing in the code has changed since Lab 2: the build is green and the system is running |
| 12:55 | Lab 3, steps 4 to 7: the cipher text goes into the repository (10) |
| 13:05 | Lab 4 (25) |
| 13:30 | Ship it and wrap-up (10) |
| 13:40 | Closing recap (5) |
| 13:45 | The day's checkpoint |

The break comes 60 minutes into the session, in the middle of Lab 3, after step 3. Leave the system running
over the break. If the room is behind at 12:30, take the break after Lab 2 and do Lab 3 in one piece
afterwards; the build is green at that point too. In Lab 4, the second half (order-service and the failing
inventory) can be done on the trainer's screen alone if time is short: it changes no code.

## Lab 1 · The config server backed by a Git repository: one file per service per profile (25 min)

### Problem

Open `pricing-service/src/main/resources/application.yml`. Twenty lines of it are about Eureka, twenty more
about Actuator, and the same forty lines were in the other three services this morning, character for
character. The discount percentages at the end are a business setting inside a JAR: changing 5% to 8% is a
build and a deployment. And nothing records who changed what. Before any service can get its settings from
one place, the place has to exist, and something has to serve it.

### Concept

A config server is a Spring Boot application with `@EnableConfigServer`. It reads a Git repository and
answers `GET /{application}/{profile}` with the files that apply, most specific first:
`<service>-<profile>.yml`, `application-<profile>.yml`, `<service>.yml`, `application.yml`. The answer names
the commit. Recap in
[Study notes §1 · Spring Cloud Config](#1--spring-cloud-config-a-config-server-backed-by-a-git-repository).

### Steps

Read first. In the parent `pom.xml`, the list of modules has `config-server`. In `config-server/pom.xml`,
find `spring-cloud-config-server`: no version, the Spring Cloud BOM has it. Look into `config-repo/`: nine
files. Open `catalog-service/src/main/resources/application.yml` beside `config-repo/catalog-service.yml`:
that is what a moved service looks like, and what pricing-service will look like in fifteen minutes.

1. **`TODO(lab-1.1)` The annotation.** In
   `config-server/src/main/java/com/shopcentral/config/ConfigServerApplication.java`, replace the TODO
   comment with the annotation and add its import:

   ```java
   import org.springframework.cloud.config.server.EnableConfigServer;

   @EnableConfigServer
   ```

2. **`TODO(lab-1.2)` The repository.** In `config-server/src/main/resources/application.yml`, replace the
   TODO comment (three lines) with this block. It belongs under `spring:`, at the same depth as
   `application:`.

   ```yaml
     cloud:
       config:
         server:
           git:
             # Where the configuration is. A local repository in class; anywhere else an https:// or ssh address.
             uri: ${CONFIG_GIT_URI:file:./local-config-repo}
             # Only for a private remote repository: an account and a personal access token.
             username: ${CONFIG_GIT_USERNAME:}
             password: ${CONFIG_GIT_PASSWORD:}
             # The branch that is served when a client names none.
             default-label: main
             # For a remote repository: seconds between two fetches (0: fetch before every answer).
             refresh-rate: 0
             # Seconds to wait for a remote repository.
             timeout: 5
   ```

   Only the first property matters today. The other five are there so that pointing this server at a real
   repository tomorrow is three environment variables and no code.

3. **`TODO(lab-1.3)` The shared block.** In `pricing-service/src/main/resources/application.yml`, **cut**
   the whole `eureka:` block with its comments, from `# Service discovery.` down to
   `lease-expiration-duration-in-seconds: 15`, and delete the TODO line above it. **Paste** it into
   `config-repo/application.yml` in place of the TODO comment there. That file now starts like this:

   ```yaml
   # Service discovery. The service registers itself with the registry under spring.application.name, renews its
   # lease with a heartbeat, and keeps a copy of the registry to find the other services by name.
   eureka:
     client:
       service-url:
         defaultZone: http://localhost:${DISCOVERY_PORT:8761}/eureka/
       # How often the local copy of the registry is refreshed. Eureka's default: 30.
       registry-fetch-interval-seconds: 5
     instance:
       # On a laptop the machine's own name often does not resolve (VPN, corporate DNS). Every instance says
       # "localhost"; on real machines leave this out, or set prefer-ip-address.
       hostname: localhost
       instance-id: ${spring.application.name}:${server.port}
       # --- Shortened for a classroom, like the registry's own timings (discovery-server/application.yml).
       # A heartbeat this often. Eureka's default: 30.
       lease-renewal-interval-in-seconds: 5
       # Without a heartbeat for this long, the lease has expired. Eureka's default: 90.
       lease-expiration-duration-in-seconds: 15

   management:
   ```

   Two placeholders went with it: `${DISCOVERY_PORT:8761}` and `${spring.application.name}:${server.port}`.
   The repository does not know either value. Each service will fill them in from its own environment.

4. **`TODO(lab-1.4)` What the shared file already has.** Still in pricing-service's `application.yml`,
   **delete** the `management:` block with the TODO comment above it and the `logging:` block, and under
   `spring.datasource` delete the two lines `username:` and `password:`. Compare each with
   `config-repo/application.yml` before you delete it: it is there.

5. **`TODO(lab-1.5)` What only pricing-service needs.** **Cut** the `info:` block and, from the end of the
   file, the `pricing:` block under `shopcentral:`, and delete the TODO comment above `info:`. Paste both
   into `config-repo/pricing-service.yml` in place of its TODO line, so that the file is:

   ```yaml
   # pricing-service: what only this service needs.
   info:
     app:
       name: pricing-service
       description: Prices and discount rules of ShopCentral

   shopcentral:
     pricing:
       # The discount chain. Amounts are minor units: 500000 is INR 5,000.00 and 6000 is GBP 60.00.
       bulk:
         minimum-quantity: 3
         percent: 5
       basket:
         percent: 10
         minimum:
           INR: 500000
           GBP: 6000
   ```

   What is left in `pricing-service/src/main/resources/application.yml`, comments aside:

   ```yaml
   spring:
     application:
       name: pricing-service
     # TODO(lab-2.2) …
     datasource:
       url: jdbc:mysql://${MYSQL_HOST:localhost}:${MYSQL_PORT:3306}/pricing
     jpa:
       open-in-view: false
       hibernate:
         ddl-auto: validate

   server:
     port: ${PRICING_PORT:8082}

   shopcentral:
     database:
       name: pricing
   ```

   The name, the port, the database URL and the JPA settings stay with the code: they describe this
   application, not the environment it runs in.

6. **The profile files.** `pricing-service/src/main/resources/` still has `application-dev.yml` and
   `application-sale.yml`. Compare them with `config-repo/application-dev.yml` and
   `config-repo/pricing-service-sale.yml`, then **delete the two files in pricing-service**. One file per
   service per profile, in one place.

7. **Make the repository.**

   ```
   ./config-repo.sh                                            (Windows: .\config-repo.cmd)
   git -C local-config-repo log --oneline
   ```

   ```
   Made the configuration repository: /home/asha/shopcentral/local-config-repo
   361bcda The configuration of ShopCentral
   ```

   Your commit id is another one.

8. **Enable the test.** In `config-server/src/test/java/com/shopcentral/config/GitBackendTest.java`, delete
   the line `@Disabled("enable in Lab 1")` above the class.

### Verify

Run `GitBackendTest`, from the IDE or with:

```
./mvnw test -pl config-server -am -Dtest=GitBackendTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 2.168 s -- in com.shopcentral.config.GitBackendTest
[INFO] BUILD SUCCESS
```

Read `theBlocksThatWereIdenticalInEveryServiceAreInTheSharedFileAndNowhereElse`: it opens the four services'
own `application.yml` files and fails if one still has a top-level `eureka:`, `management:` or `logging:`.
And `aCommitIsServedWithTheNextRequestAndTheAnswerNamesTheCommit`: the test commits, asks, and compares
`version` with the commit id.

Now start the server for real, from the project folder:

```
./mvnw -q package -DskipTests                               (Windows: .\mvnw.cmd -q package -DskipTests)
java -Xmx256m -jar config-server/target/config-server.jar
```

```
… o.s.boot.tomcat.TomcatWebServer          : Tomcat started on port 8888 (http) with context path '/'
… c.s.config.ConfigServerApplication       : Started ConfigServerApplication in 1.045 seconds (process running for 1.216)
```

Ask it what pricing-service would be sent, with the first request of `config-server/http/config.http` or:

```
curl http://localhost:8888/pricing-service/default
```

```json
{"name":"pricing-service","profiles":["default"],"label":null,
 "version":"361bcdaf479e1ffc56dad91fb1314e221a18dc20","state":"",
 "propertySources":[
  {"name":"file:./local-config-repo/pricing-service.yml",
   "source":{"info.app.name":"pricing-service",
             "info.app.description":"Prices and discount rules of ShopCentral",
             "shopcentral.pricing.bulk.minimum-quantity":3,
             "shopcentral.pricing.bulk.percent":5,
             "shopcentral.pricing.basket.percent":10,
             "shopcentral.pricing.basket.minimum.INR":500000,
             "shopcentral.pricing.basket.minimum.GBP":6000}},
  {"name":"file:./local-config-repo/application.yml",
   "source":{"eureka.client.service-url.defaultZone":"http://localhost:${DISCOVERY_PORT:8761}/eureka/",
             "eureka.client.registry-fetch-interval-seconds":5,
             …
             "spring.datasource.username":"${MYSQL_USER:shopcentral}",
             "spring.datasource.password":"${MYSQL_PASSWORD:${shopcentral.database.password}}",
             "shopcentral.database.password":"shopcentral"}}]}
```

(Shown wrapped; the server sends one line.) Two files, the service's own first. `version` is the commit id
that `git log` printed. The placeholders are still placeholders. And the last line is a password that
anybody can read with one request: Lab 3.

Then with a profile, the third request of the file:

```
curl http://localhost:8888/catalog-service/dev
```

The `propertySources` are four, in this order:

```
file:./local-config-repo/catalog-service-dev.yml
file:./local-config-repo/application-dev.yml
file:./local-config-repo/catalog-service.yml
file:./local-config-repo/application.yml
```

`http://localhost:8888/actuator/health` has a component `configServer` with `"status":"UP"` and the
repository it read. Stop the server with Ctrl+C; from the next lab the scripts start it.

### Watch out

- **The annotation forgotten:** the application starts, `/actuator/health` answers, and every other request
  is a `404`: `{"status":404,"error":"Not Found","path":"/pricing-service/default"}`. Nothing in the log
  says that a config server is missing. This is the state of the starter as shipped.
- **The server started from another folder** than the project's: the default address
  `file:./local-config-repo` is relative to where the process starts. The server starts, every request is a
  `500`, `/actuator/health` says `"configServer":{… "status":"DOWN"}`, and the log has
  `No directory at file:./local-config-repo`. The scripts pass an absolute address in `CONFIG_GIT_URI`.
- **A branch that does not exist** is a `404`, not an empty answer:
  `curl http://localhost:8888/pricing-service/default/nosuchbranch`. A typo in `default-label` therefore
  stops every service from starting.
- **A service name that does not exist is not an error.** `GET /no-such-service/default` answers `200` with
  `application.yml` alone. A service whose `spring.application.name` has a typo starts with the shared
  settings and without its own.
- **The merged forms resolve placeholders on the server.** `GET /main/pricing-service-default.yml` shows
  `defaultZone: http://localhost:8761/eureka/`: the server filled `${DISCOVERY_PORT:8761}` in from *its*
  environment. A service gets the JSON form and resolves the placeholder itself. Do not debug a service's
  values with the `.yml` form.
- **`git` not found** when the script runs: it needs Git on the `PATH` of the terminal you use. The config
  server itself does not: it reads the repository with JGit.
- **YAML indentation** in step 2: `cloud:` is a child of `spring:`, two spaces in. At the left margin it is
  a new top-level key `cloud`, which nothing reads, and the server has no repository address of yours.

### Challenge

The label can be any commit. Make a second commit in `local-config-repo/` (change `percent: 10` to `12` in
`pricing-service.yml`, then `git -C local-config-repo commit -am "Basket discount 12 percent"`), and ask for
both versions: `GET /pricing-service/default` and `GET /pricing-service/default/<the first commit id>`. Which
of your settings would you want to pin to a tag in production, and which should always follow `main`? Undo
it afterwards with `./config-repo.sh --reset`.

### In the real world

The repository is remote: `CONFIG_GIT_URI=https://github.com/<organisation>/<repository>.git`, with a deploy
token in `CONFIG_GIT_PASSWORD` that can read and nothing else. A change is a pull request, and the people who
may merge to `main` of that repository are the people who may change production; treat that list as you
treat production access. The server runs with `clone-on-start: true` and a `basedir` on a real disk, at
least twice behind one address, and it is not reachable from outside the services' network: everything in
this lab was answered without a login. Teams on Kubernetes often do without a config server and mount
`ConfigMap`s and `Secret`s instead; what they give up is the single history and the refresh of Lab 4, and
what they gain is one process fewer that everything depends on.

## Lab 2 · The client side: `spring.config.import`, profiles, fail-fast and retry (20 min)

### Problem

The server answers, and nobody asks. pricing-service's `application.yml` no longer says where the registry
is or what the bulk discount is, so as it stands the service cannot start at all. It has to ask the config
server, before it does anything else, and it needs a rule for the case that nobody answers.

### Concept

`spring.config.import: configserver:<address>` makes Spring Boot ask the config server while it loads
`application.yml`, before any bean exists. What comes back sits above the file in the JAR and below the
command line and environment variables. `fail-fast: true` refuses to start without it; the retry gives the
server thirteen seconds. Recap in
[Study notes §2 · The client side](#2--the-client-side-springconfigimport-profiles-who-wins-fail-fast-and-retry).

### Steps

1. **`TODO(lab-2.1)` The dependency.** In `pricing-service/pom.xml`, replace the TODO comment with:

   ```xml
       <!-- The config client: at start-up the service asks the config server for its configuration
            (spring.config.import in application.yml), and can ask again while it runs (/actuator/refresh). -->
       <dependency>
         <groupId>org.springframework.cloud</groupId>
         <artifactId>spring-cloud-starter-config</artifactId>
       </dependency>
   ```

   Reload the Maven project in the IDE.

2. **`TODO(lab-2.2)` The client's block.** In `pricing-service/src/main/resources/application.yml`, replace
   the TODO comment (two lines) with this block, under `spring:` at the depth of `application:`:

   ```yaml
     config:
       # Ask the config server, at start-up, before any bean exists.
       import: optional:configserver:http://localhost:${CONFIG_PORT:8888}
     cloud:
       config:
         # Without its configuration: do not start.
         fail-fast: true
         # ... but not at the first refusal: the config server may still be starting.
         retry:
           enabled: true
           max-attempts: 6
           initial-interval: 1000
           multiplier: 1.5
           max-interval: 5000
   ```

   It is the block the other three services already have; compare with catalog-service's file, whose
   comments say more.

3. **Enable the test.** In `config-server/src/test/java/com/shopcentral/config/ConfigClientTest.java`, delete
   the line `@Disabled("enable in Lab 2")`.

### Verify

**The test.** `ConfigClientTest` starts the real config server on a free port and, against it, a tiny
application that has nothing but a name and the config client.

```
./mvnw test -pl config-server -am -Dtest=ConfigClientTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
… ERROR … [pricing-service] … o.s.boot.SpringApplication               : Application run failed
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.166 s -- in com.shopcentral.config.ConfigClientTest
[INFO] BUILD SUCCESS
```

The `ERROR` line belongs to the test that expects a start-up to fail. Read
`theCommandLineAndTheEnvironmentOfTheServiceStillWin`: it is the "who wins" table of the study notes as
three assertions.

**The system.** Build and start everything. This is the first time today the scripts can do it.

```
./stop.sh                                                   (Windows: .\stop.cmd)
./run.sh --build                                            (Windows: .\run.cmd --build)
```

```
The configuration repository is there: local-config-repo (1 commit(s)). --reset makes it again.
Starting config-server on port 8888 ...
config-server is up: http://localhost:8888/actuator/health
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
The shop: http://localhost:8081/api/products   orders: http://localhost:8083/api/orders
The registry: http://localhost:8761/
The configuration: http://localhost:8888/order-service/default  from file:///home/asha/shopcentral/local-config-repo
```

Every service says where its configuration came from, and from which commit:

```
grep -h "Located environment" logs/*.log                    (Windows: findstr /C:"Located environment" logs\*.log)
```

```
… [catalog-service]   … ConfigServerConfigDataLoader : Located environment: name=catalog-service, profiles=[default], label=null, version=361bcdaf479e1ffc56dad91fb1314e221a18dc20, state=
… [inventory-service] … ConfigServerConfigDataLoader : Located environment: name=inventory-service, profiles=[default], label=null, version=361bcdaf479e1ffc56dad91fb1314e221a18dc20, state=
… [order-service]     … ConfigServerConfigDataLoader : Located environment: name=order-service, profiles=[default], label=null, version=361bcdaf479e1ffc56dad91fb1314e221a18dc20, state=
… [pricing-service]   … ConfigServerConfigDataLoader : Located environment: name=pricing-service, profiles=[default], label=null, version=361bcdaf479e1ffc56dad91fb1314e221a18dc20, state=
```

`http://localhost:8761/` shows the four services registered: the registry's address reached them through
the config server. `GET http://localhost:8082/api/pricing/discount-rules` answers with
`"5% off a line of 3 or more"`: so did the percentage.

**A profile.** In a new terminal, in the project folder, start a second pricing-service with the profile
`sale`. It does not register with Eureka, so the checkout never meets it.

```
java -Xmx256m -jar pricing-service/target/pricing-service.jar --server.port=8092 --spring.profiles.active=sale --eureka.client.register-with-eureka=false
```

```
… c.s.pricing.PricingServiceApplication    : The following 1 profile is active: "sale"
… ConfigServerConfigDataLoader   : Located environment: name=pricing-service, profiles=[default], label=null, version=361bcda…
… ConfigServerConfigDataLoader   : Located environment: name=pricing-service, profiles=[sale], label=null, version=361bcda…
```

`GET http://localhost:8092/api/pricing/discount-rules` now has four rules, and the first is new:

```
1 sale             | Sale: 20% off everything
2 promotion        | 2 SKUs on promotion
3 bulk-quantity    | 5% off a line of 3 or more
4 basket-threshold | 10% off a basket that reaches the minimum
```

The profile did two things: `@Profile("sale")` in `PricingConfiguration` added the bean, and the config
server added `pricing-service-sale.yml` with its 20. Stop this instance with Ctrl+C.

**Fail-fast.** In the same terminal, start it once more and send it to an address where nobody listens:

```
java -Xmx256m -jar pricing-service/target/pricing-service.jar --server.port=8092 --CONFIG_PORT=9999
```

For thirteen seconds nothing happens. Then:

```
… ConfigServerConfigDataLoader   : Fetching config from server at : http://localhost:9999
… ConfigServerConfigDataLoader   : Exception on Url - http://localhost:9999:org.springframework.web.client.ResourceAccessException: I/O error on GET request for "http://localhost:9999/pricing-service/default": Connection refused
          (… six times in all …)
… ERROR … o.s.boot.SpringApplication               : Application run failed

org.springframework.cloud.config.client.ConfigClientFailFastException: Could not locate PropertySource and the fail fast property is set, failing
```

Count the `Fetching config` lines: six. They all carry the same time. They were written before the logging
system existed and are printed together at the end; the thirteen seconds are on your watch, not in the
timestamps.

### Watch out

- **`spring.cloud.config.retry.*` does nothing without `retry.enabled: true`.** With the four numbers and
  without the switch, the same start-up fails after one second with **one** `Fetching config` line. Try it:
  add `--spring.cloud.config.retry.enabled=false` to the command above. Nothing warns about the unused
  numbers.
- **`optional:` does not make the server optional** while fail-fast is on, as you just saw. It is there so
  that the tests can switch the client off.
- **`CONFIG_PORT` must be the same** in the terminal of the config server and in the terminal of every
  service. A service started from a new terminal without it looks at 8888.
- **The start order is real now.** A service started by hand before the config server is up waits thirteen
  seconds and dies. The scripts wait for the config server, then for the registry, before they start
  anything else.
- **The profile is chosen at the start of the process.** It cannot come from the repository: the service
  must already know its profiles to ask for its files.
- **Tests from the IDE with another working directory** than the module's folder do not find
  `file:../config-repo/…`. The import is not optional, so the failure is loud. Set the working directory of
  the run configuration to the module (`$MODULE_WORKING_DIR$` in IntelliJ IDEA).

### Challenge

What does a *running* service do when the config server goes away? Stop only the config server (macOS and
Linux: `kill $(cat .run/config-server.pid)`; Windows: close the minimised window `sbmc-config-server`), and
send `GET http://localhost:8082/api/pricing/discount-rules`. Then send
`POST http://localhost:8082/actuator/refresh` (`curl -X POST …`) and time it. Start the server again with
`./run.sh` or `.\run.cmd`, which starts only what is missing. What did the refresh answer, how long did it
take, and is that answer honest?

### In the real world

The address in `spring.config.import` is a DNS name in front of several config server instances, and it is
usually the only thing that differs between a service's environments, set by one environment variable in
the deployment. Fail-fast with retry is the standard pair; the orchestrator's restart policy is the outer
retry around it. Many teams add `spring.cloud.config.label` from the pipeline, so that a release reads the
configuration tag that was tested with it. And somebody has to answer for the config server at three in the
morning: it has become the one process without which nothing can start or scale.

## Lab 3 · Encrypted secrets, and what never goes into Git (20 min)

### Problem

One line of the shared file is different from all the others. The Eureka timings are no secret; the
database password is, and it sits in a Git repository, in clear text, and comes out of the config server
for anybody who asks.

### Concept

A value written `'{cipher}<hex>'` is cipher text. The config server makes it (`POST /encrypt`) and decrypts
it before answering a service, with a key that reaches the server from outside the repository. The
repository is safe to read exactly as long as the key is not in it. Recap in
[Study notes §3 · Encrypted values](#3--encrypted-values-and-what-never-goes-into-git).

### Steps

The system is running from Lab 2.

1. **Look at the problem**, in the file and through the server.

   ```
   grep -n "password" local-config-repo/application.yml        (Windows: findstr /N password local-config-repo\application.yml)
   curl http://localhost:8888/order-service/default
   ```

   ```
   55:    password: ${MYSQL_PASSWORD:${shopcentral.database.password}}
   61:    password: shopcentral
   ```

   The answer of the server ends with `"shopcentral.database.password":"shopcentral"`.

2. **Encrypt it.** The seventh request of `config-server/http/config.http` with the body `shopcentral`, or:

   ```
   curl -X POST -H "Content-Type: text/plain" -d shopcentral http://localhost:8888/encrypt
   ```

   ```
   b6eeb94c6d0b97d9b17a7dc1bca6bbd19e7e7d41acdff9cd38add68e028c66b9
   ```

   Yours is another text. Send the request again: another one still
   (`e4ad09d43d6e28c6196a1b7a7d2845e7c6f2fae85bddf03d7ac2886bdca4999b` here). Keep one of them; you need it
   in step 5.

3. **And back.** Send your text to `/decrypt`:

   ```
   curl -X POST -H "Content-Type: text/plain" -d b6eeb94c6d0b97d9b17a7dc1bca6bbd19e7e7d41acdff9cd38add68e028c66b9 http://localhost:8888/decrypt
   ```

   ```
   shopcentral
   ```

   Both of your texts decrypt to the same value. **Where did the server get a key from?** Open `run.sh` or
   `run.cmd` and find `ENCRYPT_KEY`. The script sets the environment variable, and Spring Boot binds
   `ENCRYPT_KEY` to the property `encrypt.key`. Read the two comment lines above it: the key is called
   `shopcentral-classroom-key-not-a-secret`, and the name is accurate. It is written in a script that every
   participant has, so it protects nothing. It is there so that the cipher text you are about to commit can
   be read on every machine in the room. What the lab shows is the separation: the cipher text in the
   repository, the key handed to one process from outside it. A real key is never in a script or a file of
   any repository; it is given to the server's process by the platform it runs on.

   **The break is here.** Leave the system running.

4. **`TODO(lab-3.1)` Say where the key comes from.** In `config-server/src/main/resources/application.yml`,
   replace the TODO comment (two lines) with:

   ```yaml
   # The key for {cipher} values. From the server's environment, never from a file in a Git repository.
   encrypt:
     key: ${ENCRYPT_KEY:}
   ```

   The variable alone was enough, as step 2 proved. The line is for the next reader of this file: it names
   the one way a key gets into this server, and its empty default says that there is no key of last resort.

5. **`TODO(lab-3.2)` Replace the password.** In **`config-repo/application.yml`** (the project's folder, not
   `local-config-repo/`), replace the TODO comment and the `password:` line below it with your cipher text,
   in single quotes:

   ```yaml
       # A SECRET: encrypted with the config server's key (POST /encrypt). The key is not in this repository.
       password: '{cipher}b6eeb94c6d0b97d9b17a7dc1bca6bbd19e7e7d41acdff9cd38add68e028c66b9'
   ```

   The line `spring.datasource.password: ${MYSQL_PASSWORD:${shopcentral.database.password}}` above it stays
   as it is: the data source takes the environment variable if there is one, and this property otherwise.

6. **Enable the test.** In `config-server/src/test/java/com/shopcentral/config/EncryptedSecretsTest.java`,
   delete the line `@Disabled("enable in Lab 3")`.

7. **Make the repository again and restart**, because `config-repo/` changed and so did the server's code:

   ```
   ./stop.sh                                                   (Windows: .\stop.cmd)
   ./config-repo.sh --reset                                    (Windows: .\config-repo.cmd --reset)
   ./run.sh --build                                            (Windows: .\run.cmd --build)
   ```

### Verify

**The test:**

```
./mvnw test -pl config-server -am -Dtest=EncryptedSecretsTest -Dsurefire.failIfNoSpecifiedTests=false
```

```
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 2.483 s -- in com.shopcentral.config.EncryptedSecretsTest
[INFO] BUILD SUCCESS
```

Read `noSecretAndNoKeyIsReadableInTheConfigurationRepository`. It reads every file of `config-repo/` and
fails on any line that sets a `password`, `secret`, `token` or `api-key` to something that is neither a
`{cipher}` value nor a placeholder, and on any mention of the key. That is a test worth having in a real
configuration repository's pipeline.

**The repository** has cipher text, in the file and in its one commit:

```
grep -n "cipher" local-config-repo/application.yml          (Windows: findstr /N cipher local-config-repo\application.yml)
```

```
60:    password: '{cipher}b6eeb94c6d0b97d9b17a7dc1bca6bbd19e7e7d41acdff9cd38add68e028c66b9'
```

**The server** hands out the plain value. `curl http://localhost:8888/order-service/default` ends with:

```
"spring.datasource.password":"${MYSQL_PASSWORD:${shopcentral.database.password}}","shopcentral.database.password":"shopcentral"}}]}
```

**The services** used it. All four came up, and each needed the password to do so:

```
grep -h "HikariPool-1 - Start completed" logs/*.log          (Windows: findstr /C:"Start completed" logs\*.log)
```

`http://localhost:8083/actuator/health` has `"db":{"status":"UP"` and a new component,
`clientConfigServer`, that lists the property sources this instance got from the server.

### Watch out

- **The quotes.** `password: {cipher}b6ee…` without quotes is not a string to YAML: `{` starts a mapping.
  The file can no longer be read as intended, and the services do not get their password.
- **A server without the key does not refuse to serve.** It drops the property and sends
  `"invalid.shopcentral.database.password":"<n/a>"` in its place; `/encrypt` answers `500`. The services
  then fail at their first database connection, with a message about MySQL and none about a key. If you
  start the config server by hand, set `ENCRYPT_KEY` first, as [Before the session](#before-the-session)
  shows.
- **`POST /encrypt` needs the body as text.** Send `Content-Type: text/plain`. A form-encoded body may be
  changed on the way: a value that ends in `=` or contains `+` comes back different.
- **The decrypted password is one request away.** `GET http://localhost:8888/order-service/default` shows it
  to anybody who can reach port 8888, and it travels from the server to the service in clear text.
  Encryption protected the repository, nothing else.
- **You edited `local-config-repo/` instead of `config-repo/`:** the running system is fine, the test still
  fails (it reads `config-repo/`), and the next `--reset` throws your change away.
- **History.** In this lab the readable password disappeared because `--reset` made a new repository with
  one commit. In a real repository it would still be in `git log -p`. The password would have to be
  changed, not hidden.
- **Windows: `config-repo.cmd --reset` says the folder is in use.** Something has it open: a config server
  that is still running, an editor, a terminal standing in that folder. Stop or close it. (Not seen by the
  authors; the script was not run on Windows.)

### Challenge

Use a key of your own. Stop the system, set `ENCRYPT_KEY` to a long phrase of yours in the terminal
(`export ENCRYPT_KEY=…`, PowerShell `$env:ENCRYPT_KEY="…"`), and start it. The services do not come up.
Find the reason in `http://localhost:8888/order-service/default` and in `logs/catalog-service.log`. Then
encrypt `shopcentral` with your key, put that text into `local-config-repo/application.yml`, commit it
(`git -C local-config-repo commit -am "Password under my own key"`), and start again. Why must
`EncryptedSecretsTest` fail with your text in `config-repo/`, and what does that say about sharing one
repository between people with different keys? Put everything back afterwards: unset the variable, and
`./config-repo.sh --reset`.

### In the real world

The key is created once, stored in the platform's secret store, and injected into the config server's
process; nobody types it and it is in no repository, wiki or chat. Teams with many contributors use a key
pair, so that anyone can encrypt a value for the repository with the public key and only the server can
read it. The config server sits behind authentication and TLS, and `/decrypt` is closed outside
development. Many organisations skip `{cipher}` and let a secret manager hold the secrets, with the
configuration repository holding only names; then rotation and auditing come with the tool. Whichever it
is, scanning every push for things that look like secrets is cheap, and the first time it fires pays for
it.

## Lab 4 · Refresh at runtime with `@RefreshScope` (25 min)

### Problem

Marketing wants the bulk discount at 8% for the weekend. The setting is in a Git repository now, so the
change is one commit. And then? pricing-service read its configuration when it started and will not look
again. A restart for one number is what central configuration was supposed to end.

### Concept

`POST /actuator/refresh` makes one instance ask the config server again and reports the keys that changed.
A bean sees the new value only if it is built for it: a bean in the refresh scope is rebuilt at its next
use, a `@ConfigurationProperties` class with setters is bound again in place, and a record is not. Recap in
[Study notes §4 · Refresh at runtime](#4--refresh-at-runtime-refreshscope-and-actuatorrefresh).

### Steps

Read first. `refresh` is already in the list of exposed Actuator endpoints in `config-repo/application.yml`,
so every service has `POST /actuator/refresh`. In
`pricing-service/src/main/java/com/shopcentral/pricing/PricingConfiguration.java`, look at
`bulkQuantityRule`: a singleton, built once from `PricingProperties`, which is a record.

1. **`TODO(lab-4.1)` The refresh scope.** In `PricingConfiguration`, add `@RefreshScope` to the two bean
   methods `bulkQuantityRule` and `basketThresholdRule`, and the import. Change nothing else yet.

   ```java
   import org.springframework.cloud.context.config.annotation.RefreshScope;
   ```

   ```java
       @Bean
       @RefreshScope
       @Order(2)
       DiscountRule bulkQuantityRule(PricingProperties properties) {
           return new BulkQuantityRule(properties.bulk().minimumQuantity(), properties.bulk().percent());
       }

       /** Last: it looks at what remains after the other rules. */
       @Bean
       @RefreshScope
       @Order(3)
       DiscountRule basketThresholdRule(PricingProperties properties) {
           return new BasketThresholdRule(properties.basket().minimum(), properties.basket().percent());
       }
   ```

2. **Enable the test and watch it fail.** In
   `pricing-service/src/test/java/com/shopcentral/pricing/config/RefreshScopeTest.java`, delete the line
   `@Disabled("enable in Lab 4")`, and run the class:

   ```
   ./mvnw test -pl pricing-service -am -Dtest=RefreshScopeTest -Dsurefire.failIfNoSpecifiedTests=false
   ```

   ```
   [ERROR] Tests run: 3, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 13.37 s <<< FAILURE! -- in com.shopcentral.pricing.config.RefreshScopeTest
   [ERROR] com.shopcentral.pricing.config.RefreshScopeTest.aChangedSettingIsUsedAfterARefreshWithoutARestart -- Time elapsed: 0.618 s <<< FAILURE!
   org.opentest4j.AssertionFailedError:

   expected: "8% off a line of 3 or more"
    but was: "5% off a line of 3 or more"
   ```

   Read the test. It changes the percentage, posts to `/actuator/refresh`, and the answer does name
   `shopcentral.pricing.bulk.percent`: the environment has the 8. The rule was thrown away and built again,
   by your method, from `properties`. And `properties` is the `PricingProperties` bean: a record, bound
   through its constructor once at start-up. A refresh does not make a new one. The rebuilt rule read the
   old record.

3. **`TODO(lab-4.2)` The settings of this moment.** Give both methods the `Environment` instead of the
   properties bean, and let them bind `shopcentral.pricing` afresh with the helper at the end of the class.
   Delete the two TODO comments.

   ```java
       @Bean
       @RefreshScope
       @Order(2)
       DiscountRule bulkQuantityRule(Environment environment) {
           PricingProperties properties = settingsOfThisMoment(environment);
           return new BulkQuantityRule(properties.bulk().minimumQuantity(), properties.bulk().percent());
       }

       /** Last: it looks at what remains after the other rules. */
       @Bean
       @RefreshScope
       @Order(3)
       DiscountRule basketThresholdRule(Environment environment) {
           PricingProperties properties = settingsOfThisMoment(environment);
           return new BasketThresholdRule(properties.basket().minimum(), properties.basket().percent());
       }
   ```

   Read `settingsOfThisMoment`: one line, `Binder.get(environment).bind("shopcentral.pricing",
   PricingProperties.class).get()`. It builds a new record from what the environment says now. `saleRule`
   keeps the `PricingProperties` bean: it is not in the refresh scope and does not pretend to change.

4. **The other test.** In `config-server/src/test/java/com/shopcentral/config/RefreshFromGitTest.java`,
   delete the line `@Disabled("enable in Lab 4")`. It does the whole chain in one test: a commit, the
   server, a refresh. Run both classes, **in a terminal where `CONFIG_PORT` is not set**:

   ```
   ./mvnw test -pl pricing-service,config-server -am -Dtest=RefreshScopeTest,RefreshFromGitTest -Dsurefire.failIfNoSpecifiedTests=false
   ```

   (PowerShell: `"-Dtest=RefreshScopeTest,RefreshFromGitTest"` in quotes.) Expected: `Tests run: 2` and
   `Tests run: 3`, no failures, `BUILD SUCCESS`.

5. **Restart with the new code.**

   ```
   ./stop.sh                                                   (Windows: .\stop.cmd)
   ./run.sh --build                                            (Windows: .\run.cmd --build)
   ```

6. **Change the bulk discount with a commit.** The rule as it is:

   ```
   curl http://localhost:8082/api/pricing/discount-rules
   ```

   ```json
   [{"position":1,"beanName":"promotionRule","key":"promotion","description":"2 SKUs on promotion"},
    {"position":2,"beanName":"bulkQuantityRule","key":"bulk-quantity","description":"5% off a line of 3 or more"},
    {"position":3,"beanName":"basketThresholdRule","key":"basket-threshold","description":"10% off a basket that reaches the minimum"}]
   ```

   Open **`local-config-repo/pricing-service.yml`** in an editor and change `percent: 5` under `bulk:` to
   `percent: 8`. Save. Then, in a terminal in the project folder (the same three commands on macOS, Linux
   and Windows):

   ```
   git -C local-config-repo status --short
   git -C local-config-repo commit -am "Bulk discount 8 percent"
   git -C local-config-repo log --oneline
   ```

   ```
    M pricing-service.yml
   [main a57531c] Bulk discount 8 percent
    1 file changed, 1 insertion(+), 1 deletion(-)
   a57531c Bulk discount 8 percent
   af7e84b The configuration of ShopCentral
   ```

   `-C local-config-repo` runs Git in that folder without a `cd`; `-a` takes every changed file that Git
   already tracks; `-m` is the message. The repository has a name and an e-mail address for its commits,
   set by the script, so this works on a machine where Git was never configured.

   The config server serves the commit at once. `curl http://localhost:8888/pricing-service/default` has
   `"version":"a57531cacd96f364897925b9e0aaaf76227c86db"` and `"shopcentral.pricing.bulk.percent":8`.

   pricing-service has not asked. `curl http://localhost:8082/api/pricing/discount-rules` still says
   `"5% off a line of 3 or more"`. It will say so for as long as it runs, unless it is told:

   ```
   curl -X POST http://localhost:8082/actuator/refresh
   ```

   ```json
   ["config.client.version","shopcentral.pricing.bulk.percent"]
   ```

   The two keys whose values changed: the commit id, and the percentage.
   `curl http://localhost:8082/api/pricing/discount-rules` again:

   ```
   {"position":2,"beanName":"bulkQuantityRule","key":"bulk-quantity","description":"8% off a line of 3 or more"}
   ```

   Same bean, same position in the chain, a new rule behind the proxy. No restart.

7. **The same for order-service, where nothing was annotated.** Open
   `order-service/src/main/java/com/shopcentral/order/checkout/application/CheckoutProperties.java`: a
   class with setters, and its Javadoc says why. In **`local-config-repo/order-service.yml`**, at the end,
   change `when-inventory-is-unavailable: accept` to `refuse`. Do not commit yet; the Verify does that at
   the right moment.

### Verify

**pricing-service's log** has the whole story of step 6, with the request id of your `POST`:

```
grep -h "Refreshed keys" logs/pricing-service.log            (Windows: findstr /C:"Refreshed keys" logs\pricing-service.log)
```

```
… [pricing-service] [nio-8082-exec-6] [9633f768-ac2e-4ad5-be43-380aef8fe9ff] o.s.cloud.endpoint.RefreshEndpoint       : Refreshed keys : [config.client.version, shopcentral.pricing.bulk.percent]
```

Open the log at that line. Just above it, under the same request id, are a `Fetching config from server`
and a `Located environment … version=a57531c…`: the service asked again, three seconds earlier.

And a quote uses the 8. Four frying pans at INR 2,499.00:

```
curl -X POST -H "Content-Type: application/json" -d '{"currencyCode": "INR", "lines": [{"sku": "PAN-26", "quantity": 4}]}' http://localhost:8082/api/pricing/quotes
```

The answer has `{"rule":"bulk-quantity","description":"8% off a line of 3 or more","sku":"PAN-26","amount":{"currencyCode":"INR","centAmount":79968}}`:
8% of 9,996.00.

**order-service, `accept` and then `refuse`.** Make inventory-service fail every request, with the request
"Every request fails with a 500" of `inventory-service/http/faults.http` or:

```
curl -X POST -H "Content-Type: application/json" -d '{"failureRate": 100}' http://localhost:8084/actuator/faults
```

Place an order: the request under "Send this FOUR times" in `order-service/http/resilience.http`, once.

```
201   {"status":"AWAITING_STOCK","orderNumber":"SC-1001", …}
```

`accept`: the order is taken without a reservation, as this morning. Now commit the edit of step 7 and tell
order-service:

```
git -C local-config-repo commit -am "Checkout refuses when inventory cannot be asked"
curl -X POST http://localhost:8083/actuator/refresh
```

```
[main 374a50b] Checkout refuses when inventory cannot be asked
 1 file changed, 1 insertion(+), 1 deletion(-)
["config.client.version","shopcentral.checkout.when-inventory-is-unavailable"]
```

Send the same order five times:

```
502 in 0.62 s   {"status":502,"title":"Bad Gateway","detail":"inventory-service answered with status 500"}
502 in 0.55 s
502 in 0.51 s
502 in 0.77 s
503 in 0.03 s   {"status":503,"title":"Service Unavailable","detail":"inventory-service is not available at the moment"}     Retry-After: 10
```

`refuse`, and on the fifth the circuit breaker of this morning: `GET http://localhost:8083/actuator/circuitbreakers`

```json
{"circuitBreakers":{"inventory":{"bufferedCalls":4,"failedCalls":4,"failureRate":"100.0%","failureRateThreshold":"50.0%","notPermittedCalls":1,"slowCallRate":"0.0%","slowCallRateThreshold":"100.0%","slowCalls":0,"slowFailedCalls":0,"state":"OPEN"}}}
```

No annotation, no code: `CheckoutProperties` has setters, and a refresh called them. This is also how the
`refuse` of this morning's Lab 4 can be set from now on, without a restart and without an environment
variable.

**Put everything back.** Switch the fault off (the last request of `faults.http`, or
`curl -X DELETE http://localhost:8084/actuator/faults`), and undo the two commits the way a team would: by
reverting them.

```
git -C local-config-repo revert --no-edit HEAD HEAD~1
git -C local-config-repo log --oneline
curl -X POST http://localhost:8082/actuator/refresh
curl -X POST http://localhost:8083/actuator/refresh
```

```
a8e9473 Revert "Bulk discount 8 percent"
a1ed6ee Revert "Checkout refuses when inventory cannot be asked"
374a50b Checkout refuses when inventory cannot be asked
a57531c Bulk discount 8 percent
af7e84b The configuration of ShopCentral
["config.client.version","shopcentral.pricing.bulk.percent"]
["config.client.version","shopcentral.checkout.when-inventory-is-unavailable"]
```

Five commits: the history of who changed the discount and who changed it back. The rule says 5% again.

### Watch out

- **A refresh does not rebind a record.** That was step 2. The same happens with any class bound through its
  constructor. `PricingProperties` injected anywhere else in pricing-service still shows the values of
  start-up; only the two rebuilt rules are current.
- **A local `file:` repository serves edits that are not committed.** Change `percent` to `9` in
  `local-config-repo/pricing-service.yml`, do not commit, and ask
  `http://localhost:8888/pricing-service/default`: it says 9, and `version` still names the last commit. So
  a forgotten commit goes unnoticed in class, and a refresh would pick the 9 up. A remote repository serves
  only what is committed and pushed. Undo it: `git -C local-config-repo checkout -- pricing-service.yml`.
- **A refresh does not remove a property source whose file has gone.** If a file disappears from what the
  service imported, its last values stay in the environment. `RefreshScopeTest` meets this: it restores the
  5% by writing it back, not by deleting its file; read the comment on `putItBack`. To take a setting away,
  set it to its default.
- **One request, one instance.** With a second catalogue instance running there would be two requests to
  send, to 8081 and to 8091.
- **A refresh while the config server is down** answers `[]` with `200`, after the retries (about
  fifteen seconds in our runs). "No keys" then does not mean "no change"; the log has the six failed attempts.
- **A refresh is not free.** Ours took three seconds, the Eureka client registered again (the
  `DiscoveryClient … registration status: 204` line right after `Refreshed keys`), and the circuit breaker's
  counters started from zero: the two failed calls before the refresh did not count towards the four that
  opened it. A breaker that is `OPEN` is closed again by a refresh.
- **Rebuilding is lazy.** An invalid new value does not show in the answer to the refresh. It shows at the
  next use of the bean.
- **`RefreshFromGitTest` fails with an empty list of keys:** `CONFIG_PORT` is set in the terminal. It fails
  at once if your own config server runs on that port, and after about thirteen seconds if nothing does. See [Troubleshooting](#troubleshooting).
- **Forgotten `--build`:** `curl -X POST …/actuator/refresh` answers with the keys and the rule stays at 5%.
  The JAR is the one from Lab 3, without the refresh scope.

### Challenge

`logging.level.*` is applied by a refresh without any annotation. Add to the end of
`local-config-repo/pricing-service.yml`

```yaml
logging:
  level:
    com.shopcentral: DEBUG
```

commit, refresh pricing-service, and ask `GET http://localhost:8082/actuator/loggers/com.shopcentral`:
`{"configuredLevel":"DEBUG","effectiveLevel":"DEBUG"}`. Now take the three lines out again
(`git -C local-config-repo revert --no-edit HEAD` does it), and refresh. The answer lists
`logging.level.com.shopcentral` as changed. Ask the logger again. Why is it still DEBUG, and what does that
tell you about settings that are *removed* rather than changed? Find two ways to get INFO back without a
restart.

### In the real world

Refresh is used for a short list of settings that somebody wants to change during business hours: limits,
percentages, feature switches, log levels. Everything else is changed by a rolling restart, which is slower
and has no surprises. Teams that refresh write the list down, because "which settings can change at run
time?" otherwise has to be answered by reading every bean. With more than one instance per service, the
request per instance is replaced by Spring Cloud Bus or by a job that walks the registry, and the Git
host's webhook triggers it on merge, so that a reviewed pull request is the whole change process. And the
endpoint is protected: a refresh is cheap for the caller and costs every instance a few seconds.

## Ship it

1. **Everything as it should be left.** The two commits of Lab 4 are reverted, no fault is switched on in
   inventory-service, and `local-config-repo/` has no uncommitted change:
   `git -C local-config-repo status --short` prints nothing. If in doubt: `./stop.sh`,
   `./config-repo.sh --reset` (Windows: `.\stop.cmd`, `.\config-repo.cmd --reset`).

2. **The whole build from scratch**, with nothing skipped, in a terminal where `CONFIG_PORT` is not set.
   Stop the system first on Windows, where a running JAR cannot be replaced:

   ```
   ./mvnw clean verify                              (Windows: .\mvnw.cmd clean verify)
   ```

   ```
   [INFO] Tests run: 17, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 109, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 27, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 22, Failures: 0, Errors: 0, Skipped: 0
   [INFO] Tests run: 88, Failures: 0, Errors: 0, Skipped: 0
   [INFO] BUILD SUCCESS
   ```

3. **No leftovers.** Search the project for `TODO(lab-` and for `@Disabled`: none should be found. Search
   `config-repo/` for `password`: one placeholder and one `{cipher}` value.
   `pricing-service/src/main/resources/` holds one YAML file.

4. **The system, as the checkpoint wants it.**

   ```
   ./stop.sh                                                   (Windows: .\stop.cmd)
   ./run.sh --build                                            (Windows: .\run.cmd --build)
   ```

5. **The acceptance criteria.** Walk the seven of the [feature brief](#feature-brief) with your neighbour as
   reviewer. For criterion 6, show the process id before and after (`cat .run/pricing-service.pid` on macOS
   and Linux, `jps -l` anywhere). For criterion 7, show `CheckoutProperties` and `PricingProperties` side by
   side.

6. **The documents.** Read `docs/configuration.md` and correct what does not match what you built; the
   cipher text in it is not yours. `docs/modules.md` has a line for `config-server`.

7. **Commit**, if you work in Git: one commit per lab is ideal. `local-config-repo/` is not part of it, and
   `.gitignore` sees to that.

## Wrap-up: what you can now do

- Explain what a config server and a config client do, and turn a Spring Boot application into a config
  server with `@EnableConfigServer`.
- Lay out a configuration repository as one file per service per profile plus a shared file, and predict
  from a request `/{application}/{profile}/{label}` which files are served in which order.
- Point the server at a local or a remote Git repository, and say what it clones, what it caches and when
  it fetches.
- Connect a service with `spring.config.import`, say which of five property sources wins for a given key,
  and choose a profile for a process.
- Configure fail-fast with a retry, and say what the config server's availability means for a running
  system and for one that is scaling.
- Encrypt a value with the server, store it as `{cipher}` text, say where the key must and must not live,
  and list what never goes into Git.
- Change a setting in a running service with a commit and `POST /actuator/refresh`, and predict for a given
  bean whether it will see the change: refresh scope, properties class with setters, record, plain
  singleton.
- Say what Spring Cloud Bus adds, and when a rolling restart is the better tool.

Three questions to take home: Where does each of your services get its configuration from today, and how
many places would you have to read to know what production runs with? Is there a secret in clear text in
one of your repositories, or in its history? And which settings of your own system would you want to
change without a deployment, if you could?

**The day's checkpoint, 13:45.** On every machine, before the questions:

| Check | Expected |
|---|---|
| `docker compose ps` | `sbmc-mysql-1 … (healthy)` |
| `./mvnw verify` (already run in Ship it) | 290 tests, `Skipped: 0` in every module, `BUILD SUCCESS` |
| `http://localhost:8888/actuator/health` | `"status":"UP"`, with the component `configServer` |
| `grep -h "Located environment" logs/*.log` (Windows: `findstr /C:"Located environment" logs\*.log`) | Four lines, one per service, each with `version=` and the same commit id |
| `git -C local-config-repo log --oneline` | The first line starts with that commit id |
| `http://localhost:8761/` | Four applications: `CATALOG-SERVICE`, `INVENTORY-SERVICE`, `ORDER-SERVICE`, `PRICING-SERVICE` |
| `http://localhost:8888/order-service/default` | `"shopcentral.database.password":"shopcentral"`, while `local-config-repo/application.yml` has `{cipher}…` |
| Change `percent: 5` to `8` in `local-config-repo/pricing-service.yml`; `git -C local-config-repo commit -am "Bulk discount 8 percent"`; `curl -X POST http://localhost:8082/actuator/refresh` | `["config.client.version","shopcentral.pricing.bulk.percent"]`, and `GET http://localhost:8082/api/pricing/discount-rules` says `8% off a line of 3 or more`. pricing-service was not restarted. |
| `http://localhost:8083/actuator/circuitbreakers` | The breaker `inventory` of this morning, `"state":"CLOSED"` |
| `POST http://localhost:8083/api/orders` (the order request of `order-service/http/resilience.http`) | `201`, `"status":"PLACED"` |

Afterwards revert the commit (`git -C local-config-repo revert --no-edit HEAD`) and refresh once more, or
leave it: tomorrow's starter makes its own repository. If a machine is not there, the fastest way to be
ready for tomorrow is tomorrow's starter, which is today, finished. Stop the system with `./stop.sh` or
`.\stop.cmd`; leave MySQL running or stop it with `docker compose down` (without `-v`: the data stays).

## Next session

**D6-S1 · Spring Cloud Gateway.** One gateway becomes the single entry point. A client of ShopCentral still
has to know four ports and which service owns which path. Tomorrow a gateway on port 8080 takes that
knowledge over: you declare routes in configuration, with predicates on path, method, header and query and
`lb://` addresses that go through the registry; add filters that rewrite paths and set headers and request
ids; write a logging filter that sees every request; and write the same routes in Java to compare. Its
settings come from the repository you built today. Its starter is this session, finished.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `run` says the config server is up, then a service `did not start`; its log ends with `Could not locate PropertySource and the fail fast property is set, failing` and, further up, `404` | The config server is not a config server: `@EnableConfigServer` is missing (Lab 1 step 1), or the JAR is older than the code (`--build`). The starter as shipped is in this state. |
| `run` says `pricing-service did not start`, and its log has no `Fetching config` line at all | pricing-service has no config client yet: Lab 2 steps 1 and 2, then `--build`. |
| A service's log: six `Fetching config from server at` lines, `Connection refused`, then the fail-fast exception | No config server at that address. It is not running, it was started after the service, or `CONFIG_PORT` differs between the two terminals. |
| `run` says `config-server did not start`, or the config server answers every request with `500`; its log has `Cannot load environment` and `No directory at file:…` | The address in `CONFIG_GIT_URI` (or the default `file:./local-config-repo`) does not lead to a Git repository, and the server's health is `DOWN` because of it. Run the `config-repo` script; start the server from the project folder; on Windows check the address that `run.cmd` printed in its last line: it must look like `file:///C:/Users/…/local-config-repo`. If that form does not work on your machine, tell the trainer what the log says: it was not tested on Windows. |
| `config-repo` script: `git` is not recognised, or Git complains about the option `-b` | Git is not on the `PATH` of this terminal, or it is older than 2.28 (the script uses `git init -b main`). Install a current Git as the set-up guide says and open a new terminal. |
| `git commit` in `local-config-repo/`: `nothing to commit` | The file was not saved, or you edited the file in `config-repo/`. `git -C local-config-repo status --short` must show ` M <file>`. |
| `git commit`: `Please tell me who you are` | `local-config-repo/` was not made by the script. Make it again with `--reset`, or set `git -C local-config-repo config user.name "…"` and `user.email`. |
| A service does not start: `Access denied for user 'shopcentral'@…` | The password did not arrive. `GET http://localhost:8888/order-service/default`: if it shows `invalid.shopcentral.database.password`, the config server has no key or another key than the one the text was encrypted with (`ENCRYPT_KEY` in the terminal the server was started from); if it shows a wrong value, the cipher text was encrypted from something else than `shopcentral`. |
| The config server's log: `Cannot decrypt key: shopcentral.database.password` | The same: no key, the wrong key, or a cipher text that was cut when it was pasted. |
| Every service fails to start right after Lab 3, and `GET http://localhost:8888/order-service/default` is an error | `config-repo/application.yml` is no longer valid YAML: the `{cipher}` value is not in single quotes, or the indentation of the line changed. Correct it, then `--reset`. |
| `POST /encrypt` answers `500` | No key. Started by hand: set `ENCRYPT_KEY` first. Started by the scripts: the variable is set to an empty value in this terminal; unset it. |
| `POST /actuator/refresh` answers `404` | `refresh` is not in the service's list of exposed endpoints: the service did not get `config-repo/application.yml` (is it asking the right server?), or you posted to the config server (8888) instead of the service. |
| `POST /actuator/refresh` answers `[]` | Nothing that this service has changed. Did you commit? In the right folder, `local-config-repo/`? Does `GET http://localhost:8888/<service>/default` show the new value? If the request took a quarter of a minute, the config server is down. |
| The refresh lists the key and the bulk rule still says 5% | Lab 4 step 3 is not done (the rule reads the record), or the JAR is older than the code. |
| `RefreshScopeTest` fails with `expected: "8% …" but was: "5% …"` | The same, in the test: step 3. |
| `RefreshFromGitTest`: both tests fail (at once, or after about thirteen seconds each) with `Expecting KeySet: [] to contain: […]` | `CONFIG_PORT` is set in the terminal (or in the IDE's run configuration). The test starts a config server on a free port and passes that port on the command line; during the refresh the environment variable wins and the client asks at your port. Unset it for the tests (`unset CONFIG_PORT`, PowerShell `Remove-Item Env:CONFIG_PORT`), or use a second terminal. |
| A test of a service fails with `Config data resource 'file [../config-repo/application.yml]' … cannot be found` | The test runs with another working directory than the module's folder. From Maven it is right by itself; in the IDE set the working directory of the run configuration to the module. |
| A test in pricing-service fails with `No Scope registered for scope name 'refresh'` | A hand-made test context without the refresh scope. `Slices.pricing()` in the tests adds `RefreshAutoConfiguration` for that reason; do the same in a slice of your own. |
| After `--reset`, a refresh reports keys you did not expect | The reset took your commits of Lab 4 away, so 8% became 5% again. That is the reset working. |
| `docker compose up`: `port is already allocated`, or a service: `Port 8082 was already in use` | Something else holds the port; often a service of an earlier run, or the second pricing-service of Lab 2 that is still running in a terminal. `./stop.sh` or `.\stop.cmd`, then look for stray `java` processes with `jps -lm`. For a port you cannot free, use the variables in [Before the session](#before-the-session). |
| The machine slows to a crawl, a service ends with `OutOfMemoryError`, or a JVM is killed while starting | Six JVMs, MySQL, an IDE and a browser on 8 GB. Close what you can. Use the light start of [Before the session](#before-the-session), or give each JVM less: `JVM_ARGS=-Xmx192m ./run.sh` (PowerShell: `$env:JVM_ARGS="-Xmx192m"` before `.\run.cmd`). Run the tests with the system stopped. |
| `./mvnw verify` fails while the system is running, on Windows: `Failed to delete …\target\….jar` | A running JAR cannot be replaced. `.\stop.cmd` first. |
| Windows: `run.cmd` starts nothing, or `stop.cmd` leaves processes behind | The scripts were not tested on Windows. Use the by-hand way of [Before the session](#before-the-session); `jps -lm` lists what is running and `taskkill /PID <id> /F` ends one. Tell the trainer what the script printed. |
| Tests: `Could not find a valid Docker environment` | The Docker engine is not running, or Testcontainers cannot find it. With Colima, the build from a terminal finds it by itself (a Maven profile in the parent POM); for tests run from the IDE, set `DOCKER_HOST` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` as the comment in that profile says. |
| PowerShell: Maven reports an unknown lifecycle phase such as `.failIfNoSpecifiedTests=false` | The `-D` argument was split at the dot. Put it in double quotes. |
| PowerShell: `curl` prints an object, or fails on `-H` | `curl` is an alias there. Use `curl.exe`, the `http/` files or Postman. |
| The IDE shows errors that the terminal build does not | Reload the Maven project after the POM change of Lab 2. The terminal build is the truth. |
| You are stuck and the room has moved on | Every lab ends green. Copy the step's code blocks from this guide, or pair with a neighbour who is green; the trainer helps you catch up at the break. The finished code of the session is in the `solution` folder on the `solution` branch, but parts of it only work once every lab is done. The next session starts from its own starter, so nothing is lost. |

<!-- /portal:hands-on-lab -->
