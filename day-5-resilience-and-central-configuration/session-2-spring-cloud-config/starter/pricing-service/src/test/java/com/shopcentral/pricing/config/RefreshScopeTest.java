package com.shopcentral.pricing.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import com.shopcentral.pricing.PricingProperties;
import com.shopcentral.pricing.testing.PricingServiceTest;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * D5-S2 Lab 4 · Refresh at runtime with {@code @RefreshScope}. The bulk discount is a business setting; here it
 * changes from 5% to 8% while pricing-service runs, and {@code POST /actuator/refresh} makes the service notice.
 *
 * <p>No config server runs in this test. The changed value comes from a file ({@code target/refresh-test.yml},
 * imported by the tests' configuration): to the service that is the same thing, a property source that says
 * something else when it is read again. The whole chain with a config server and a Git commit is
 * {@code RefreshFromGitTest} in the module config-server.
 */
@Disabled("enable in Lab 4")
@PricingServiceTest
class RefreshScopeTest {

    static final Path CHANGED = Path.of("target/refresh-test.yml");

    @LocalServerPort
    int port;
    @Autowired
    PricingProperties boundAtStartUp;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
    }

    /**
     * Back to 5%, by writing it, not by deleting the file: a refresh replaces and adds property sources, it
     * does not take one away whose file has disappeared.
     */
    @AfterEach
    void putItBack() throws Exception {
        Files.writeString(CHANGED, setting(5));
        http.post("/actuator/refresh", "");
    }

    @Test
    void aChangedSettingIsUsedAfterARefreshWithoutARestart() throws Exception {
        assertThat(bulkRule()).isEqualTo("5% off a line of 3 or more");
        assertThat(discountOnFourPans()).isEqualTo(5 * 4 * 249_900 / 100);

        Files.writeString(CHANGED, setting(8));
        // The file has changed; the service has not looked. Nothing re-reads configuration by itself.
        assertThat(bulkRule()).isEqualTo("5% off a line of 3 or more");

        Http.Answer refreshed = http.post("/actuator/refresh", "");

        // The answer names the keys whose values changed ...
        assertThat(refreshed.status()).isEqualTo(200);
        assertThat(refreshed.body().toString()).contains("shopcentral.pricing.bulk.percent");
        // ... and the rule was rebuilt from them: the same bean in the chain, a new rule behind it.
        assertThat(bulkRule()).isEqualTo("8% off a line of 3 or more");
        assertThat(discountOnFourPans()).isEqualTo(8 * 4 * 249_900 / 100);
    }

    /** A refresh keeps the chain as it was: the same rules, in the same order. */
    @Test
    void theOrderOfTheChainSurvivesARefresh() {
        http.post("/actuator/refresh", "");

        JsonNode rules = http.get("/api/pricing/discount-rules").body();

        assertThat(rules.valueStream().map(rule -> rule.get("key").asString()))
                .containsExactly("promotion", "bulk-quantity", "basket-threshold");
    }

    /** Nothing changed, nothing is reported: a refresh is safe to send at any time. */
    @Test
    void aRefreshWithoutAChangeReportsNoKeys() {
        http.post("/actuator/refresh", "");

        assertThat(http.post("/actuator/refresh", "").body()).isEmpty();
    }

    private static String setting(int percent) {
        return """
                shopcentral:
                  pricing:
                    bulk:
                      percent: %d
                """.formatted(percent);
    }

    private String bulkRule() {
        for (JsonNode rule : http.get("/api/pricing/discount-rules").body()) {
            if (rule.get("key").asString().equals("bulk-quantity")) {
                return rule.get("description").asString();
            }
        }
        throw new AssertionError("no bulk-quantity rule in the chain");
    }

    /** Four frying pans at INR 2,499.00: a line the bulk rule applies to. */
    private long discountOnFourPans() {
        JsonNode quote = http.post("/api/pricing/quotes", """
                {"currencyCode": "INR", "lines": [{"sku": "PAN-26", "quantity": 4}]}""").body();
        for (JsonNode discount : quote.get("discounts")) {
            if (discount.get("rule").asString().equals("bulk-quantity")) {
                return discount.get("amount").get("centAmount").asLong();
            }
        }
        return 0;
    }
}
