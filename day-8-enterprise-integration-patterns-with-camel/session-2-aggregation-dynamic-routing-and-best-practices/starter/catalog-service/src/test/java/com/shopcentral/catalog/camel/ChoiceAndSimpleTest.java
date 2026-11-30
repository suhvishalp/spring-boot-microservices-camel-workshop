package com.shopcentral.catalog.camel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import com.shopcentral.catalog.feed.domain.SupplierFeed;
import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import com.shopcentral.catalog.feed.infrastructure.SupplierFeedRoutes;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.testing.CatalogServiceTest;
import com.shopcentral.catalog.testing.FeedFolders;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * D8-S1 Lab 1 · Choice and the Simple language. One file route for every kind of feed: a {@code choice} on the
 * file's extension picks the data format, a second one looks at the bean. And Simple by itself, evaluated
 * against an exchange of the test's own.
 */
@CatalogServiceTest
@ExtendWith(OutputCaptureExtension.class)
class ChoiceAndSimpleTest {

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

    /** Day 7 had a route per format; now one route chooses. */
    @Test
    void oneFileRouteTakesJsonAndXmlAndChoosesTheDataFormat() {
        assertThat(camel.getRoute(SupplierFeedRoutes.FILE_ROUTE_ID)).isNotNull();
        assertThat(camel.getRoute("supplier-feed-json")).isNull();
        assertThat(camel.getRoute("supplier-feed-xml")).isNull();

        FeedFolders.drop("northfield-" + unique + ".json",
                FeedFolders.jsonFeed("northfield", product("coat"), "men", "COAT-" + unique));
        FeedFolders.drop("harbourline-" + unique + ".xml", """
                <catalogue supplier="harbourline">
                  <product code="%s" title="Feed Test Jug" brand="Harbourline" category="kitchen">
                    <variant sku="JUG-%s" label="1 litre"/>
                  </product>
                </catalogue>""".formatted(product("jug"), unique));
        FeedFolders.awaitDone("northfield-" + unique + ".json");
        FeedFolders.awaitDone("harbourline-" + unique + ".xml");

        assertThat(products.findBySku("COAT-" + unique)).isPresent();
        assertThat(products.findBySku("JUG-" + unique)).isPresent();
    }

    /** otherwise: a file the consumer takes and no branch knows what to do with. */
    @Disabled("enable in Lab 4")
    @Test
    void aFormatNoBranchKnowsEndsInOtherwiseAndTheFileIsPutAside(CapturedOutput output) {
        String file = "northfield-" + unique + ".csv";

        FeedFolders.drop(file, "supplier;productKey;sku\nnorthfield;linen-shirt;SHIRT-S\n");
        FeedFolders.awaitError(file);

        assertThat(output.getOut()).contains("Feed file " + file + " cannot be used (there is no data format "
                + "for .csv)");
    }

    /** The second choice: Simple calls methods of the body. */
    @Test
    void anEmptyFeedIsDoneWithoutBeingRouted(CapturedOutput output) {
        String file = "northfield-" + unique + ".json";

        FeedFolders.drop(file, "{\"supplier\": \"northfield\", \"items\": []}");
        FeedFolders.awaitDone(file);

        assertThat(output.getOut()).contains("Feed file " + file + " from northfield is empty: nothing to do")
                .doesNotContain("Feed file " + file + " from northfield: 0 item(s) routed");
    }

    @Disabled("enable in Lab 4")
    @Test
    void aFeedThatDoesNotNameItsSupplierIsPutAside(CapturedOutput output) {
        String file = "nobody-" + unique + ".json";

        FeedFolders.drop(file, "{\"items\": []}");
        FeedFolders.awaitError(file);

        assertThat(output.getOut()).contains("Feed file " + file + " cannot be used (it does not say which "
                + "supplier it is from)");
    }

    /** Simple by itself: expressions and predicates over the body and the headers of an exchange. */
    @Test
    void simpleReadsTheBodyAndTheHeadersOfAnExchange() {
        Exchange exchange = new DefaultExchange(camel);
        exchange.getMessage().setBody(new SupplierFeed("northfield", List.of(
                new SupplierFeedItem("wool-jumper", "Wool Jumper", "Northfield", "men", "JUMPER-M", "Size M"))));
        exchange.getMessage().setHeader("CamelFileName", "northfield.json");

        assertThat(value("${body.supplier}", exchange)).isEqualTo("northfield");
        assertThat(value("${body.items.size}", exchange)).isEqualTo("1");
        assertThat(value("${body.items[0].sku}", exchange)).isEqualTo("JUMPER-M");
        assertThat(value("${file:ext}", exchange)).isEqualTo("json");
        assertThat(value("Feed of ${body.supplier} in ${header.CamelFileName}", exchange))
                .isEqualTo("Feed of northfield in northfield.json");
        assertThat(matches("${body.supplier} == 'northfield' && ${body.items.size} > 0", exchange)).isTrue();
        assertThat(matches("${body.items[0].categoryKey} in 'electronics,audio'", exchange)).isFalse();
        assertThat(matches("${body.items[0].categoryKey} in 'men,women'", exchange)).isTrue();
        assertThat(matches("${body.items[0].sku} regex '[A-Z]+-[A-Z]+'", exchange)).isTrue();
        assertThat(matches("${header.CamelFileName} endsWith '.xml'", exchange)).isFalse();
        // {{...}} is not Simple: it is a property placeholder, put in once, when the route is built.
        assertThat(camel.resolvePropertyPlaceholders("${body.categoryKey} in '{{shopcentral.feed.review-categories}}'"))
                .isEqualTo("${body.categoryKey} in 'electronics,audio'");
    }

    private String value(String simple, Exchange exchange) {
        return camel.resolveLanguage("simple").createExpression(simple).evaluate(exchange, String.class);
    }

    private boolean matches(String simple, Exchange exchange) {
        return camel.resolveLanguage("simple").createPredicate(simple).matches(exchange);
    }

    private String product(String name) {
        String key = "feedtest-" + name + "-" + unique;
        created.add(key);
        return key;
    }
}
