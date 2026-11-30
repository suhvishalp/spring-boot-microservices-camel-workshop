package com.shopcentral.catalog.camel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.shopcentral.catalog.feed.application.FeedSummaries;
import com.shopcentral.catalog.feed.domain.FeedSummary;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.testing.CatalogServiceTest;
import com.shopcentral.catalog.testing.FeedFolders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * D8-S2 Lab 4 · Best practices: logging and error handling. The whole application, a real database and a real
 * failure: an item whose SKU does not fit into its column. {@code FeedRoutesWithMocksTest} (Lab 5) tests the
 * same error handler without a database.
 */
@Disabled("enable in Lab 4")
@CatalogServiceTest
@ExtendWith(OutputCaptureExtension.class)
class ErrorHandlingTest {

    @Autowired
    ProductRepository products;
    @Autowired
    FeedSummaries summaries;
    final String unique = FeedFolders.unique();
    final List<String> created = new ArrayList<>();

    @AfterEach
    void takeTheTestProductsOutOfTheCatalogueAgain() {
        created.forEach(products::deleteByKey);
    }

    /**
     * Redelivery, then the dead-letter channel. The second item cannot be stored. The importer is tried three
     * times in all; then the item, as it came in, is a file in the dead-letter folder, and the feed goes on:
     * the items before and after it are in the catalogue and the file is done, not failed.
     */
    @Test
    void anItemThatKeepsFailingIsRetriedThenPutIntoTheDeadLetterFolderAndTheFeedGoesOn(CapturedOutput output)
            throws Exception {
        String file = "northfield-" + unique + ".json";
        String tooLong = "CAPE-L-" + unique + "-" + "X".repeat(70);
        created.add("feedtest-cape-" + unique);

        FeedFolders.drop(file, """
                {"supplier": "northfield", "items": [
                  {"productKey": "feedtest-cape-%1$s", "name": "Rain Cape", "brand": "Northfield", "categoryKey": "men", "sku": "CAPE-M-%1$s", "variantName": "Size M"},
                  {"productKey": "feedtest-cape-%1$s", "name": "Rain Cape", "brand": "Northfield", "categoryKey": "men", "sku": "%2$s", "variantName": "Size L"},
                  {"productKey": "feedtest-cape-%1$s", "name": "Rain Cape", "brand": "Northfield", "categoryKey": "men", "sku": "CAPE-XL-%1$s", "variantName": "Size XL"}]}"""
                .formatted(unique, tooLong));
        FeedFolders.awaitDone(file);

        assertThat(products.findByKey("feedtest-cape-" + unique).orElseThrow().variants()).extracting("sku")
                .containsExactlyInAnyOrder("CAPE-M-" + unique, "CAPE-XL-" + unique);
        // The first attempt and two redeliveries (shopcentral.feed.redeliveries), each a warning; no stack trace.
        assertThat(output.getOut().lines().filter(line -> line.contains("On delivery attempt:")))
                .hasSize(3).allMatch(line -> line.contains("at supplier-feed-import"))
                .allMatch(line -> line.contains("Data too long for column 'sku'"));
        assertThat(output.getOut()).contains("DEAD LETTER northfield " + tooLong + ": every attempt failed (could not "
                + "execute statement [Data truncation: Data too long for column 'sku'")
                .doesNotContain("\tat org.apache.camel");
        // useOriginalMessage: the file holds the item, not the feed-of-one the failing step was given.
        Path deadLetter = FeedFolders.INBOX.resolveSibling("dead-letter").resolve("northfield-" + tooLong + ".json");
        assertThat(Files.readString(deadLetter)).contains("\"sku\" : \"" + tooLong + "\"")
                .contains("\"variantName\" : \"Size L\"").doesNotContain("\"items\"");
    }

    /** The dead letter never reports back: the aggregator waits, and closes the summary by its timeout. */
    @Test
    void theSummaryOfSuchAFeedIsIncomplete() {
        String file = "northfield-" + unique + ".json";
        created.add("feedtest-coat-" + unique);

        FeedFolders.drop(file, """
                {"supplier": "northfield", "items": [
                  {"productKey": "feedtest-coat-%1$s", "name": "Coat", "brand": "Northfield", "categoryKey": "men", "sku": "COAT-M-%1$s", "variantName": "Size M"},
                  {"productKey": "feedtest-coat-%1$s", "name": "Coat", "brand": "Northfield", "categoryKey": "men", "sku": "COAT-%2$s", "variantName": "Size L"}]}"""
                .formatted(unique, "X".repeat(80)));
        FeedFolders.awaitDone(file);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(summaries.latest())
                .anyMatch(summary -> summary.feedId().startsWith("feed-northfield-" + unique)));
        FeedSummary summary = summaries.latest().stream()
                .filter(candidate -> candidate.feedId().startsWith("feed-northfield-" + unique)).findFirst()
                .orElseThrow();
        assertThat(summary.expected()).isEqualTo(2);
        assertThat(summary.received()).isEqualTo(1);
        assertThat(summary.completedBy()).isEqualTo("timeout");
    }

    /** onException: a file that cannot be read is not retried and not a dead letter; it is put aside. */
    @Test
    void anUnreadableFileIsNotRetriedAndCostsOneLine(CapturedOutput output) {
        String file = "cut-off-" + unique + ".json";

        FeedFolders.drop(file, "{\"supplier\": \"northfield\", \"items\": [ {\"productKey\": \"x");
        FeedFolders.awaitError(file);

        List<String> lines = output.getOut().lines().filter(line -> line.contains("cannot be used")).toList();
        assertThat(lines).hasSize(1);
        assertThat(lines.get(0)).contains(" WARN ").contains("Feed file " + file + " cannot be used (Unexpected "
                + "end-of-input").contains("it is put aside in the error folder");
        assertThat(output.getOut()).doesNotContain("On delivery attempt:").doesNotContain("DEAD LETTER")
                .doesNotContain("\tat ");
    }
}
