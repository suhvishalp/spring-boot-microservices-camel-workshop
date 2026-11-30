package com.shopcentral.catalog.camel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import com.shopcentral.catalog.feed.infrastructure.SupplierFeedRoutes;
import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.product.domain.ProductStatus;
import com.shopcentral.catalog.testing.CatalogServiceTest;
import com.shopcentral.catalog.testing.FeedFolders;
import org.apache.camel.CamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * D7-S1 Lab 3 · A file route for the supplier feed. The application runs, its routes watch
 * {@code target/feeds/inbox}; the tests drop files there and look at what happened to them and to the
 * catalogue. Nothing calls the importer but the route.
 */
@CatalogServiceTest
@ExtendWith(OutputCaptureExtension.class)
class FeedFileRouteTest {

    @Autowired
    CamelContext camel;
    @Autowired
    ProductRepository products;
    final String unique = FeedFolders.unique();
    final List<String> created = new ArrayList<>();

    @AfterEach
    void takeTheTestProductsOutOfTheCatalogueAgain() {
        created.forEach(products::deleteByKey);
    }

    @Test
    void aFileDroppedIntoTheInboxIsImportedAndMovedToDone() {
        String file = "northfield-" + unique + ".json";

        FeedFolders.drop(file, FeedFolders.jsonFeed("northfield", product("jumper"), "men", "JUMPER-" + unique));
        FeedFolders.awaitDone(file);

        Product jumper = products.findByKey(product("jumper")).orElseThrow();
        assertThat(jumper.status()).isEqualTo(ProductStatus.DRAFT);
        assertThat(jumper.variant("JUMPER-" + unique)).isPresent();
    }

    /** The file consumer's include filter: the route asks for feed files, and nothing else is touched. */
    @Test
    void aFileThatIsNotAFeedIsLeftWhereItIs() {
        String feed = "northfield-" + unique + ".json";
        String notes = "notes-" + unique + ".txt";

        FeedFolders.drop(notes, "Call the supplier about the garden chairs.");
        FeedFolders.drop(feed, FeedFolders.jsonFeed("northfield", product("shirt"), "men", "SHIRT-" + unique));
        FeedFolders.awaitDone(feed);

        assertThat(FeedFolders.INBOX.resolve(notes)).exists();
        assertThat(camel.getRoute(SupplierFeedRoutes.FILE_ROUTE_ID).getEndpoint().getEndpointUri())
                .startsWith("file://target/feeds/inbox?").contains("json%7Cxml%7Ccsv",
                        "readLock=changed");
    }

    /**
     * moveFailed: the route threw, the file is put aside and not tried again; the log has the reason. From D8-S2
     * that is one line and no stack trace (the route's onException).
     */
    @Disabled("enable in Lab 4")
    @Test
    void aFileThatCannotBeReadGoesToTheErrorFolder(CapturedOutput output) {
        String file = "cut-off-" + unique + ".json";

        FeedFolders.drop(file, "{\"supplier\": \"northfield\", \"items\": [ {\"productKey\": \"" + product("x"));
        FeedFolders.awaitError(file);

        assertThat(FeedFolders.DONE.resolve(file)).doesNotExist();
        assertThat(products.existsByKey(product("x"))).isFalse();
        assertThat(output.getOut()).contains("Feed file " + file + " taken from the inbox")
                .contains("Feed file " + file + " cannot be used (Unexpected end-of-input")
                .contains("it is put aside in the error folder")
                .doesNotContain("JsonEOFException");
    }

    /** No HTTP request, no request id: the route makes one per file, and the importer's own line carries it. */
    @Test
    void everyLogLineOfOneFileCarriesThatFilesRequestId(CapturedOutput output) {
        String file = "northfield-" + unique + ".json";

        FeedFolders.drop(file, FeedFolders.jsonFeed("northfield", product("scarf"), "women", "SCARF-" + unique));
        FeedFolders.awaitDone(file);

        String requestId = "[feed-northfield-" + unique + "-";
        assertThat(output.getOut().lines().filter(line -> line.contains(requestId)))
                .anyMatch(line -> line.contains("Feed file " + file + " taken from the inbox"))
                .anyMatch(line -> line.contains("SupplierFeedImporter")
                        && line.contains("Supplier feed from northfield: 1 received, 1 created"))
                .anyMatch(line -> line.contains("Feed file " + file + " from northfield: 1 item(s) routed"));
    }

    /** The importer is idempotent per SKU, so a file that arrives twice does no harm. */
    @Test
    void theSameFeedTwiceChangesNothingTheSecondTime(CapturedOutput output) {
        String content = FeedFolders.jsonFeed("northfield", product("cap"), "men", "CAP-" + unique);

        FeedFolders.drop("first-" + unique + ".json", content);
        FeedFolders.awaitDone("first-" + unique + ".json");
        FeedFolders.drop("second-" + unique + ".json", content);
        FeedFolders.awaitDone("second-" + unique + ".json");

        assertThat(output.getOut()).contains("Item CAP-" + unique + " of northfield imported: 1 created, "
                + "0 updated, 0 unchanged, 0 rejected").contains("Item CAP-" + unique + " of northfield imported: "
                + "0 created, 0 updated, 1 unchanged, 0 rejected");
        assertThat(products.findByKey(product("cap")).orElseThrow().variants()).hasSize(1);
    }

    private String product(String name) {
        String key = "feedtest-" + name + "-" + unique;
        created.add(key);
        return key;
    }
}
