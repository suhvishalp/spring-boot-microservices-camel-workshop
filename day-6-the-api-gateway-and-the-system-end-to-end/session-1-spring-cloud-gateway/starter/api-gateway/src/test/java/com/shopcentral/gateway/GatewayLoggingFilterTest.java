package com.shopcentral.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.shopcentral.gateway.testing.GatewayTest;
import com.shopcentral.gateway.testing.Services;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Lab 3 · A custom global logging filter. {@code filter/GatewayLoggingFilter} writes one line per
 * request: what was asked, which route took it, where it was sent, what came back, how long it took.
 */
@Disabled("enable in Lab 3")
@GatewayTest
@ExtendWith(OutputCaptureExtension.class)
class GatewayLoggingFilterTest {

    @LocalServerPort
    int port;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
        Services.reset();
    }

    @Test
    void everyForwardedRequestIsOneLineWithTheRouteTheTargetAndTheStatus(CapturedOutput output) {
        http.post("/api/orders", "{}", "X-Request-Id", "log-1");

        assertThat(routeLines(output, "log-1")).singleElement().satisfies(line -> assertThat(line)
                .contains("POST /api/orders -> route order -> " + Services.ORDER.baseUrl() + "/api/orders -> 200 ("));
    }

    /** The line shows the address after the filters: the rewritten path, the instance the load balancer chose. */
    @Test
    void theLineShowsWhereTheRequestReallyWent(CapturedOutput output) {
        http.get("/api/stock/KURTA-M", "X-Request-Id", "log-2");
        http.get("/api/products?q=lamp", "X-Request-Id", "log-3");

        assertThat(routeLines(output, "log-2")).singleElement().satisfies(line -> assertThat(line)
                .contains("GET /api/stock/KURTA-M -> route stock -> " + Services.INVENTORY.baseUrl()
                        + "/api/inventory/stock/KURTA-M -> 200"));
        assertThat(routeLines(output, "log-3")).singleElement().satisfies(line -> assertThat(line)
                .contains("GET /api/products?q=lamp -> route catalog-search -> "));
    }

    /** A route with a plain address in the place of lb://: the line still says where the request went. */
    @Test
    void aRouteToAnAddressIsLoggedWithItsPathToo(CapturedOutput output) {
        http.get("/api/products/cotton-kurta", java.util.Map.of("X-Canary", "true", "X-Request-Id", "log-6"));

        assertThat(routeLines(output, "log-6")).singleElement().satisfies(line -> assertThat(line)
                .contains("route catalog-canary -> " + Services.CATALOG_CANARY.baseUrl()
                        + "/api/products/cotton-kurta -> 200"));
    }

    @Test
    void aRequestNoRouteTookIsLoggedToo(CapturedOutput output) {
        http.get("/api/nothing-here", "X-Request-Id", "log-4");

        assertThat(routeLines(output, "log-4")).singleElement().satisfies(line -> assertThat(line)
                .contains("GET /api/nothing-here -> no route -> 404 ("));
    }

    /** Global, but not everything: the gateway's own Actuator is not a routed request. */
    @Test
    void actuatorIsNotLogged(CapturedOutput output) {
        assertThat(http.get("/actuator/health", "X-Request-Id", "log-5").status()).isEqualTo(200);

        assertThat(routeLines(output, "log-5")).isEmpty();
    }

    private static List<String> routeLines(CapturedOutput output, String requestId) {
        return output.getOut().lines()
                .filter(line -> line.contains("gateway.routes") && line.contains("[" + requestId + "]")).toList();
    }
}
