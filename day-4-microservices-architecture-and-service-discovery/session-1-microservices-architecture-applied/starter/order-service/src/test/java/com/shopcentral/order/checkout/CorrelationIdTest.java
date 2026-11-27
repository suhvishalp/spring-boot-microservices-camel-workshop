package com.shopcentral.order.checkout;

import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * D4-S1 Lab 4 · correlation ids across calls and logs. One id for a request and everything it causes: on every
 * outgoing call, whichever kind of client makes it, and on every log line.
 */
@Disabled("enable in Lab 4")
@OrderServiceTest
@ExtendWith(OutputCaptureExtension.class)
class CorrelationIdTest {

    @LocalServerPort
    int port;
    Http http;
    String order;

    @BeforeEach
    void client() {
        http = new Http(port);
        Upstreams.reset();
        Upstreams.standardQuote();
        order = """
                {"storeKey": "in", "email": "trace-%s@example.com",
                 "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}"""
                .formatted(UUID.randomUUID());
    }

    /** RestTemplate (the store), @HttpExchange (the SKUs, the reservation) and RestClient (the quote). */
    @Test
    void theCallersIdIsOnEveryOutgoingCallOfAllThreeKindsOfClient() {
        Http.Answer placed = http.post("/api/orders", order, "X-Request-Id", "trace-77");

        assertThat(placed.status()).isEqualTo(201);
        assertThat(placed.header("X-Request-Id")).isEqualTo("trace-77");
        for (WireMockServer service : List.of(Upstreams.CATALOG, Upstreams.INVENTORY, Upstreams.PRICING)) {
            List<LoggedRequest> all = service.findAll(anyRequestedFor(anyUrl()));
            assertThat(all).isNotEmpty();
            assertThat(service.findAll(anyRequestedFor(anyUrl()).withHeader("X-Request-Id", equalTo("trace-77"))))
                    .hasSameSizeAs(all);
        }
        assertThat(Upstreams.CATALOG.findAll(anyRequestedFor(anyUrl()))).hasSize(3);
    }

    @Test
    void aRequestWithoutAnIdGetsOneAndThatOneTravels() {
        Http.Answer placed = http.post("/api/orders", order);

        String generated = placed.header("X-Request-Id");
        assertThat(generated).isNotBlank();
        assertThat(Upstreams.PRICING.findAll(anyRequestedFor(anyUrl())))
                .allMatch(request -> generated.equals(request.getHeader("X-Request-Id")));
        assertThat(Upstreams.INVENTORY.findAll(anyRequestedFor(anyUrl())))
                .allMatch(request -> generated.equals(request.getHeader("X-Request-Id")));
    }

    @Test
    void everyLogLineOfTheRequestCarriesTheId(CapturedOutput output) {
        http.post("/api/orders", order, "X-Request-Id", "trace-78");

        List<String> lines = output.getOut().lines().filter(line -> line.contains("[trace-78]")).toList();
        assertThat(lines).anyMatch(line -> line.contains("step 1/4 catalog"))
                .anyMatch(line -> line.contains("step 4/4 order"))
                .anyMatch(line -> line.contains("OrderPlaced orderNumber="))
                .anyMatch(line -> line.contains("POST /api/orders -> 201"));
        // And no line of this checkout is without it.
        assertThat(output.getOut().lines().filter(line -> line.contains("checkout ") && line.contains(" step ")))
                .allMatch(line -> line.contains("[trace-78]"));
    }

    /** The compensation is part of the same request: its call and its log line carry the id too. */
    @Test
    void theCompensationCarriesTheIdOfTheRequestThatFailed(CapturedOutput output) {
        Http.Answer failed = http.post("/api/orders", order,
                Map.of("X-Request-Id", "trace-79", "X-Fail-At-Step", "3"));

        assertThat(failed.status()).isEqualTo(502);
        assertThat(failed.body().get("requestId").asString()).isEqualTo("trace-79");
        assertThat(Upstreams.INVENTORY.findAll(deleteRequestedFor(anyUrl())
                .withHeader("X-Request-Id", equalTo("trace-79")))).hasSize(1);
        assertThat(output.getOut().lines().filter(line -> line.contains("[trace-79]")))
                .anyMatch(line -> line.contains("compensated, reservation"));
    }
}
