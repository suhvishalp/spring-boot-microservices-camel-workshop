package com.shopcentral.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.ServerSocket;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;

/**
 * D5-S2 Lab 2 · The client side: {@code spring.config.import}, profiles, fail-fast and retry. A small service
 * with nothing but the config client starts under the name of a real service and reads from the real server.
 */
@Disabled("enable in Lab 2")
@ConfigServerTest
@ExtendWith(OutputCaptureExtension.class)
class ConfigClientTest {

    @LocalServerPort
    int port;

    @Test
    void aServiceGetsItsOwnFileAndTheSharedOneByItsName() {
        try (ConfigurableApplicationContext pricing = Services.start("pricing-service", port)) {
            Environment environment = pricing.getEnvironment();

            assertThat(environment.getProperty("shopcentral.pricing.bulk.percent")).isEqualTo("5");
            assertThat(environment.getProperty("eureka.instance.lease-renewal-interval-in-seconds")).isEqualTo("5");
            // Another service's settings were not sent.
            assertThat(environment.getProperty("shopcentral.order.daily-limit")).isNull();
        }
        try (ConfigurableApplicationContext order = Services.start("order-service", port)) {
            assertThat(order.getEnvironment().getProperty("shopcentral.order.daily-limit")).isEqualTo("25");
            assertThat(order.getEnvironment().getProperty("shopcentral.pricing.bulk.percent")).isNull();
        }
    }

    @Test
    void theActiveProfileDecidesWhichFilesAreAdded() {
        try (ConfigurableApplicationContext plain = Services.start("pricing-service", port);
             ConfigurableApplicationContext sale = Services.start("pricing-service", port,
                     "--spring.profiles.active=sale");
             ConfigurableApplicationContext dev = Services.start("catalog-service", port,
                     "--spring.profiles.active=dev")) {
            assertThat(plain.getEnvironment().getProperty("shopcentral.pricing.sale.percent")).isNull();
            assertThat(sale.getEnvironment().getProperty("shopcentral.pricing.sale.percent")).isEqualTo("20");
            // application-dev.yml (all services) and catalog-service-dev.yml (this one).
            assertThat(dev.getEnvironment().getProperty("logging.level.com.shopcentral")).isEqualTo("DEBUG");
            assertThat(dev.getEnvironment().getProperty("shopcentral.feed.file")).isEqualTo("feeds/northfield.json");
        }
    }

    /**
     * What the run scripts depend on. The files in the repository say {@code ${DISCOVERY_PORT:8761}}; the
     * placeholder is resolved in the service, from the service's environment. And a value given on the command
     * line (or as an environment variable) is above anything the server sends.
     */
    @Test
    void theCommandLineAndTheEnvironmentOfTheServiceStillWin() {
        try (ConfigurableApplicationContext pricing = Services.start("pricing-service", port,
                "--DISCOVERY_PORT=18761", "--shopcentral.pricing.bulk.percent=9", "--MYSQL_USER=somebody")) {
            Environment environment = pricing.getEnvironment();

            assertThat(environment.getProperty("eureka.client.service-url.defaultZone"))
                    .isEqualTo("http://localhost:18761/eureka/");
            assertThat(environment.getProperty("shopcentral.pricing.bulk.percent")).isEqualTo("9");
            assertThat(environment.getProperty("spring.datasource.username")).isEqualTo("somebody");
        }
    }

    /** Fail-fast: without its configuration a service does not start, after the attempts the retry allows. */
    @Test
    void withoutAConfigServerAServiceDoesNotStartAndItTriedMoreThanOnce(CapturedOutput output) throws IOException {
        int nobodyListens = freePort();

        long started = System.nanoTime();
        assertThatThrownBy(() -> Services.start("pricing-service", nobodyListens,
                "--spring.cloud.config.retry.max-attempts=3", "--spring.cloud.config.retry.initial-interval=200"))
                .hasStackTraceContaining("Could not locate PropertySource and the fail fast property is set");
        long millis = (System.nanoTime() - started) / 1_000_000;

        // Three attempts with a wait of 200 ms and one of 300 ms between them.
        assertThat(output.getOut().lines()
                .filter(line -> line.contains("Fetching config from server at : http://localhost:" + nobodyListens)))
                .hasSize(3);
        assertThat(millis).isGreaterThanOrEqualTo(500);
    }

    /** The other choice: start anyway, with whatever is in the JAR. Here that is nothing. */
    @Test
    void withFailFastOffTheServiceStartsWithoutItsConfiguration() throws IOException {
        try (ConfigurableApplicationContext pricing = Services.start("pricing-service", freePort(),
                "--spring.cloud.config.fail-fast=false")) {
            assertThat(pricing.getEnvironment().getProperty("shopcentral.pricing.bulk.percent")).isNull();
        }
    }

    /** How the services' own tests run: the client switched off, the import skipped because it is optional. */
    @Test
    void withTheClientSwitchedOffNobodyIsAsked(CapturedOutput output) throws IOException {
        try (ConfigurableApplicationContext pricing = Services.start("pricing-service", freePort(),
                "--spring.cloud.config.enabled=false")) {
            assertThat(pricing.getEnvironment().getProperty("shopcentral.pricing.bulk.percent")).isNull();
        }
        assertThat(output.getOut()).doesNotContain("Fetching config from server");
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
