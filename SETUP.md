# Set-up guide

Please finish this **before the first day**. It takes about 30 minutes, most of it downloads. The last section
is a check that proves your machine is ready; if it passes, you are done.

If a step fails, see [If something fails](#if-something-fails), and tell the trainer before the first day
rather than on it.

## 1 · What to install

| Tool | Version | Check |
|---|---|---|
| JDK | 17 or newer (17, 21 or 25) | `java -version` |
| Docker Desktop, or another Docker engine with Compose v2 | current | `docker version` and `docker compose version` |
| Git | any recent | `git --version` |
| An IDE | IntelliJ IDEA (Community is enough), or VS Code with the *Extension Pack for Java* | opens a Maven project |
| An HTTP client | Postman, or the HTTP client built into IntelliJ IDEA, or the *REST Client* extension for VS Code | |

You do **not** need to install Maven, MySQL, ActiveMQ, Kafka or Redis. Maven comes with every project as the
Maven wrapper (`mvnw`), and the servers run in Docker.

**JDK.** Any distribution works (Eclipse Temurin, Oracle, Amazon Corretto, Microsoft). `java -version` and
`javac -version` must both print 17 or newer, and `JAVA_HOME` must point at that JDK.

**Docker.** Give Docker at least **6 GB of memory** and 4 CPUs (Docker Desktop: *Settings → Resources*). From
Day 4 the system is eight small Java services and four containers. On Windows, use the WSL 2 backend.

**Machine.** 16 GB of RAM is comfortable; 8 GB works if you close other applications. About 10 GB of free disk.

## 2 · Network access

The labs download from these hosts. On a company network, check that they are reachable, through the proxy
if there is one:

| Host | Used for |
|---|---|
| `repo.maven.apache.org` | Maven and every Java library |
| `registry-1.docker.io`, `auth.docker.io`, `production.cloudflare.docker.com` | Docker images |
| `github.com` | this repository |
| `start.spring.io` | Spring Initializr (Day 1) |

**Behind a proxy:** set it for Maven in `~/.m2/settings.xml` (`<proxies>`), for Docker in *Settings →
Resources → Proxies*, and for Git with `git config --global http.proxy`. If your company inspects HTTPS
traffic, its root certificate must be trusted by the JDK (`keytool -importcert` into the JDK's `cacerts`),
or Maven downloads fail with `PKIX path building failed`.

**If your company has its own Maven repository** (Artifactory or Nexus), your existing `~/.m2/settings.xml`
is used as it is; nothing in the course overrides it.

## 3 · Ports

The course uses these ports on `localhost`. Stop anything of your own that listens on them, especially a
local MySQL on 3306.

| Port | Used by | From |
|---|---|---|
| 8080 | the application, later the API gateway | Day 1 |
| 3306 | MySQL | Day 1 |
| 8081, 8082, 8083 | catalog, pricing and order services | Day 3 |
| 8084, 8087 | inventory and notification services | Day 4 |
| 8761 | discovery server (Eureka) | Day 4 |
| 8888 | config server | Day 5 |
| 6379 | Redis | Day 6 |
| 61616, 8161 | ActiveMQ and its console | Day 7 |
| 9092 | Kafka | Day 7 |

Every port can be changed with an environment variable if one cannot be freed; the guides say which.

## 4 · Get the repository

```bash
git clone https://github.com/suhvishalp/spring-boot-microservices-camel-workshop.git
cd spring-boot-microservices-camel-workshop
```

Each morning, run `git pull` before the session starts. Do your lab work in a **copy** of the session's
`starter/` folder (or on a branch of your own), so that `git pull` never conflicts with your changes.

## 5 · Download the images

Pull these once, on a good connection, so that nobody waits for a download in class:

```bash
docker pull mysql:8.4
docker pull redis:7.4-alpine
docker pull apache/activemq-classic:6.2.0
docker pull apache/kafka:4.3.1
```

The first one is needed on Day 1; the others from Day 6.

## 6 · Check your machine

This starts MySQL in Docker and runs two small tests: one checks the JDK, the other connects to MySQL. The
first run also downloads Maven and a few libraries, which proves your Maven access works.

macOS and Linux:

```bash
cd setup
docker compose up -d --wait
./mvnw test
docker compose down -v
```

Windows (PowerShell or Command Prompt):

```bat
cd setup
docker compose up -d --wait
mvnw.cmd test
docker compose down -v
```

You are ready when the output contains these lines:

```
[setup] Java 17.0.x            (or 21, or 25)
[setup] MySQL 8.4.x on port 3306
Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

Then open the `setup` folder in your IDE as a Maven project and run `SetupCheckTest` from the IDE as well.
If it is green there too, the IDE is using the right JDK.

## If something fails

| What you see | Cause and fix |
|---|---|
| `java: command not found`, or a version below 17 | The JDK is missing or an older one comes first on the `PATH`. Install JDK 17 or newer and set `JAVA_HOME`. |
| `mvnw` stops with `PKIX path building failed` | HTTPS inspection: import your company's root certificate into the JDK's `cacerts`, or ask your IT team. |
| `mvnw` cannot reach `repo.maven.apache.org` | Proxy not set for Maven: add it to `~/.m2/settings.xml`. |
| `./mvnw: Permission denied` (macOS, Linux) | `chmod +x mvnw` |
| `docker: command not found`, or `Cannot connect to the Docker daemon` | Docker is not installed or not started. Start Docker Desktop and wait until it says it is running. |
| `docker compose up` fails with `port is already allocated` or `address already in use` | Something else uses 3306, usually a local MySQL. Stop it, or use another port for the check: `MYSQL_PORT=13306` before both commands (PowerShell: `$env:MYSQL_PORT=13306`). |
| `docker pull` fails with `toomanyrequests` | Docker Hub's anonymous limit on a shared network: sign in with `docker login` and pull again. |
| The MySQL test fails with `Communications link failure` | The container is not up yet: run `docker compose ps` and wait for `healthy`, then run the test again. |
| The test is green in the terminal and red in the IDE | The IDE uses a different JDK: set the project SDK to 17 or newer. |

## What to send the trainer if you are stuck

The output of these four commands, and the error you see:

```bash
java -version
docker version
docker compose version
git --version
```
