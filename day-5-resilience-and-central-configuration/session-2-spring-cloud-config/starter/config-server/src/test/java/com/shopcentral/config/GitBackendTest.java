package com.shopcentral.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * D5-S2 Lab 1 · The config server backed by a Git repository: one file per service per profile, and
 * {@code application.yml} for what all services share.
 */
@Disabled("enable in Lab 1")
@ConfigServerTest
class GitBackendTest {

    static final List<String> SERVICES = List.of("catalog-service", "pricing-service", "inventory-service",
            "order-service");

    @LocalServerPort
    int port;

    /** What a service is sent at start-up: its own file and the shared one, the more specific first. */
    @Test
    void aServiceIsServedItsOwnFileOnTopOfTheSharedOne() {
        JsonNode answer = Json.get(port, "/pricing-service/default");

        assertThat(answer.get("name").asString()).isEqualTo("pricing-service");
        assertThat(Json.files(answer)).containsExactly("pricing-service.yml", "application.yml");
        assertThat(Json.property(answer, "shopcentral.pricing.bulk.percent")).isEqualTo("5");
        assertThat(Json.property(answer, "eureka.instance.lease-renewal-interval-in-seconds")).isEqualTo("5");
    }

    @Test
    void aProfileAddsItsFilesOnTopOfThose() {
        assertThat(Json.files(Json.get(port, "/catalog-service/dev"))).containsExactly(
                "catalog-service-dev.yml", "application-dev.yml", "catalog-service.yml", "application.yml");
        assertThat(Json.files(Json.get(port, "/pricing-service/sale"))).containsExactly(
                "pricing-service-sale.yml", "pricing-service.yml", "application.yml");
        assertThat(Json.property(Json.get(port, "/pricing-service/sale"), "shopcentral.pricing.sale.percent"))
                .isEqualTo("20");
    }

    /** A service's own file wins where both say something: the list of Actuator endpoints. */
    @Test
    void whatAServiceSaysItselfWinsOverTheSharedFile() {
        assertThat(Json.property(Json.get(port, "/pricing-service/default"),
                "management.endpoints.web.exposure.include")).isEqualTo("health,info,metrics,loggers,mappings,refresh");
        assertThat(Json.property(Json.get(port, "/catalog-service/default"),
                "management.endpoints.web.exposure.include")).endsWith(",refresh,catalog");
    }

    /** What was in four files is in one: no service's own application.yml has these blocks any more. */
    @Test
    void theBlocksThatWereIdenticalInEveryServiceAreInTheSharedFileAndNowhereElse() throws Exception {
        JsonNode shared = Json.get(port, "/application/default");
        assertThat(Json.files(shared)).containsExactly("application.yml");
        assertThat(Json.property(shared, "eureka.client.service-url.defaultZone")).contains("/eureka/");
        assertThat(Json.property(shared, "management.endpoint.health.show-details")).isEqualTo("always");
        assertThat(Json.property(shared, "logging.pattern.correlation")).contains("requestId");

        for (String service : SERVICES) {
            assertThat(ConfigRepository.SOURCE.resolve(service + ".yml")).exists();
            String own = Files.readString(Path.of("..", service, "src/main/resources/application.yml"));
            assertThat(own.lines().filter(line -> !line.stripLeading().startsWith("#")))
                    .as(service + "'s own application.yml")
                    .noneMatch(line -> line.startsWith("eureka:") || line.startsWith("management:")
                            || line.startsWith("logging:"));
            assertThat(Path.of("..", service, "src/main/resources/application-dev.yml")).doesNotExist();
        }
    }

    /** It is a Git repository: the answer says which commit it is, and a new commit is served at once. */
    @Test
    void aCommitIsServedWithTheNextRequestAndTheAnswerNamesTheCommit() {
        String commit = Repositories.SERVED.change("pricing-service.yml", "percent: 10", "percent: 12");
        try {
            JsonNode answer = Json.get(port, "/pricing-service/default");

            assertThat(Json.property(answer, "shopcentral.pricing.basket.percent")).isEqualTo("12");
            assertThat(answer.get("version").asString()).isEqualTo(commit);
        } finally {
            Repositories.SERVED.change("pricing-service.yml", "percent: 12", "percent: 10");
        }
    }

    /** A file can also be asked for as it would look to a service: {@code /{label}/{application}-{profile}.yml}. */
    @Test
    void theResultCanBeReadAsOneYamlDocument() {
        String yaml = Json.text(port, "/main/inventory-service-default.yml").body();

        assertThat(yaml).contains("fault-injection:").contains("lease-renewal-interval-in-seconds: 5");
    }

    @Test
    void healthSaysWhetherTheRepositoryCanBeRead() {
        JsonNode health = Json.get(port, "/actuator/health");

        assertThat(health.get("status").asString()).isEqualTo("UP");
        assertThat(health.get("components").get("configServer").get("status").asString()).isEqualTo("UP");
    }
}
