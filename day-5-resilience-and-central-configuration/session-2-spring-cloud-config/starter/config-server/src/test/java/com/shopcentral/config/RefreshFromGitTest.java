package com.shopcentral.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import com.shopcentral.config.client.TinyService;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.context.refresh.ContextRefresher;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * D5-S2 Lab 4 · Refresh at runtime, the whole chain: a commit in the Git repository, the config server, and a
 * running service that is told to ask again. {@code ContextRefresher.refresh()} is what
 * {@code POST /actuator/refresh} calls.
 */
@Disabled("enable in Lab 4")
@ConfigServerTest
class RefreshFromGitTest {

    @LocalServerPort
    int port;

    @Test
    void aCommitReachesARunningServiceWhenItIsToldToRefreshAndNotBefore() {
        try (ConfigurableApplicationContext pricing = Services.start("pricing-service", port)) {
            assertThat(pricing.getBean(TinyService.Refreshed.class).bulkPercent()).isEqualTo(5);

            Repositories.SERVED.change("pricing-service.yml", "percent: 5", "percent: 7");
            try {
                // Committed, and served by the config server; the running service has not asked again.
                assertThat(Json.property(Json.get(port, "/pricing-service/default"),
                        "shopcentral.pricing.bulk.percent")).isEqualTo("7");
                assertThat(pricing.getEnvironment().getProperty("shopcentral.pricing.bulk.percent")).isEqualTo("5");

                Set<String> changed = pricing.getBean(ContextRefresher.class).refresh();

                // The keys that changed: the setting, and the commit the configuration now comes from.
                assertThat(changed).contains("shopcentral.pricing.bulk.percent", "config.client.version");
                assertThat(pricing.getEnvironment().getProperty("shopcentral.pricing.bulk.percent")).isEqualTo("7");
                // A @RefreshScope bean was thrown away and is built again from the new value ...
                assertThat(pricing.getBean(TinyService.Refreshed.class).bulkPercent()).isEqualTo(7);
                // ... a bean that was built once keeps the value it was built with.
                assertThat(pricing.getBean(TinyService.BuiltOnce.class).bulkPercent()).isEqualTo(5);
            } finally {
                Repositories.SERVED.change("pricing-service.yml", "percent: 7", "percent: 5");
            }
        }
    }

    /** A properties class with setters needs no {@code @RefreshScope}: a refresh binds it again. */
    @Test
    void aConfigurationPropertiesBeanWithSettersIsBoundAgainByARefresh() {
        try (ConfigurableApplicationContext order = Services.start("order-service", port)) {
            TinyService.Checkout checkout = order.getBean(TinyService.Checkout.class);
            assertThat(checkout.getWhenInventoryIsUnavailable()).isEqualTo("accept");

            Repositories.SERVED.change("order-service.yml", "when-inventory-is-unavailable: accept",
                    "when-inventory-is-unavailable: refuse");
            try {
                Set<String> changed = order.getBean(ContextRefresher.class).refresh();

                assertThat(changed).contains("shopcentral.checkout.when-inventory-is-unavailable");
                assertThat(checkout.getWhenInventoryIsUnavailable()).isEqualTo("refuse");
            } finally {
                Repositories.SERVED.change("order-service.yml", "when-inventory-is-unavailable: refuse",
                        "when-inventory-is-unavailable: accept");
            }
        }
    }
}
