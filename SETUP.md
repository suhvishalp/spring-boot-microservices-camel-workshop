# Set-up guide

Do these nine steps in order, **before the first day**. Each step installs one thing and then checks it; go
on to the next step only when the check passes. Allow about 45 minutes, most of it downloads.

If a check fails, look in [If a check fails](#if-a-check-fails). If you are still stuck, send the trainer
what [the last section](#what-to-send-the-trainer-if-you-are-stuck) asks for, before the first day rather
than on it.

**Your machine:** 16 GB of RAM is comfortable (8 GB works if you close other applications), about 10 GB of
free disk, and permission to install software.

**On a company network,** read [Company networks and proxies](#company-networks-and-proxies) first.

| Step | You install | Minutes |
|---|---|---|
| 1 | JDK 17 | 5 |
| 2 | Git | 3 |
| 3 | A Docker engine | 10 |
| 4 | An IDE | 5 |
| 5 | An HTTP client | 3 |
| 6 | The course repository | 2 |
| 7 | The Docker images | 5–10 |
| 8 | Nothing: the machine check | 5 |
| 9 | Nothing: the same check from your IDE | 3 |

You do **not** install Maven, MySQL, ActiveMQ, Kafka or Redis. Maven comes inside every project as the Maven
wrapper (`mvnw`), and the servers run in Docker.

Type the commands in a terminal: **Terminal** on macOS and Linux, **PowerShell** on Windows.

---

## Step 1 · JDK 17

Skip the install if you already have JDK 17, 21 or 25; run the check to find out.

**Install**

- **Windows:** download the *JDK 17 (LTS)* `.msi` for Windows x64 from <https://adoptium.net/temurin/releases/?version=17>
  and run it. In the installer, switch on **Set JAVA_HOME variable** and **Add to PATH**.
- **macOS:** download the *JDK 17 (LTS)* `.pkg` from the same page (choose *aarch64* for Apple silicon,
  *x64* for Intel) and run it. With Homebrew: `brew install --cask temurin@17`.
- **Linux (Ubuntu, Debian):** `sudo apt install openjdk-17-jdk`

Close the terminal and open a new one, so that it sees the new JDK.

**Check**

```bash
java -version
javac -version
```

Both must print version 17 or newer, for example:

```
openjdk version "17.0.13" 2024-10-15
javac 17.0.13
```

Then check `JAVA_HOME`:

- Windows: `echo $env:JAVA_HOME`
- macOS, Linux: `echo $JAVA_HOME`

It should print the folder of the JDK you just checked. If it prints nothing on macOS, add this line to
`~/.zshrc` and open a new terminal: `export JAVA_HOME=$(/usr/libexec/java_home -v 17)`

## Step 2 · Git

**Install**

- **Windows:** download and run the installer from <https://git-scm.com/download/win>; the default options are fine.
- **macOS:** run `xcode-select --install`, or with Homebrew `brew install git`.
- **Linux:** `sudo apt install git`

**Check**

```bash
git --version
```

It prints a version, for example `git version 2.47.1`.

## Step 3 · A Docker engine

The course needs the `docker` and `docker compose` commands and a running engine. Choose **one** option.
Docker Desktop needs a paid subscription in larger companies; if you are not sure you may use it, choose
option B or C.

### Option A · Docker Desktop (Windows, macOS, Linux)

1. Download it from <https://www.docker.com/products/docker-desktop/> and install it. On Windows keep
   **Use WSL 2** switched on, and restart when asked.
2. Start Docker Desktop and wait until it shows *Engine running*.
3. Open *Settings → Resources* and set **Memory to 6 GB or more** and **CPUs to 4**, then *Apply & restart*.
   (On Windows with WSL 2 there is no memory slider; the default is enough.)

### Option B · Rancher Desktop (Windows, macOS, Linux; free)

1. Download it from <https://rancherdesktop.io/> and install it.
2. On first start it asks for a container engine: choose **dockerd (moby)**, not containerd. Kubernetes can
   be switched off; the course does not use it.
3. In *Preferences → Virtual Machine* set **Memory to 6 GB or more** and **CPUs to 4** (macOS and Linux).
4. Wait until the progress bar at the bottom has finished, then open a new terminal.

### Option C · Colima (macOS, Linux; free, command line only)

With Homebrew:

```bash
brew install colima docker docker-compose
mkdir -p ~/.docker/cli-plugins
ln -sfn "$(brew --prefix)/opt/docker-compose/bin/docker-compose" ~/.docker/cli-plugins/docker-compose
colima start --cpu 4 --memory 6 --disk 30
```

Then add these two lines to `~/.zshrc` (or `~/.bashrc`) and open a new terminal. Some of the course's tests
start their own MySQL container, and these lines tell them where Colima's engine is.

```bash
export DOCKER_HOST="unix://${HOME}/.colima/default/docker.sock"
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
```

After a restart of the machine, run `colima start` again before you use Docker.

### Check (every option)

```bash
docker version
docker compose version
docker run --rm hello-world
```

- `docker version` prints a **Client** section and a **Server** section. If the Server section is missing,
  the engine is not running.
- `docker compose version` prints `Docker Compose version v2.…` (version 2 or newer).
- The last command prints `Hello from Docker!`.

## Step 4 · An IDE

Skip this if you already use one of these.

**Install one**

- **IntelliJ IDEA** (recommended; the free edition is enough): <https://www.jetbrains.com/idea/download/>
- **VS Code**: <https://code.visualstudio.com/>, then install the **Extension Pack for Java** from the
  Extensions view.

**Check**

Start the IDE once and let it finish its first-run set-up. The real check is Step 9.

## Step 5 · An HTTP client

The labs send requests to the services. Use whichever you prefer:

- **Postman:** download it from <https://www.postman.com/downloads/>. A collection for the course is in the repository.
- **IntelliJ IDEA Ultimate:** nothing to install; it opens the `.http` files in the repository.
- **VS Code:** install the **REST Client** extension; it opens the same `.http` files.

**Check**

Send a `GET` request to `https://start.spring.io/actuator/info` from your client. You get `200` and a JSON
answer. (This also shows that Spring Initializr, used on Day 1, is reachable from your network.)

## Step 6 · The course repository

**Install**

Choose a folder for the course, with no spaces in its path, and run:

```bash
git clone https://github.com/suhvishalp/spring-boot-microservices-camel-workshop.git
cd spring-boot-microservices-camel-workshop
```

**Check**

```bash
git status
```

It prints `On branch main` and `nothing to commit, working tree clean`.

Keep the repository, and the copies you work in, **inside your home folder** (for example `Documents`).
Some Docker engines, Colima among them, share only the home folder with their containers, and MySQL then
starts without its databases.

Each morning of the course, run `git pull` in this folder before the session starts. Do your lab work in a
**copy** of the session's `starter/` folder, so that `git pull` never conflicts with your changes.

## Step 7 · The Docker images

Pull the images once, on a good connection, so that nobody waits for a download in class.

**Install**

```bash
docker pull mysql:8.4
docker pull redis:7.4-alpine
docker pull apache/activemq-classic:6.2.0
docker pull apache/kafka:4.4.0
docker pull testcontainers/ryuk:0.14.0
```

**Check**

```bash
docker image ls
```

The list contains `mysql`, `redis`, `apache/activemq-classic`, `apache/kafka` and `testcontainers/ryuk`
(a small helper that the course's tests use to clean up after themselves).

## Step 8 · The machine check

This step proves that everything works together. It starts MySQL in Docker and runs two small tests: one
checks the JDK, the other connects to MySQL. The first run also downloads Maven and a few libraries, which
proves that Maven can reach the internet from your machine.

First make sure nothing of your own uses port 3306: stop a local MySQL if you have one.

**Run**, from the repository folder:

macOS and Linux:

```bash
cd setup
docker compose up -d --wait
./mvnw test
```

Windows:

```powershell
cd setup
docker compose up -d --wait
.\mvnw.cmd test
```

**Check**

The output ends with these lines (your version numbers may differ in the last digits):

```
[setup] Java 17.0.13+11
[setup] MySQL 8.4.x on port 3306
Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

Leave MySQL running for Step 9.

**Then download the course's libraries**, so that the first build on Day 1 does not wait for them. From the
repository folder (about 3 minutes, a few hundred megabytes):

macOS and Linux:

```bash
cd day-1-spring-core-and-spring-boot/session-2-spring-boot-starters-auto-configuration-and-configuration/starter
./mvnw -f prebuilt/warm-up/pom.xml dependency:go-offline
```

Windows:

```powershell
cd day-1-spring-core-and-spring-boot\session-2-spring-boot-starters-auto-configuration-and-configuration\starter
.\mvnw.cmd -f prebuilt\warm-up\pom.xml dependency:go-offline
```

It ends with `BUILD SUCCESS`.

**And the libraries of the later days** (Spring Cloud from Day 4, Camel, ActiveMQ and Kafka clients from
Day 7). This builds the last session's starter without running its tests, which downloads everything the
course uses; nothing needs to be running. Go back to the repository folder first:

macOS and Linux:

```bash
cd day-8-enterprise-integration-patterns-with-camel/session-2-aggregation-dynamic-routing-and-best-practices/starter
./mvnw -q -DskipTests verify
```

Windows:

```powershell
cd day-8-enterprise-integration-patterns-with-camel\session-2-aggregation-dynamic-routing-and-best-practices\starter
.\mvnw.cmd -q -DskipTests verify
```

It prints nothing when it succeeds; a few minutes on a first run. Then delete the `target` folders it made, or
leave them: every session is worked in a copy of its starter, so they do no harm.

## Step 9 · The same check from your IDE

1. Open the `setup` folder in your IDE (**File → Open**, choose the `setup` folder) and wait until it has
   imported the Maven project.
2. Open `src/test/java/setup/SetupCheckTest.java`.
3. Run the test class: the green arrow beside the class name in IntelliJ IDEA, or **Run Test** above the
   class in VS Code.

**Check**

Both tests are green. This shows the IDE uses the right JDK and can reach Docker.

Then stop MySQL, from the `setup` folder in the terminal:

```bash
docker compose down -v
```

---

## You are ready when

- [ ] `java -version` and `javac -version` print 17 or newer
- [ ] `docker run --rm hello-world` prints `Hello from Docker!`
- [ ] `docker image ls` shows the five images
- [ ] Step 8 ends with `Tests run: 2, Failures: 0` and `BUILD SUCCESS`
- [ ] Step 9 is green in your IDE

## Ports the course uses

Keep these ports on `localhost` free during the course, especially 3306 if you have a local MySQL.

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

## Company networks and proxies

The set-up and the labs download from these hosts. Ask your IT team to confirm they are reachable:

| Host | Used for |
|---|---|
| `repo.maven.apache.org` | Maven and every Java library |
| `registry-1.docker.io`, `auth.docker.io`, `production.cloudflare.docker.com` | Docker images |
| `github.com` | the course repository |
| `start.spring.io` | Spring Initializr (Day 1) |

- **Proxy:** set it in three places. Maven: a `<proxies>` entry in `~/.m2/settings.xml`. Docker: the proxy
  settings of your Docker engine. Git: `git config --global http.proxy http://host:port`.
- **HTTPS inspection:** if your company inspects HTTPS traffic, its root certificate must be imported into
  the JDK (`keytool -importcert -cacerts -file company-root.crt -alias company-root`), or Maven fails with
  `PKIX path building failed`.
- **Company Maven repository (Artifactory, Nexus):** your existing `~/.m2/settings.xml` is used as it is;
  nothing in the course overrides it.

## If a check fails

| Step | What you see | Cause and fix |
|---|---|---|
| 1 | `java: command not found`, or a version below 17 | The JDK is missing, or an older one comes first on the `PATH`. Install JDK 17, set `JAVA_HOME`, open a new terminal. |
| 1 | `java` is 17 but `javac` is not found | A JRE is installed, not a JDK. Install the JDK. |
| 3 | `docker: command not found` | The engine is not installed, or the terminal was open before the install: open a new one. |
| 3 | `Cannot connect to the Docker daemon` | The engine is not running. Start Docker Desktop or Rancher Desktop, or run `colima start`, and wait until it is up. |
| 3 | `docker: 'compose' is not a docker command` (Colima) | The Compose plugin is not linked: run the `mkdir` and `ln` lines of Option C again. |
| 3, 7 | `toomanyrequests` on a pull | Docker Hub's limit for anonymous downloads on a shared network: run `docker login` and pull again. |
| 7 | A pull hangs or times out | Proxy not set for the Docker engine; see *Company networks and proxies*. |
| 8 | `./mvnw: Permission denied` | `chmod +x mvnw` |
| 8 | `PKIX path building failed` | HTTPS inspection: import your company's root certificate into the JDK. |
| 8 | Maven cannot reach `repo.maven.apache.org` | Proxy not set for Maven: add it to `~/.m2/settings.xml`. |
| 8 | `port is already allocated` or `address already in use` | Something else uses 3306, usually a local MySQL. Stop it. If you cannot, use another port for the check: run `export MYSQL_PORT=13306` (PowerShell: `$env:MYSQL_PORT=13306`) and then both commands again. |
| 8 | `Communications link failure` | MySQL is not up yet: run `docker compose ps`, wait for `healthy`, run the test again. |
| later | The application fails with `Access denied for user … to database 'catalog'` | MySQL started without its set-up script, because the project is outside the folder your Docker engine shares. Move the project into your home folder, then `docker compose down -v` and `docker compose up -d --wait`. |
| later | A build fails with `Failed to start bean 'httpApiLifecycle'` or `Address already in use` | A `SERVER_PORT` variable is set in that terminal, or another program uses port 8080. Unset the variable, or stop the other program. |
| 8 | `Could not find a valid Docker environment` (Colima, later in the course) | The two `export` lines of Option C are missing from your shell profile. |
| 9 | Green in the terminal, red in the IDE | The IDE uses another JDK. IntelliJ IDEA: *File → Project Structure → SDK*, choose 17. VS Code: *Java: Configure Java Runtime*. |

## What to send the trainer if you are stuck

The number of the step that fails, the error you see, and the output of:

```bash
java -version
docker version
docker compose version
git --version
```
