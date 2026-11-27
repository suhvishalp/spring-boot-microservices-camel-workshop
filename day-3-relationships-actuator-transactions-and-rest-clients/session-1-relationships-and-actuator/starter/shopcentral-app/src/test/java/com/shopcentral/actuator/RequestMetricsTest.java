package com.shopcentral.actuator;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import com.shopcentral.testing.Http;
import com.shopcentral.testing.ShopCentralTest;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/** D3-S1 Lab 5 · metrics for one request, read from {@code /actuator/metrics}. */
@Disabled("enable in Lab 5")
@ShopCentralTest
class RequestMetricsTest {

    /** The tag is the route's pattern, not the address that was asked for: one series for all products. */
    static final String PRODUCT_REQUESTS =
            "/actuator/metrics/http.server.requests?tag=uri:/api/products/%7Bkey%7D&tag=method:GET";

    @LocalServerPort
    int port;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
    }

    @Test
    void theMetricsEndpointListsTheNamesOfEverythingThatIsMeasured() {
        assertThat(http.get("/actuator/metrics").body().get("names").valueStream().map(JsonNode::asString))
                .contains("http.server.requests", "jvm.memory.used", "hikaricp.connections.active",
                        "process.uptime");
    }

    @Test
    void oneRequestIsOneMoreInTheCountAndItsTimeInTheTotal() {
        http.get("/api/products/cotton-kurta");
        double before = awaitCount(1);

        http.get("/api/products/boom-speaker");

        double after = awaitCount(before + 1);
        assertThat(after).isEqualTo(before + 1);
        assertThat(measurement(http.get(PRODUCT_REQUESTS).body(), "TOTAL_TIME")).isPositive();
        assertThat(measurement(http.get(PRODUCT_REQUESTS).body(), "MAX")).isPositive();
    }

    @Test
    void tagsNarrowAMetricDownToOneOutcome() {
        http.get("/api/products/no-such-product");

        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(http.get(PRODUCT_REQUESTS + "&tag=status:404").status()).isEqualTo(200));
        JsonNode notFound = http.get(PRODUCT_REQUESTS + "&tag=status:404").body();
        assertThat(measurement(notFound, "COUNT")).isGreaterThanOrEqualTo(1);
        // The tags that are still open, with the values seen so far.
        assertThat(http.get("/actuator/metrics/http.server.requests").body().get("availableTags")
                .findValuesAsString("tag")).contains("uri", "method", "status", "outcome", "exception");
    }

    /** The request is counted when its answer has been written; the next request may be a moment too early. */
    private double awaitCount(double atLeast) {
        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            Http.Answer answer = http.get(PRODUCT_REQUESTS);
            assertThat(answer.status()).isEqualTo(200);
            assertThat(measurement(answer.body(), "COUNT")).isGreaterThanOrEqualTo(atLeast);
        });
        return measurement(http.get(PRODUCT_REQUESTS).body(), "COUNT");
    }

    private static double measurement(JsonNode metric, String statistic) {
        for (JsonNode measurement : metric.get("measurements")) {
            if (measurement.get("statistic").asString().equals(statistic)) {
                return measurement.get("value").asDouble();
            }
        }
        throw new AssertionError("No " + statistic + " in " + metric);
    }
}
