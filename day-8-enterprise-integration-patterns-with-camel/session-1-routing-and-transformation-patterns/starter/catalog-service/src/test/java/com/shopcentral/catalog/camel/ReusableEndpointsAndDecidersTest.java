package com.shopcentral.catalog.camel;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.shopcentral.catalog.FeedProperties;
import com.shopcentral.catalog.feed.domain.SupplierFeed;
import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import com.shopcentral.catalog.feed.infrastructure.FeedItemRules;
import com.shopcentral.catalog.feed.infrastructure.SupplierFeedRoutes;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.testing.CatalogServiceTest;
import com.shopcentral.catalog.testing.FeedFolders;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * D8-S1 Lab 2 · Reusable endpoints with {@code direct}, and complex deciders as beans. No file in this class:
 * the routes behind {@code direct:feed} do not care where a feed comes from, so the test sends them beans.
 */
@Disabled("enable in Lab 2")
@CatalogServiceTest
@ExtendWith(OutputCaptureExtension.class)
class ReusableEndpointsAndDecidersTest {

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

    /** direct: is a call. Whoever has a SupplierFeed can use the route; when the call returns, it has run. */
    @Test
    void aFeedSentToTheDirectEndpointIsImportedWithoutAnyFile() {
        template.sendBody(SupplierFeedRoutes.FEED, new SupplierFeed("northfield", List.of(
                item("gloves", "men", "GLOVES-" + unique))));

        assertThat(products.findBySku("GLOVES-" + unique)).isPresent();
    }

    @Disabled("enable in Lab 3")
    @Test
    void everyStepOfTheFeedIsARouteWithAnEndpointOfItsOwn() {
        assertThat(camel.getRoutes()).extracting(route -> route.getEndpoint().getEndpointUri()).contains(
                "direct://feed", "direct://feed-item", "direct://feed-accepted", "direct://feed-review",
                "direct://feed-rejected", "direct://feed-import", "direct://feed-audit");
    }

    /** The decider as a plain object: no route and no Camel needed to test a rule. */
    @Test
    void theDeciderKnowsWhatEachSupplierHasAgreedToDeliver() {
        FeedItemRules rules = new FeedItemRules(new FeedProperties("inbox", Duration.ofSeconds(30),
                Duration.ofSeconds(1), List.of("audio"), Map.of("northfield", List.of("men", "women"))));

        assertThat(rules.outsideAgreement("northfield", item("x", "men", "X-1"))).isFalse();
        assertThat(rules.outsideAgreement("northfield", item("x", "kitchen", "X-1"))).isTrue();
        assertThat(rules.outsideAgreement("northfield", item("x", null, "X-1"))).isTrue();
        // No agreement on record: no restriction.
        assertThat(rules.outsideAgreement("seaside", item("x", "kitchen", "X-1"))).isFalse();
    }

    /** ... and the same decider as a predicate of the route: when(method(rules, "outsideAgreement")). */
    @Disabled("enable in Lab 4")
    @Test
    void theRouteAsksTheBeanAndRejectsWhatIsOutsideTheAgreement(CapturedOutput output) {
        template.sendBody(SupplierFeedRoutes.FEED, new SupplierFeed("northfield", List.of(
                item("pan", "kitchen", "PAN-" + unique), item("socks", "men", "SOCKS-" + unique))));

        assertThat(products.findBySku("PAN-" + unique)).isEmpty();
        assertThat(products.findBySku("SOCKS-" + unique)).isPresent();
        assertThat(output.getOut()).contains("feed-audit").contains("REJECTED northfield PAN-" + unique
                + ": northfield has no agreement for category 'kitchen'");
    }

    private SupplierFeedItem item(String name, String category, String sku) {
        String key = "feedtest-" + name + "-" + unique;
        created.add(key);
        return new SupplierFeedItem(key, "Feed Test " + name, "Testers", category, sku, "One size");
    }
}
