# ShopCentral · starter of D2-S1

ShopCentral as it stands at the end of Day 1: one Spring Boot application (`shopcentral-app`) with its own
starter (`shopcentral-starter`, a request id on every request), Spring MVC on an embedded Tomcat and a
connection to MySQL. The catalogue, prices and orders are still in memory.

Today it gets a REST API for products with one error contract. Follow the session guide, `README.md` one
folder up; a `TODO` marker in the code names its lab and step, as in `lab-3.2`.

```
docker compose up -d --wait                           # MySQL 8.4 with one database per service
./mvnw verify                                         # every module, with its tests (they start their own MySQL)
java -jar shopcentral-app/target/shopcentral.jar      # http://localhost:8080
```

On Windows use `.\mvnw.cmd` in place of `./mvnw`.

Other ports, when 3306 or 8080 are taken (PowerShell: `$env:MYSQL_PORT=13306` and `$env:SERVER_PORT=18080`
first, then the plain commands):

```
MYSQL_PORT=13306 docker compose up -d --wait
MYSQL_PORT=13306 SERVER_PORT=18080 java -jar shopcentral-app/target/shopcentral.jar
```

| Folder | What is in it |
|---|---|
| `shopcentral-app/` | the application: `catalog`, `pricing`, `order` and `shared` under `com.shopcentral` |
| `shopcentral-starter/` | the starter written on Day 1 |
| `docs/api-design.md` | the design of the product resource, completed in Lab 2 |
| `http/` | request files for IntelliJ IDEA and the VS Code REST Client |
| `postman/` | the Postman collection and its environment |
| `feeds/` | a supplier feed to import |
| `compose.yaml`, `docker/` | MySQL |

Needs a JDK 17 or newer and Docker. Maven is not needed: `./mvnw` downloads it.
