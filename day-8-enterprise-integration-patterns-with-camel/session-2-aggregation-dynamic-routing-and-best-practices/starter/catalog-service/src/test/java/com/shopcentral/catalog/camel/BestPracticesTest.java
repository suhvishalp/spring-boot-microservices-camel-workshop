package com.shopcentral.catalog.camel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import com.shopcentral.catalog.feed.infrastructure.SupplierFeedRoutes;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.testing.CatalogServiceTest;
import com.shopcentral.catalog.testing.FeedFolders;
import com.shopcentral.testing.Http;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;

/**
 * D8-S2 Lab 4 · Best practices: dynamic configuration (route options from properties, a route stopped and
 * started while the service runs) and logging (the request id on every thread, masked secrets). Error handling
 * is {@code ErrorHandlingTest}; the stand-alone application is the module {@code feed-agent}.
 */
@Disabled("enable in Lab 4")
@CatalogServiceTest
@ExtendWith(OutputCaptureExtension.class)
class BestPracticesTest {

    @LocalServerPort
    int port;
    @Autowired
    CamelContext camel;
    @Autowired
    ProducerTemplate template;
    @Autowired
    Environment environment;
    @Autowired
    ProductRepository products;
    final String unique = FeedFolders.unique();
    final List<String> created = new ArrayList<>();

    @AfterEach
    void takeTheTestProductsOutOfTheCatalogueAgain() {
        created.forEach(products::deleteByKey);
    }

    /** Nothing about a route's surroundings is written into the route: {{...}} asks Spring's Environment. */
    @Test
    void theOptionsOfARouteComeFromConfiguration() {
        String uri = camel.getRoute(SupplierFeedRoutes.FILE_ROUTE_ID).getEndpoint().getEndpointUri();

        assertThat(uri).startsWith("file://" + environment.getProperty("shopcentral.feed.inbox") + "?")
                .contains("delay=" + environment.getProperty("shopcentral.feed.poll-delay"));
        assertThat(camel.resolvePropertyPlaceholders("{{shopcentral.feed.summary-timeout}}"))
                .isEqualTo(environment.getProperty("shopcentral.feed.summary-timeout"));
        // The same properties the config server serves: this test reads config-repo/catalog-service.yml.
        assertThat(camel.resolvePropertyPlaceholders("{{shopcentral.feed.review-categories}}"))
                .isEqualTo("electronics,audio");
    }

    /**
     * A route can be stopped and started while everything else runs, over HTTP: Camel's Actuator endpoint with
     * {@code read-only: false}. While the file route is stopped a feed file waits in the inbox.
     */
    @Test
    void aRouteIsStoppedAndStartedAtRuntimeThroughActuator() throws Exception {
        Http http = new Http(port);
        String file = "northfield-" + unique + ".json";
        created.add("feedtest-stole-" + unique);
        try {
            assertThat(http.post("/actuator/camelroutes/" + SupplierFeedRoutes.FILE_ROUTE_ID + "/stop", "")
                    .status()).isBetween(200, 204);
            assertThat(camel.getRouteController().getRouteStatus(SupplierFeedRoutes.FILE_ROUTE_ID))
                    .isEqualTo(ServiceStatus.Stopped);
            assertThat(http.get("/actuator/camelroutes").body().toString()).contains("\"status\":\"Stopped\"");

            FeedFolders.drop(file, FeedFolders.jsonFeed("northfield", "feedtest-stole-" + unique, "women",
                    "STOLE-" + unique));
            Thread.sleep(1500);
            // Several polls later: nobody took it. The other routes run; only this consumer is off.
            assertThat(FeedFolders.INBOX.resolve(file)).exists();
            assertThat(camel.getRouteController().getRouteStatus(SupplierFeedRoutes.FEED_ROUTE_ID))
                    .isEqualTo(ServiceStatus.Started);
        } finally {
            assertThat(http.post("/actuator/camelroutes/" + SupplierFeedRoutes.FILE_ROUTE_ID + "/start", "")
                    .status()).isBetween(200, 204);
        }
        FeedFolders.awaitDone(file);
        assertThat(products.findBySku("STOLE-" + unique)).isPresent();
    }

    /** camel.main.log-mask: the value of anything that looks like a password never reaches the log. */
    @Test
    void camelMasksSecretsInWhatItLogs(CapturedOutput output) throws Exception {
        assertThat(camel.isLogMask()).isTrue();
        camel.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:mask-" + unique).routeId("mask-" + unique)
                        .log("Supplier portal login for ${header.supplier}: password=${header.portalPassword}");
            }
        });
        try {
            template.sendBodyAndHeaders("direct:mask-" + unique, null,
                    java.util.Map.of("supplier", "harbourline", "portalPassword", "s3cr3t-" + unique));

            assertThat(output.getOut()).contains("Supplier portal login for harbourline: password=")
                    .contains("xxxxx").doesNotContain("s3cr3t-" + unique);
        } finally {
            camel.getRouteController().stopRoute("mask-" + unique);
            camel.removeRoute("mask-" + unique);
        }
    }

    /**
     * The logging context on every thread (camel-mdc): the aggregator closes a feed's summary on a thread of
     * its own pool, and the line still starts with the feed's request id.
     */
    @Test
    void theRequestIdIsOnTheLinesOfPooledThreadsToo(CapturedOutput output) {
        String file = "northfield-" + unique + ".json";
        created.add("feedtest-shawl-" + unique);

        FeedFolders.drop(file, FeedFolders.jsonFeed("northfield", "feedtest-shawl-" + unique, "women",
                "SHAWL-" + unique));
        FeedFolders.awaitDone(file);

        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(output.getOut().lines().filter(line -> line.contains("FeedSummaries")
                        && line.contains("feed-northfield-" + unique)))
                        .isNotEmpty()
                        .allMatch(line -> line.contains("Aggregator] [feed-northfield-" + unique)));
    }
}
