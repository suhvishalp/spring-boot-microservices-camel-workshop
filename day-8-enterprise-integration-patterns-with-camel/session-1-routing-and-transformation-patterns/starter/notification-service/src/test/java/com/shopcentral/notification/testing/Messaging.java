package com.shopcentral.notification.testing;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.shopcentral.testing.ActiveMq;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistrar;

/**
 * What notification-service talks to from D7-S2, for its tests: ActiveMQ Classic in a container, and the
 * catalogue, played by WireMock. {@code ./mvnw verify} needs nothing running.
 */
public final class Messaging {

    /** The queue as a Camel endpoint a test sends to; text messages, like order-service's. */
    public static final String QUEUE = "activemq6:queue:shopcentral.orders.placed?jmsMessageType=Text";

    /** The stand-in for catalog-service. */
    public static final WireMockServer CATALOG = started();

    /** Tells the application under test where the broker and the catalogue are. */
    @TestConfiguration(proxyBeanMethods = false)
    public static class Configuration {

        @Bean
        DynamicPropertyRegistrar brokerAndCatalogue() {
            return registry -> {
                registry.add("camel.component.activemq6.broker-url", ActiveMq::brokerUrl);
                registry.add("shopcentral.notification.catalog-url", CATALOG::baseUrl);
            };
        }
    }

    private Messaging() {
    }

    /** The catalogue knows its two stores again, and has forgotten every request. */
    public static void catalogueIsWell() {
        CATALOG.resetAll();
        CATALOG.stubFor(get(urlPathMatching("/api/stores/.*")).atPriority(10).willReturn(aResponse()
                .withStatus(404).withHeader("Content-Type", "application/problem+json")
                .withBody("{\"status\": 404, \"detail\": \"Store was not found\"}")));
        store("in", "ShopCentral India", "INR");
        store("uk", "ShopCentral United Kingdom", "GBP");
    }

    public static void store(String key, String name, String currencyCode) {
        CATALOG.stubFor(get(urlEqualTo("/api/stores/" + key)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("""
                        {"key": "%s", "name": "%s", "countryCode": "XX", "currencyCode": "%s"}"""
                        .formatted(key, name, currencyCode))));
    }

    /** An order number no other test has. */
    public static String newOrderNumber() {
        return "M-" + UUID.randomUUID().toString().substring(0, 12);
    }

    /** The message order-service sends, for this order. */
    public static String json(String orderNumber, String storeKey, String email) {
        return """
                {"orderNumber": "%s", "storeKey": "%s", "email": "%s",
                 "total": {"currencyCode": "INR", "centAmount": 789412}, "placedAt": "2026-12-09T09:30:00Z"}"""
                .formatted(orderNumber, storeKey, email);
    }

    /** A route works after the test's send has returned: waits until the confirmation of this order is stored. */
    public static void awaitConfirmation(JdbcTemplate jdbc, String orderNumber) {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM order_confirmations WHERE order_number = ?", Integer.class, orderNumber))
                .isEqualTo(1));
    }

    private static WireMockServer started() {
        WireMockServer server = new WireMockServer(options().dynamicPort());
        server.start();
        return server;
    }
}
