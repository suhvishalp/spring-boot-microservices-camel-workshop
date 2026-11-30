package com.shopcentral.catalog.camel;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.shopcentral.catalog.feed.domain.SupplierFeed;
import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import com.shopcentral.catalog.feed.infrastructure.SupplierFeedRoutes;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.testing.CatalogServiceTest;
import com.shopcentral.catalog.testing.FeedFolders;
import org.apache.camel.ProducerTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * D8-S1 Lab 4 · Content-based routing and the splitter on the supplier feed. A feed is split into one message
 * per item; each item is routed by what it says: accepted, put aside for review, or rejected.
 */
@Disabled("enable in Lab 4")
@CatalogServiceTest
@ExtendWith(OutputCaptureExtension.class)
class SplitterAndContentBasedRoutingTest {

    @Autowired
    ProducerTemplate template;
    @Autowired
    ProductRepository products;
    final String unique = FeedFolders.unique();
    final List<String> created = new ArrayList<>();

    @AfterEach
    void takeTheTestProductsOutOfTheCatalogueAgain() {
        created.forEach(products::deleteByKey);
    }

    @Test
    void aFeedIsSplitIntoOneMessagePerItem(CapturedOutput output) {
        template.sendBody(SupplierFeedRoutes.FEED, new SupplierFeed("northfield", List.of(
                item("shirt", "men", "SHIRT-A-" + unique), item("shirt", "men", "SHIRT-B-" + unique),
                item("dress", "women", "DRESS-" + unique))));

        assertThat(output.getOut().lines().filter(line -> line.contains("ACCEPTED northfield")
                && line.contains(unique))).hasSize(3);
        assertThat(products.findByKey("feedtest-shirt-" + unique).orElseThrow().variants()).hasSize(2);
        assertThat(products.findBySku("DRESS-" + unique)).isPresent();
    }

    /** The content-based router: three items of one feed, three ways. */
    @Test
    void everyItemIsRoutedByWhatItSays(CapturedOutput output) throws Exception {
        template.sendBody(SupplierFeedRoutes.FEED, new SupplierFeed("harbourline", List.of(
                item("kettle", "kitchen", "KETTLE-" + unique),
                item("radio", "audio", "RADIO-" + unique),
                item("parasol", "garden", "PARASOL-" + unique))));

        // Accepted: in the catalogue.
        assertThat(products.findBySku("KETTLE-" + unique)).isPresent();
        // A reviewed category: not in the catalogue; a file for a person to look at.
        assertThat(products.findBySku("RADIO-" + unique)).isEmpty();
        Path review = FeedFolders.REVIEW.resolve("harbourline-RADIO-" + unique + ".json");
        assertThat(review).exists();
        assertThat(Files.readString(review)).contains("\"sku\" : \"RADIO-" + unique + "\"")
                .contains("\"categoryKey\" : \"audio\"");
        // Outside the agreement: rejected, with the reason.
        assertThat(products.findBySku("PARASOL-" + unique)).isEmpty();
        assertThat(output.getOut())
                .contains("ACCEPTED harbourline KETTLE-" + unique)
                .contains("REVIEW harbourline RADIO-" + unique + ": category 'audio' is reviewed before it enters "
                        + "the catalogue")
                .contains("REJECTED harbourline PARASOL-" + unique + ": harbourline has no agreement for category "
                        + "'garden'");
    }

    /** The order of the branches is the order of the questions: outside the agreement wins over review. */
    @Test
    void theFirstBranchThatMatchesTakesTheItem(CapturedOutput output) {
        template.sendBody(SupplierFeedRoutes.FEED, new SupplierFeed("northfield", List.of(
                item("speaker", "audio", "SPEAKER-" + unique))));

        assertThat(output.getOut()).contains("REJECTED northfield SPEAKER-" + unique)
                .doesNotContain("REVIEW northfield SPEAKER-" + unique);
        assertThat(FeedFolders.REVIEW.resolve("northfield-SPEAKER-" + unique + ".json")).doesNotExist();
    }

    /** The whole way, from a file: the sample of feeds/, with keys of this test's own. */
    @Test
    void aFeedFileIsSplitAndRoutedAndThenDone(CapturedOutput output) throws Exception {
        String file = "harbourline-autumn-" + unique + ".xml";
        String feed = Files.readString(Path.of("../feeds/harbourline-autumn.xml"))
                .replace("enamel-kettle", product("kettle")).replace("harbour-radio", product("radio"))
                .replace("lighthouse-guide", product("guide")).replace("beach-parasol", product("parasol"))
                .replaceAll("sku=\"([A-Z0-9-]+)\"", "sku=\"$1-" + unique + "\"");

        FeedFolders.drop(file, feed);
        FeedFolders.awaitDone(file);

        assertThat(output.getOut()).contains("Feed file " + file + " from harbourline: 5 item(s) routed");
        assertThat(products.findByKey(product("kettle")).orElseThrow().variants()).hasSize(2);
        assertThat(products.existsByKey(product("guide"))).isTrue();
        assertThat(products.existsByKey(product("radio"))).isFalse();
        assertThat(products.existsByKey(product("parasol"))).isFalse();
        assertThat(FeedFolders.REVIEW.resolve("harbourline-RADIO-DAB-" + unique + ".json")).exists();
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
