package com.shopcentral.gateway.testing;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

import java.util.List;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/**
 * The services behind the gateway, played by WireMock: real HTTP servers on free ports. Each answers every
 * request with {@code 200} and a body that says who it is, and remembers what it was asked; a test that needs
 * another answer stubs it. {@code ./mvnw verify} needs no service running.
 */
public final class Services {

    public static final WireMockServer CATALOG = started();
    /** The second catalogue instance, reached by its address, not through the registry. */
    public static final WireMockServer CATALOG_CANARY = started();
    public static final WireMockServer PRICING = started();
    public static final WireMockServer INVENTORY = started();
    public static final WireMockServer ORDER = started();

    private static final List<WireMockServer> ALL = List.of(CATALOG, CATALOG_CANARY, PRICING, INVENTORY, ORDER);
    private static final List<String> NAMES = List.of("catalog-service", "catalog-canary", "pricing-service",
            "inventory-service", "order-service");

    /** Tells the gateway under test where the stand-ins are. */
    @TestConfiguration(proxyBeanMethods = false)
    public static class Configuration {

        @Bean
        DynamicPropertyRegistrar serviceAddresses() {
            return registry -> {
                // lb://catalog-service asks the load balancer; without a registry, Spring Cloud's "simple"
                // discovery client answers from properties: one instance per name, the stand-in.
                String instances = "spring.cloud.discovery.client.simple.instances.";
                registry.add(instances + "catalog-service[0].uri", CATALOG::baseUrl);
                registry.add(instances + "pricing-service[0].uri", PRICING::baseUrl);
                registry.add(instances + "inventory-service[0].uri", INVENTORY::baseUrl);
                registry.add(instances + "order-service[0].uri", ORDER::baseUrl);
                // The canary route names an address: http://localhost:${CATALOG2_PORT:8091}.
                registry.add("CATALOG2_PORT", CATALOG_CANARY::port);
            };
        }
    }

    private Services() {
    }

    /** Forgets every stub and every request; each service again answers everything with its own name. */
    public static void reset() {
        for (int i = 0; i < ALL.size(); i++) {
            ALL.get(i).resetAll();
            ALL.get(i).stubFor(any(anyUrl()).atPriority(10).willReturn(aResponse().withStatus(200)
                    .withHeader("Content-Type", "application/json")
                    .withHeader("X-Served-By", NAMES.get(i) + ":0")
                    // Every real service answers with the request id it was given (shopcentral-starter).
                    .withHeader("X-Request-Id", "{{request.headers.X-Request-Id}}")
                    .withTransformers("response-template")
                    .withBody("{\"answeredBy\": \"" + NAMES.get(i) + "\"}")));
        }
    }

    private static WireMockServer started() {
        WireMockServer server = new WireMockServer(options().dynamicPort());
        server.start();
        return server;
    }
}
