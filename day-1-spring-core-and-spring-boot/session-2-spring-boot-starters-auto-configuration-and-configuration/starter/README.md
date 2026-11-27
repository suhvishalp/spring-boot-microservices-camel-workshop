# ShopCentral: the starter of D1-S2

ShopCentral as Session 1 left it: the same classes, created and wired by the Spring container. No Spring Boot
yet, and the HTTP layer is still the plain one on the JDK's `HttpServer`. The session guide, one folder up,
turns it into a Spring Boot application lab by lab.

```
./mvnw verify                                    # the tests
./mvnw -q compile exec:java                      # runs on http://localhost:8080
SERVER_PORT=18080 ./mvnw -q compile exec:java    # or on another port
```

On Windows use `.\mvnw.cmd`, and set a variable with `$env:SERVER_PORT=18080` first.

| Folder | What it is |
|---|---|
| `src/` | The application and its tests. |
| `http/` | Requests to try, for the HTTP client of your IDE. |
| `feeds/` | A sample supplier feed. |
| `docs/handwritten-register.md` | What Session 1 found built by hand, and the lab that hands each line to a framework. |
| `compose.yaml`, `docker/` | MySQL 8.4 with one database per service, used from Lab 4. |
| `prebuilt/lab-1`, `lab-4`, `lab-5` | Code that is not the lesson. Each of these labs starts by moving its folder into the project. |
| `prebuilt/warm-up` | A POM that downloads the session's libraries before the session. |

Needs a JDK 17 or newer and Docker. Maven is not needed: `./mvnw` downloads it.
