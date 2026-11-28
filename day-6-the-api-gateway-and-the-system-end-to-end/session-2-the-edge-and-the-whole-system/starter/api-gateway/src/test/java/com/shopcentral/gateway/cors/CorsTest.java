package com.shopcentral.gateway.cors;

import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import com.shopcentral.gateway.testing.GatewayTest;
import com.shopcentral.gateway.testing.Services;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * D6-S2 Lab 1 · CORS once, at the edge. The origins of {@code config-repo/api-gateway.yml}
 * ({@code http://localhost:3000}, {@code http://localhost:5173}) may call every route from a browser; the
 * gateway answers their preflight requests itself, and no service knows what CORS is.
 */
@Disabled("enable in Lab 1")
@GatewayTest
class CorsTest {

    static final String STOREFRONT = "http://localhost:3000";

    @LocalServerPort
    int port;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
        Services.reset();
    }

    /** Before a POST with a JSON body a browser asks first. The gateway answers; order-service is not asked. */
    @Test
    void thePreflightOfAnAllowedOriginIsAnsweredByTheGatewayItself() {
        Http.Answer preflight = http.options("/api/orders", Map.of("Origin", STOREFRONT,
                "Access-Control-Request-Method", "POST", "Access-Control-Request-Headers", "content-type"));

        assertThat(preflight.status()).isEqualTo(200);
        assertThat(preflight.header("Access-Control-Allow-Origin")).isEqualTo(STOREFRONT);
        assertThat(preflight.header("Access-Control-Allow-Methods")).contains("POST");
        assertThat(preflight.header("Access-Control-Allow-Headers")).containsIgnoringCase("content-type");
        assertThat(preflight.header("Access-Control-Max-Age")).isEqualTo("1800");
        Services.ORDER.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void theRealRequestOfAnAllowedOriginIsForwardedAndItsAnswerMayBeReadByThePage() {
        Http.Answer answer = http.get("/api/products", Map.of("Origin", STOREFRONT));

        assertThat(answer.status()).isEqualTo(200);
        assertThat(answer.header("Access-Control-Allow-Origin")).isEqualTo(STOREFRONT);
        // Without this a script could not read the request id of its own request.
        assertThat(answer.header("Access-Control-Expose-Headers")).contains("X-Request-Id").contains("Retry-After");
        Services.CATALOG.verify(1, getRequestedFor(urlEqualTo("/api/products")));
    }

    /** The same rules for every route: that is "once". */
    @Test
    void everyRouteHasTheSameRules() {
        for (String path : new String[] {"/api/pricing/discount-rules", "/api/stock/KURTA-M",
                "/api/inventory/stock/KURTA-M", "/api/order-attempts", "/api/notifications/confirmations"}) {
            assertThat(http.get(path, Map.of("Origin", "http://localhost:5173"))
                    .header("Access-Control-Allow-Origin")).as(path).isEqualTo("http://localhost:5173");
        }
    }

    @Test
    void anOriginThatIsNotListedIsRefusedAndNoServiceIsAsked() {
        Http.Answer preflight = http.options("/api/orders", Map.of("Origin", "https://elsewhere.example",
                "Access-Control-Request-Method", "POST"));
        Http.Answer request = http.get("/api/products", Map.of("Origin", "https://elsewhere.example"));

        assertThat(preflight.status()).isEqualTo(403);
        assertThat(request.status()).isEqualTo(403);
        // Spring's CorsFilter answers in plain text, before the error contract is in reach.
        assertThat(request.body().asString()).isEqualTo("Invalid CORS request");
        assertThat(request.header("Access-Control-Allow-Origin")).isNull();
        Services.CATALOG.verify(0, anyRequestedFor(anyUrl()));
        Services.ORDER.verify(0, anyRequestedFor(anyUrl()));
    }

    /** CORS is a browser's rule. curl, Postman and another service send no Origin and are not affected. */
    @Test
    void aRequestWithoutAnOriginIsNotACorsRequest() {
        Http.Answer answer = http.get("/api/products");

        assertThat(answer.status()).isEqualTo(200);
        assertThat(answer.header("Access-Control-Allow-Origin")).isNull();
    }

    @Test
    void aMethodThatIsNotAllowedIsRefusedInThePreflight() {
        Http.Answer preflight = http.options("/api/products/cotton-kurta", Map.of("Origin", STOREFRONT,
                "Access-Control-Request-Method", "PATCH"));

        assertThat(preflight.status()).isEqualTo(403);
    }
}
