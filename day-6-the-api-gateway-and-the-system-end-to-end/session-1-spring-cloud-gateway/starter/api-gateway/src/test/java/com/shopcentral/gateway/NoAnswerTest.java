package com.shopcentral.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.http.Fault;
import com.shopcentral.gateway.testing.GatewayTest;
import com.shopcentral.gateway.testing.Services;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Lab 1 · {@code lb://} and what the gateway answers when a service gives no answer: 503 or 504 in the
 * error contract, never a 500 ({@code filter/GatewayErrors}). In tests the gateway waits one second for an
 * answer (fifteen in the configuration repository).
 */
@Disabled("enable in Lab 1")
@GatewayTest
class NoAnswerTest {

    @LocalServerPort
    int port;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
        Services.reset();
    }

    @Test
    void aServiceThatDropsTheConnectionIsA503InTheErrorContract() {
        Services.PRICING.stubFor(get(urlEqualTo("/api/pricing/discount-rules"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        Http.Answer answer = http.get("/api/pricing/discount-rules", "X-Request-Id", "down-1");

        assertThat(answer.status()).isEqualTo(503);
        assertThat(answer.header("Content-Type")).isEqualTo("application/problem+json");
        assertThat(answer.body().get("type").asString()).endsWith("/problems/upstream-failure");
        assertThat(answer.body().get("service").asString()).isEqualTo("pricing");
        assertThat(answer.body().get("requestId").asString()).isEqualTo("down-1");
    }

    @Test
    void aServiceThatIsTooSlowIsA504AfterTheGatewaysReadTimeout() {
        Services.PRICING.stubFor(get(urlEqualTo("/api/pricing/discount-rules"))
                .willReturn(aResponse().withStatus(200).withFixedDelay(3000)));

        long started = System.nanoTime();
        Http.Answer answer = http.get("/api/pricing/discount-rules");
        long millis = (System.nanoTime() - started) / 1_000_000;

        assertThat(answer.status()).isEqualTo(504);
        assertThat(answer.body().get("detail").asString()).isEqualTo("pricing did not answer in time");
        assertThat(millis).isBetween(1000L, 2500L);
    }
}
