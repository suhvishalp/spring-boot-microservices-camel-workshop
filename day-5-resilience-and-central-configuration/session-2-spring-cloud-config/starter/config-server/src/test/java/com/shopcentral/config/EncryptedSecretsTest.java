package com.shopcentral.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;

/**
 * D5-S2 Lab 3 · Encrypted secrets, and what never goes into Git. The database password of the services is in
 * the configuration repository as a {@code {cipher}} value; the key that reads it is in the config server's
 * environment ({@code ENCRYPT_KEY}) and in no file of the repository.
 */
@Disabled("enable in Lab 3")
@ConfigServerTest
class EncryptedSecretsTest {

    /** A line that sets something whose name says "secret". */
    static final Pattern SECRET_LINE = Pattern.compile("(?i)^\\s*[\\w.-]*(password|secret|token|api-?key)[\\w.-]*\\s*:\\s*(.+)$");

    @LocalServerPort
    int port;

    @Test
    void theServerEncryptsAValueAndOnlyTheKeyReadsItAgain() {
        String cipher = Json.post(port, "/encrypt", "s3cret-value").body();

        assertThat(cipher).doesNotContain("s3cret").matches("[0-9a-f]{32,}");
        // The same value encrypted twice is two different texts: nobody can tell that two secrets are equal.
        assertThat(Json.post(port, "/encrypt", "s3cret-value").body()).isNotEqualTo(cipher);
        assertThat(Json.post(port, "/decrypt", cipher).body()).isEqualTo("s3cret-value");
    }

    /** In the file: {cipher}66058677.... In the answer to a service: the password. */
    @Test
    void aCipherValueInTheRepositoryReachesTheServiceDecrypted() throws Exception {
        assertThat(Files.readString(ConfigRepository.SOURCE.resolve("application.yml")))
                .contains("password: '{cipher}").doesNotContain("password: shopcentral");

        JsonNode answer = Json.get(port, "/order-service/default");

        assertThat(Json.property(answer, "shopcentral.database.password")).isEqualTo("shopcentral");
        try (ConfigurableApplicationContext order = Services.start("order-service", port)) {
            // The shared file builds the data source's password from it; MYSQL_PASSWORD would still override.
            assertThat(order.getEnvironment().getProperty("spring.datasource.password")).isEqualTo("shopcentral");
        }
        try (ConfigurableApplicationContext order = Services.start("order-service", port,
                "--MYSQL_PASSWORD=from-the-environment")) {
            assertThat(order.getEnvironment().getProperty("spring.datasource.password"))
                    .isEqualTo("from-the-environment");
        }
    }

    /**
     * What never goes into Git: a secret anybody can read, and the key. Every line of the repository that sets
     * a password, secret, token or API key is a {@code {cipher}} value or a placeholder for the environment.
     */
    @Test
    void noSecretAndNoKeyIsReadableInTheConfigurationRepository() throws Exception {
        for (Path file : ConfigRepository.files()) {
            String text = Files.readString(file);
            assertThat(text).as(file + " must not contain the key").doesNotContain(ConfigRepository.KEY)
                    .doesNotContain("encrypt.key").doesNotContain("ENCRYPT_KEY=");
            for (String line : text.lines().filter(line -> !line.stripLeading().startsWith("#")).toList()) {
                var matcher = SECRET_LINE.matcher(line);
                if (matcher.matches()) {
                    assertThat(matcher.group(2)).as(file.getFileName() + ": " + line.strip())
                            .matches("('\\{cipher}[0-9a-f]+'|\\$\\{.+})");
                }
            }
        }
        // The server's own file names the variable the key comes from, not the key.
        assertThat(Files.readString(Path.of("src/main/resources/application.yml")))
                .contains("key: ${ENCRYPT_KEY:}").doesNotContain(ConfigRepository.KEY);
    }

    /**
     * A second server on the same repository, started without the key: it cannot serve the secret, and does not
     * pretend to. The value is left out and reported as invalid; everything else is served as before.
     */
    @Test
    void aServerWithoutTheKeyCannotServeTheSecret() {
        try (ConfigurableApplicationContext keyless = SpringApplication.run(ConfigServerApplication.class,
                "--server.port=0", "--encrypt.key=", "--spring.cloud.config.server.git.uri="
                        + Repositories.SERVED.uri())) {
            int keylessPort = Integer.parseInt(keyless.getEnvironment().getProperty("local.server.port"));

            JsonNode answer = Json.get(keylessPort, "/order-service/default");

            assertThat(Json.property(answer, "shopcentral.database.password")).isNull();
            assertThat(Json.property(answer, "invalid.shopcentral.database.password")).isEqualTo("<n/a>");
            assertThat(Json.property(answer, "shopcentral.order.daily-limit")).isEqualTo("25");
            assertThat(Json.post(keylessPort, "/encrypt", "anything").statusCode()).isGreaterThanOrEqualTo(400);
        }
    }
}
