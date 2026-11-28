package com.shopcentral.order.testing;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.shopcentral.order.checkout.application.CheckoutProperties;
import com.shopcentral.order.checkout.application.CheckoutProperties.WhenInventoryIsUnavailable;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/**
 * The services order-service calls, played by WireMock: real HTTP servers on free ports that answer what a test
 * tells them to and remember every request they got. {@code ./mvnw verify} needs no other service running.
 */
public final class Upstreams {

    public static final WireMockServer CATALOG = started();
    public static final WireMockServer PRICING = started();
    public static final WireMockServer INVENTORY = started();
    public static final WireMockServer NOTIFICATION = started();

    /** The id of the reservation the stand-in for inventory answers with. */
    public static final String RESERVATION = "5f0c9d0e-0000-4000-8000-000000000001";

    /** One line of a stubbed quote. */
    public record Line(String sku, int quantity, long unitPrice) {
    }

    /** Tells the application under test where the stand-ins are. */
    @TestConfiguration(proxyBeanMethods = false)
    public static class Configuration {

        /**
         * Circuit breakers remember: a test that makes inventory fail would leave the breaker open for the
         * next test class, which shares the application. {@link Upstreams#reset()} closes them all again.
         */
        @Bean
        Object resilienceReset(CircuitBreakerRegistry breakers, CheckoutProperties checkout) {
            BREAKERS.add(breakers);
            CHECKOUT.add(checkout);
            return new Object();
        }

        @Bean
        DynamicPropertyRegistrar upstreamAddresses() {
            return registry -> {
                // From D4-S2 the clients ask for services by name. Without a registry, Spring Cloud's "simple"
                // discovery client answers from properties: one instance per name, the stand-in.
                String instances = "spring.cloud.discovery.client.simple.instances.";
                registry.add(instances + "catalog-service[0].uri", CATALOG::baseUrl);
                registry.add(instances + "pricing-service[0].uri", PRICING::baseUrl);
                registry.add(instances + "inventory-service[0].uri", INVENTORY::baseUrl);
                registry.add(instances + "notification-service[0].uri", NOTIFICATION::baseUrl);
            };
        }
    }

    private static final List<CircuitBreakerRegistry> BREAKERS = new CopyOnWriteArrayList<>();
    private static final List<CheckoutProperties> CHECKOUT = new CopyOnWriteArrayList<>();

    private Upstreams() {
    }

    /** Forgets every stub and every request, and brings back the catalogue every test may rely on. */
    public static void reset() {
        CATALOG.resetAll();
        PRICING.resetAll();
        INVENTORY.resetAll();
        NOTIFICATION.resetAll();
        // notification-service takes every notice.
        NOTIFICATION.stubFor(post(urlEqualTo("/api/notifications/order-placed"))
                .willReturn(aResponse().withStatus(201)));
        BREAKERS.forEach(registry -> registry.getAllCircuitBreakers().forEach(CircuitBreaker::reset));
        CHECKOUT.forEach(checkout -> checkout.setWhenInventoryIsUnavailable(WhenInventoryIsUnavailable.ACCEPT));
        inventoryIsWell();
        // Anything not stubbed below is unknown to the catalogue.
        CATALOG.stubFor(get(urlPathMatching("/api/(stores|variants)/.*")).atPriority(10)
                .willReturn(problem(404, "It was not found")));
        store("in", "INR");
        store("uk", "GBP");
        sku("KURTA-M", "Size M", "cotton-kurta", "Cotton Kurta", "PUBLISHED");
        sku("SPEAKER-BLK", "Black", "boom-speaker", "Boom Speaker", "PUBLISHED");
        sku("BOOK-JAVA-PB", "Paperback", "java-handbook", "The Java Handbook", "PUBLISHED");
        sku("RAINCOAT-M", "Size M", "rain-jacket", "Rain Jacket", "DRAFT");
    }

    /** inventory-service is well again: it has enough of everything, and lets go of it when asked. */
    public static void inventoryIsWell() {
        INVENTORY.resetAll();
        INVENTORY.stubFor(post(urlEqualTo("/api/inventory/reservations")).willReturn(json("""
                {"id": "%s", "reference": "a-checkout", "status": "HELD", "lines": []}""".formatted(RESERVATION))
                .withStatus(201)));
        INVENTORY.stubFor(delete(urlPathMatching("/api/inventory/reservations/.*"))
                .willReturn(aResponse().withStatus(204)));
        INVENTORY.stubFor(delete(urlPathEqualTo("/api/inventory/reservations"))
                .willReturn(aResponse().withStatus(204)));
    }

    public static void store(String key, String currencyCode) {
        CATALOG.stubFor(get(urlEqualTo("/api/stores/" + key)).willReturn(json("""
                {"key": "%s", "name": "ShopCentral %s", "countryCode": "XX", "currencyCode": "%s"}"""
                .formatted(key, key, currencyCode))));
    }

    public static void sku(String sku, String name, String productKey, String productName, String status) {
        CATALOG.stubFor(get(urlEqualTo("/api/variants/" + sku)).willReturn(json("""
                {"sku": "%s", "name": "%s", "productKey": "%s", "productName": "%s", "status": "%s"}"""
                .formatted(sku, name, productKey, productName, status))));
    }

    /** Whatever is asked, pricing answers with a quote of these lines and this discount. */
    public static void quote(String currencyCode, long discountTotal, Line... lines) {
        PRICING.stubFor(post(urlEqualTo("/api/pricing/quotes"))
                .willReturn(json(quoteJson(currencyCode, discountTotal, lines))));
    }

    /** The quote of the order used all over the course: three kurtas and a speaker, INR 7,894.12 to pay. */
    public static void standardQuote() {
        quote("INR", 160_188, new Line("KURTA-M", 3, 149_900), new Line("SPEAKER-BLK", 1, 499_900));
    }

    public static String quoteJson(String currencyCode, long discountTotal, Line... lines) {
        List<String> rows = new ArrayList<>();
        long subtotal = 0;
        for (Line line : lines) {
            long lineTotal = line.unitPrice() * line.quantity();
            subtotal += lineTotal;
            rows.add("""
                    {"sku": "%s", "quantity": %d, "unitPrice": %s, "lineTotal": %s}""".formatted(line.sku(),
                    line.quantity(), money(currencyCode, line.unitPrice()), money(currencyCode, lineTotal)));
        }
        return """
                {"currencyCode": "%s", "lines": [%s], "discounts": [],
                 "subtotal": %s, "discountTotal": %s, "total": %s}""".formatted(currencyCode,
                String.join(",", rows), money(currencyCode, subtotal), money(currencyCode, discountTotal),
                money(currencyCode, subtotal - discountTotal));
    }

    public static ResponseDefinitionBuilder json(String body) {
        return aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body);
    }

    /** An error the way every ShopCentral service answers one: a problem document. */
    public static ResponseDefinitionBuilder problem(int status, String detail) {
        return aResponse().withStatus(status).withHeader("Content-Type", "application/problem+json").withBody("""
                {"type": "https://api.shopcentral.example/problems/x", "title": "x", "status": %d, "detail": "%s"}"""
                .formatted(status, detail));
    }

    private static String money(String currencyCode, long centAmount) {
        return """
                {"currencyCode": "%s", "centAmount": %d}""".formatted(currencyCode, centAmount);
    }

    private static WireMockServer started() {
        WireMockServer server = new WireMockServer(options().dynamicPort());
        server.start();
        return server;
    }
}
