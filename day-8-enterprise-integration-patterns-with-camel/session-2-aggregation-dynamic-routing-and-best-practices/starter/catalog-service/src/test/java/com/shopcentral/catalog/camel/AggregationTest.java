package com.shopcentral.catalog.camel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.shopcentral.catalog.feed.application.FeedSummaries;
import com.shopcentral.catalog.feed.domain.FeedItemOutcome;
import com.shopcentral.catalog.feed.domain.FeedItemOutcome.Result;
import com.shopcentral.catalog.feed.domain.FeedSummary;
import com.shopcentral.catalog.feed.domain.SupplierFeed;
import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import com.shopcentral.catalog.feed.infrastructure.FeedFileRequestId;
import com.shopcentral.catalog.feed.infrastructure.SupplierFeedRoutes;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.testing.CatalogServiceTest;
import com.shopcentral.catalog.testing.FeedFolders;
import com.shopcentral.testing.Http;
import org.apache.camel.ProducerTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * D8-S2 Lab 1 · Aggregation: the split feed reassembled, with completion rules. Every item's way ends with a
 * {@code FeedItemOutcome}; the aggregator collects the outcomes of one feed into a {@code FeedSummary}, complete
 * by size when all have arrived, closed by a timeout when one is missing.
 */
@Disabled("enable in Lab 1")
@CatalogServiceTest
@ExtendWith(OutputCaptureExtension.class)
class AggregationTest {

    @LocalServerPort
    int port;
    @Autowired
    ProducerTemplate template;
    @Autowired
    FeedSummaries summaries;
    @Autowired
    ProductRepository products;
    final String unique = FeedFolders.unique();
    final List<String> created = new ArrayList<>();

    @AfterEach
    void takeTheTestProductsOutOfTheCatalogueAgain() {
        created.forEach(products::deleteByKey);
    }

    /** Split, three items, three ways, and one message at the end that knows about all of them. */
    @Test
    void theOutcomesOfOneFeedArePutTogetherIntoOneSummary(CapturedOutput output) {
        template.sendBodyAndHeader(SupplierFeedRoutes.FEED, new SupplierFeed("harbourline", List.of(
                item("kettle", "kitchen", "KETTLE-" + unique), item("radio", "audio", "RADIO-" + unique),
                item("parasol", "garden", "PARASOL-" + unique))), FeedFileRequestId.HEADER, "feed-" + unique);

        FeedSummary summary = summaryOf("feed-" + unique);
        assertThat(summary).isEqualTo(new FeedSummary("feed-" + unique, "harbourline", 3, 3, 1, 0, 0, 1, 1,
                List.of("PARASOL-" + unique + ": harbourline has no agreement for category 'garden'"), "size"));
        assertThat(summary.complete()).isTrue();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(output.getOut()).contains("Feed feed-"
                + unique + " of harbourline is complete (by size): 3 of 3 item(s): 1 imported (1 created, 0 updated, "
                + "0 unchanged), 1 for review, 1 rejected"));
    }

    /** What the importer rejects by its own rules is in the summary too, with the importer's sentence. */
    @Test
    void theSummaryHasTheImportersRejectionsToo() {
        template.sendBodyAndHeader(SupplierFeedRoutes.FEED, new SupplierFeed("seaside", List.of(
                item("heater", "garden", "HEATER-" + unique), item("towel", "home", "TOWEL-" + unique),
                item("towel", "home", "TOWEL-" + unique))), FeedFileRequestId.HEADER, "feed-" + unique);

        FeedSummary summary = summaryOf("feed-" + unique);
        assertThat(summary.created()).isEqualTo(1);
        assertThat(summary.unchanged()).isEqualTo(1);
        assertThat(summary.rejections()).containsExactly("HEATER-" + unique + ": category 'garden' does not exist");
    }

    /** The second completion rule. Two of three outcomes arrive and the third never does. */
    @Test
    void aFeedWithAMissingOutcomeIsClosedByTheTimeoutAndSaysSo(CapturedOutput output) {
        Map<String, Object> feed = Map.of(SupplierFeedRoutes.FEED_ID, "feed-" + unique,
                SupplierFeedRoutes.SUPPLIER, "northfield", SupplierFeedRoutes.FEED_SIZE, 3);

        template.sendBodyAndHeaders(SupplierFeedRoutes.OUTCOME, new FeedItemOutcome("A-1", Result.CREATED, null), feed);
        template.sendBodyAndHeaders(SupplierFeedRoutes.OUTCOME, new FeedItemOutcome("A-2", Result.UPDATED, null), feed);

        // Nothing yet: the aggregator is still waiting. (The tests' timeout is a second and a half.)
        assertThat(summaries.latest()).noneMatch(summary -> summary.feedId().equals("feed-" + unique));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(summaries.latest())
                .anyMatch(summary -> summary.feedId().equals("feed-" + unique)));
        FeedSummary summary = summaryOf("feed-" + unique);
        assertThat(summary.completedBy()).isEqualTo("timeout");
        assertThat(summary.complete()).isFalse();
        assertThat(summary.received()).isEqualTo(2);
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(output.getOut()).contains("Feed feed-"
                + unique + " of northfield is INCOMPLETE (closed by timeout): 2 of 3 item(s)")
                .contains("1 item(s) never reported back"));
    }

    /** The correlation key keeps apart what arrives mixed: two feeds, their outcomes interleaved. */
    @Test
    void outcomesOfTwoFeedsThatArriveMixedEndInTwoSummaries() {
        Map<String, Object> one = Map.of(SupplierFeedRoutes.FEED_ID, "one-" + unique,
                SupplierFeedRoutes.SUPPLIER, "northfield", SupplierFeedRoutes.FEED_SIZE, 2);
        Map<String, Object> two = Map.of(SupplierFeedRoutes.FEED_ID, "two-" + unique,
                SupplierFeedRoutes.SUPPLIER, "harbourline", SupplierFeedRoutes.FEED_SIZE, 2);

        template.sendBodyAndHeaders(SupplierFeedRoutes.OUTCOME, new FeedItemOutcome("A-1", Result.CREATED, null), one);
        template.sendBodyAndHeaders(SupplierFeedRoutes.OUTCOME, new FeedItemOutcome("B-1", Result.REVIEW, null), two);
        template.sendBodyAndHeaders(SupplierFeedRoutes.OUTCOME, new FeedItemOutcome("B-2", Result.REVIEW, null), two);
        template.sendBodyAndHeaders(SupplierFeedRoutes.OUTCOME, new FeedItemOutcome("A-2", Result.CREATED, null), one);

        assertThat(summaryOf("one-" + unique)).extracting(FeedSummary::supplier, FeedSummary::created,
                FeedSummary::review, FeedSummary::completedBy).containsExactly("northfield", 2, 0, "size");
        assertThat(summaryOf("two-" + unique)).extracting(FeedSummary::supplier, FeedSummary::created,
                FeedSummary::review, FeedSummary::completedBy).containsExactly("harbourline", 0, 2, "size");
    }

    /** A feed file from the inbox, and its summary over HTTP. */
    @Test
    void theSummaryOfAFeedFileCanBeReadFromTheApi() {
        String file = "northfield-" + unique + ".json";

        FeedFolders.drop(file, FeedFolders.jsonFeed("northfield", product("mittens"), "men", "MITTENS-" + unique));
        FeedFolders.awaitDone(file);

        await().atMost(Duration.ofSeconds(10)).until(() -> summaries.latest().stream()
                .anyMatch(summary -> summary.feedId().startsWith("feed-northfield-" + unique)));
        JsonNode latest = new Http(port).get("/api/supplier-feeds/summaries").body();
        assertThat(latest.valueStream().filter(summary -> summary.get("feedId").asString()
                .startsWith("feed-northfield-" + unique)).findFirst().orElseThrow().toString())
                .contains("\"supplier\":\"northfield\"", "\"expected\":1", "\"received\":1", "\"created\":1",
                        "\"completedBy\":\"size\"");
    }

    /** The aggregator hands a completed group to a thread of its own: the summary arrives a moment later. */
    private FeedSummary summaryOf(String feedId) {
        await().atMost(Duration.ofSeconds(10)).until(() -> summaries.latest().stream()
                .anyMatch(summary -> summary.feedId().equals(feedId)));
        return summaries.latest().stream().filter(summary -> summary.feedId().equals(feedId)).findFirst()
                .orElseThrow(() -> new AssertionError("No summary for " + feedId));
    }

    private String product(String name) {
        String key = "feedtest-" + name + "-" + unique;
        if (!created.contains(key)) {
            created.add(key);
        }
        return key;
    }

    private SupplierFeedItem item(String name, String category, String sku) {
        return new SupplierFeedItem(product(name), "Feed Test " + name, "Testers", category, sku, "One size");
    }
}
