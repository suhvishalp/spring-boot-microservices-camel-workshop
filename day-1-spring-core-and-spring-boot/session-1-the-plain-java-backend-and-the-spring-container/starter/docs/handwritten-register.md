# The register of what was built by hand

Your deliverable for Lab 1. Each line is something `ShopCentralApplication` or the `shared` package does itself,
with plain Java and no framework. Find at least twelve; three are filled in to show the form.

Leave the last column empty for now. You fill it in as the course hands each line to a framework, starting with
Lab 2 today.

| # | Built by hand | Where in the code | Handed over in |
|---|---|---|---|
| 1 | Creating every object, in dependency order | `ShopCentralApplication.start`: about 25 `new` | |
| 2 | Passing each object to the objects that need it | constructor arguments in `start` | |
| 3 | | | |
| 4 | | | |
| 5 | | | |
| 6 | | | |
| 7 | | | |
| 8 | Reading settings: file, system property, environment | `shared/config/AppConfig` | |
| 9 | | | |
| 10 | | | |
| 11 | | | |
| 12 | | | |
| 13 | | | |
| 14 | | | |
| 15 | | | |

Where to look: the comments in `ShopCentralApplication.start`, the properties in `pom.xml`, `logback.xml`, and
the packages `shared/config`, `shared/http` and every `infrastructure`.
