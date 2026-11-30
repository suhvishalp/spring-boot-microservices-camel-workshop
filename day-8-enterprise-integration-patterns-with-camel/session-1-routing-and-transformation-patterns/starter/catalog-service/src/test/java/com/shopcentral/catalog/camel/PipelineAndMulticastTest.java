package com.shopcentral.catalog.camel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import com.shopcentral.catalog.feed.infrastructure.SupplierFeedRoutes;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.testing.CatalogServiceTest;
import com.shopcentral.catalog.testing.FeedFolders;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * D8-S1 Lab 3 · Pipeline and multicast. An accepted item goes to the importer and to the audit log: the same
 * message to both (multicast), where two steps in a row (a pipeline) would hand the second what the first
 * returned. The last-but-one test shows the three forms side by side, parallel processing included.
 */
@Disabled("enable in Lab 3")
@CatalogServiceTest
@ExtendWith(OutputCaptureExtension.class)
class PipelineAndMulticastTest {

    @Autowired
    CamelContext camel;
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
    void anAcceptedItemGoesToTheImporterAndToTheAuditLog(CapturedOutput output) {
        template.sendBodyAndHeader("direct:feed-item", item("belt", "men", "BELT-" + unique),
                SupplierFeedRoutes.SUPPLIER, "northfield");

        assertThat(products.findBySku("BELT-" + unique)).isPresent();
        assertThat(output.getOut())
                .contains("ACCEPTED northfield BELT-" + unique + ": product 'feedtest-belt-" + unique
                        + "', category 'men'")
                .contains("Item BELT-" + unique + " of northfield imported: 1 created, 0 updated, 0 unchanged, "
                        + "0 rejected");
    }

    /** Each branch got the item itself: the audit line names its product, after the importer had its turn. */
    @Test
    void bothBranchesGetTheSameMessageNotEachOthersResult(CapturedOutput output) {
        template.sendBodyAndHeader("direct:feed-item", item("tie", "men", "TIE-" + unique),
                SupplierFeedRoutes.SUPPLIER, "northfield");

        List<String> lines = output.getOut().lines().filter(line -> line.contains("TIE-" + unique)).toList();
        assertThat(lines).hasSize(2);
        // In the order of the multicast: the importer first, then the audit, which still sees the item.
        assertThat(lines.get(0)).contains("Item TIE-" + unique + " of northfield imported");
        assertThat(lines.get(1)).contains("ACCEPTED northfield TIE-" + unique + ": product 'feedtest-tie-" + unique);
    }

    /**
     * The difference, in two routes of the test's own with the same two steps. A pipeline hands the second
     * step the result of the first; a multicast hands both the original.
     */
    @Test
    void aPipelineHandsOnResultsAndAMulticastHandsOutCopies() throws Exception {
        camel.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:pipeline-" + unique).routeId("pipeline-" + unique)
                        .pipeline()
                            .transform(simple("${body} + importer"))
                            .transform(simple("${body} + audit"))
                        .end()
                        .to("mock:pipeline-" + unique);
                from("direct:multicast-" + unique).routeId("multicast-" + unique)
                        .multicast()
                            .to("direct:a-" + unique, "direct:b-" + unique)
                        .end();
                // The same with parallelProcessing: each branch notes the thread it ran on.
                from("direct:parallel-" + unique).routeId("parallel-" + unique)
                        .multicast().parallelProcessing()
                            .to("direct:c-" + unique, "direct:c-" + unique)
                        .end();
                from("direct:c-" + unique).routeId("c-" + unique)
                        .transform(simple("${threadName}")).to("mock:parallel-" + unique);
                from("direct:a-" + unique).routeId("a-" + unique)
                        .transform(simple("${body} + importer")).to("mock:multicast-" + unique);
                from("direct:b-" + unique).routeId("b-" + unique)
                        .transform(simple("${body} + audit")).to("mock:multicast-" + unique);
            }
        });
        try {
            template.sendBody("direct:pipeline-" + unique, "item");
            template.sendBody("direct:multicast-" + unique, "item");

            assertThat(camel.getEndpoint("mock:pipeline-" + unique, MockEndpoint.class).getExchanges())
                    .extracting(exchange -> exchange.getMessage().getBody(String.class))
                    .containsExactly("item + importer + audit");
            assertThat(camel.getEndpoint("mock:multicast-" + unique, MockEndpoint.class).getExchanges())
                    .extracting(exchange -> exchange.getMessage().getBody(String.class))
                    .containsExactly("item + importer", "item + audit");

            template.sendBody("direct:parallel-" + unique, "item");
            assertThat(camel.getEndpoint("mock:parallel-" + unique, MockEndpoint.class).getExchanges())
                    .extracting(exchange -> exchange.getMessage().getBody(String.class))
                    .hasSize(2).allMatch(thread -> thread.contains("Multicast"), "ran on a thread of Camel's pool")
                    .doesNotContain(Thread.currentThread().getName());
        } finally {
            for (String route : List.of("pipeline-", "multicast-", "parallel-", "a-", "b-", "c-")) {
                camel.getRouteController().stopRoute(route + unique);
                camel.removeRoute(route + unique);
            }
        }
    }

    /** The importing branch is a pipeline of three steps: an item, a feed of one, a report. */
    @Test
    void theImportBranchIsAPipelineFromAnItemToAReport() {
        Object report = template.requestBodyAndHeader("direct:feed-import", item("hat", "men", "HAT-" + unique),
                SupplierFeedRoutes.SUPPLIER, "northfield");

        assertThat(report).isEqualTo(new com.shopcentral.catalog.feed.domain.FeedReport("northfield", 1, 1, 0, 0,
                List.of()));
    }

    private SupplierFeedItem item(String name, String category, String sku) {
        String key = "feedtest-" + name + "-" + unique;
        created.add(key);
        return new SupplierFeedItem(key, "Feed Test " + name, "Testers", category, sku, "One size");
    }
}
