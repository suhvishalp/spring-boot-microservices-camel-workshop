package com.shopcentral.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

/**
 * D4-S2 Lab 2 · Eureka clients: a service registers with {@code @EnableDiscoveryClient}. The registry of this
 * module runs for real; next to it, in the same JVM, a service as small as a service can be: a name, a port,
 * the annotation, and the address of the registry.
 */
@Disabled("enable in Lab 2")
// classes: a @Configuration nested in a test class would otherwise be taken for the application under test.
@SpringBootTest(classes = DiscoveryServerApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "eureka.server.eviction-interval-timer-in-ms=500",
        "eureka.server.response-cache-update-interval-ms=200",
        "eureka.server.enable-self-preservation=false"})
class ServiceRegistrationTest {

    /** Everything a service needs to take part. The four ShopCentral services have exactly this, and their code. */
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EnableDiscoveryClient
    static class TinyService {
    }

    @LocalServerPort
    int registryPort;

    @Test
    void aServiceRegistersItselfFindsServicesByNameAndCancelsWhenItStops() throws Exception {
        try (ConfigurableApplicationContext service = start("lab-service")) {
            // Registered: the registry lists it, by the name of the application, as UP.
            Awaitility.await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                    assertThat(registry("/eureka/apps/LAB-SERVICE").body()).contains("\"status\":\"UP\""));

            // Discovered: the service asks its own copy of the registry by name and gets host and port.
            DiscoveryClient discovery = service.getBean(DiscoveryClient.class);
            Awaitility.await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                    assertThat(discovery.getInstances("lab-service")).hasSize(1));
            List<ServiceInstance> instances = discovery.getInstances("lab-service");
            assertThat(instances.get(0).getHost()).isEqualTo("localhost");
            assertThat(instances.get(0).getPort())
                    .isEqualTo(service.getEnvironment().getProperty("local.server.port", Integer.class));
            assertThat(discovery.getServices()).contains("lab-service");
        }

        // Stopped properly: the service cancelled its lease on the way out, and nobody waits for an expiry.
        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(registry("/eureka/apps/LAB-SERVICE").statusCode()).isEqualTo(404));
    }

    private ConfigurableApplicationContext start(String name) {
        return new SpringApplicationBuilder(TinyService.class).run(
                "--spring.application.name=" + name,
                "--server.port=0",
                "--spring.jmx.enabled=false",
                // This JVM also holds the registry, which brings Jersey; a service has no Jersey and talks to
                // the registry with Spring's RestClient. Say so here, so that the tiny service does the same.
                "--eureka.client.jersey.enabled=false",
                "--eureka.client.register-with-eureka=true",
                "--eureka.client.fetch-registry=true",
                "--eureka.client.service-url.defaultZone=http://localhost:" + registryPort + "/eureka/",
                "--eureka.client.registry-fetch-interval-seconds=1",
                "--eureka.client.initial-instance-info-replication-interval-seconds=0",
                "--eureka.instance.hostname=localhost",
                "--eureka.instance.lease-renewal-interval-in-seconds=1");
    }

    private HttpResponse<String> registry(String path) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + registryPort + path))
                .header("Accept", "application/json").GET().build(), HttpResponse.BodyHandlers.ofString());
    }
}
