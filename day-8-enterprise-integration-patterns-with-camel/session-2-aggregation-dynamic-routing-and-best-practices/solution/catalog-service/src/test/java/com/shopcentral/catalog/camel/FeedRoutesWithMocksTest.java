package com.shopcentral.catalog.camel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.shopcentral.catalog.CatalogConfiguration;
import com.shopcentral.catalog.feed.application.FeedSummaries;
import com.shopcentral.catalog.feed.application.SupplierFeedImporter;
import com.shopcentral.catalog.feed.domain.FeedReport;
import com.shopcentral.catalog.feed.domain.SupplierFeed;
import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import com.shopcentral.catalog.feed.infrastructure.FeedItemRules;
import com.shopcentral.catalog.feed.infrastructure.FeedOutcomes;
import com.shopcentral.catalog.feed.infrastructure.FeedTranslator;
import com.shopcentral.catalog.feed.infrastructure.SupplierFeedRoutes;
import com.shopcentral.catalog.testing.fake.InMemoryCategoryRepository;
import com.shopcentral.catalog.testing.fake.InMemoryProductRepository;
import org.apache.camel.CamelContext;
import org.apache.camel.EndpointInject;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.AdviceWith;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spring.boot.CamelAutoConfiguration;
import org.apache.camel.test.spring.junit6.CamelSpringBootTest;
import org.apache.camel.test.spring.junit6.MockEndpoints;
import org.apache.camel.test.spring.junit6.UseAdviceWith;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;

/**
 * D8-S2 Lab 5 · Testing a route, with Camel's test support. No web server, no database, no folder: a Spring
 * context with Camel, the feed's real routes and the importer on in-memory repositories; it starts in well
 * under a second.
 *
 * <ul>
 *   <li>{@code @CamelSpringBootTest}: Camel's JUnit extension for a Spring Boot test.</li>
 *   <li>{@code @MockEndpoints("direct:feed-*")}: in front of every matching endpoint Camel puts a mock,
 *       {@code mock:direct:feed-audit} and so on, that records what passes and lets it pass. A test says what
 *       it expects there and asks whether it happened.</li>
 *   <li>{@code @UseAdviceWith} and {@code AdviceWith.adviceWith(...)}: before the context is started, a test
 *       changes a route for itself: another {@code from}, a step replaced. The route's code is not touched.</li>
 * </ul>
 */
@CamelSpringBootTest
@SpringBootTest(classes = FeedRoutesWithMocksTest.FeedRoutesOnly.class, properties = {
        "shopcentral.feed.redeliveries=2", "shopcentral.feed.redelivery-delay=10ms",
        "shopcentral.feed.summary-timeout=500ms", "camel.mdc.enabled=false"})
@UseAdviceWith
@MockEndpoints("direct:feed-*")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class FeedRoutesWithMocksTest {

    /** The feed's routes and what they call, and nothing else of the application. */
    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({CamelAutoConfiguration.class, JacksonAutoConfiguration.class})
    @Import({CatalogConfiguration.class, SupplierFeedRoutes.class, FeedTranslator.class, FeedItemRules.class,
            FeedOutcomes.class, FeedSummaries.class, SupplierFeedImporter.class, InMemoryProductRepository.class,
            InMemoryCategoryRepository.class})
    static class FeedRoutesOnly {
    }

    @Autowired
    CamelContext camel;
    @Autowired
    ProducerTemplate template;
    @Autowired
    FeedSummaries summaries;
    @EndpointInject("mock:direct:feed-accepted")
    MockEndpoint accepted;
    @EndpointInject("mock:direct:feed-review")
    MockEndpoint review;
    @EndpointInject("mock:direct:feed-rejected")
    MockEndpoint rejected;
    @EndpointInject("mock:direct:feed-audit")
    MockEndpoint audit;
    @EndpointInject("mock:direct:feed-dead-letter")
    MockEndpoint deadLetter;

    /** replaceFromWith: the file route without a file. The test is the consumer. */
    @Test
    void theFileRouteIsFedByTheTestAndTheMocksSayWhereEveryItemWent() throws Exception {
        AdviceWith.adviceWith(camel, SupplierFeedRoutes.FILE_ROUTE_ID,
                route -> route.replaceFromWith("direct:a-feed-file"));
        camel.start();
        accepted.expectedMessageCount(3);
        review.expectedMessageCount(1);
        rejected.expectedMessageCount(1);
        audit.expectedBodiesReceived(
                new SupplierFeedItem("enamel-kettle", "Enamel Kettle", "Harbourline", "kitchen", "KETTLE-RED", "Red"),
                new SupplierFeedItem("enamel-kettle", "Enamel Kettle", "Harbourline", "kitchen", "KETTLE-BLUE", "Blue"),
                new SupplierFeedItem("lighthouse-guide", "A Guide to Lighthouses", "Harbourline Press", "books",
                        "BOOK-LIGHT-HB", "Hardback"));
        deadLetter.expectedMessageCount(0);

        template.sendBodyAndHeader("direct:a-feed-file",
                java.nio.file.Files.readString(java.nio.file.Path.of("../feeds/harbourline-autumn.xml")),
                Exchange.FILE_NAME, "harbourline-autumn.xml");

        MockEndpoint.assertIsSatisfied(camel);
        assertThat(review.getExchanges().get(0).getMessage().getBody(SupplierFeedItem.class).sku())
                .isEqualTo("RADIO-DAB");
        assertThat(rejected.getExchanges().get(0).getMessage().getHeader("supplier")).isEqualTo("harbourline");
    }

    /**
     * weaveById: the step with the id "call-importer" is replaced by one that fails twice and then answers.
     * The error handler tries again, the third attempt succeeds, and nobody outside the route notices.
     */
    @Test
    void aStepThatFailsTwiceIsRedeliveredAndTheItemIsImportedAfterAll() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        AdviceWith.adviceWith(camel, "supplier-feed-import", route -> route.weaveById("call-importer").replace()
                .process(exchange -> {
                    if (attempts.incrementAndGet() <= 2) {
                        throw new IllegalStateException("The database is busy (attempt " + attempts.get() + ")");
                    }
                    exchange.getMessage().setBody(new FeedReport("northfield", 1, 1, 0, 0, List.of()));
                }));
        camel.start();
        deadLetter.expectedMessageCount(0);

        template.sendBodyAndHeader(SupplierFeedRoutes.FEED, new SupplierFeed("northfield", List.of(
                new SupplierFeedItem("wool-jumper", "Wool Jumper", "Northfield", "men", "JUMPER-M", "Size M"))),
                "requestId", "flaky-1");

        MockEndpoint.assertIsSatisfied(camel);
        assertThat(attempts).hasValue(3);
        org.awaitility.Awaitility.await().untilAsserted(() -> assertThat(summaries.latest())
                .anyMatch(summary -> summary.feedId().equals("flaky-1") && summary.created() == 1
                        && "size".equals(summary.completedBy())));
    }

    /** ... and one that never succeeds ends in the dead-letter route, as the item that came in. */
    @Test
    void aStepThatKeepsFailingSendsTheOriginalItemToTheDeadLetterRouteAndTheFeedGoesOn() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        AdviceWith.adviceWith(camel, "supplier-feed-import", route -> route.weaveById("call-importer").replace()
                .process(exchange -> {
                    SupplierFeed feedOfOne = exchange.getMessage().getBody(SupplierFeed.class);
                    if (feedOfOne.items().get(0).sku().equals("JUMPER-M")) {
                        attempts.incrementAndGet();
                        throw new IllegalStateException("The database is down");
                    }
                    exchange.getMessage().setBody(new FeedReport("northfield", 1, 1, 0, 0, List.of()));
                }));
        camel.start();
        SupplierFeedItem bad = new SupplierFeedItem("wool-jumper", "Wool Jumper", "Northfield", "men", "JUMPER-M",
                "Size M");
        SupplierFeedItem good = new SupplierFeedItem("wool-jumper", "Wool Jumper", "Northfield", "men", "JUMPER-L",
                "Size L");
        // useOriginalMessage: the item, not the feed-of-one the failing step had in its hands.
        deadLetter.expectedBodiesReceived(bad);
        audit.expectedBodiesReceived(bad, good);

        template.sendBodyAndHeader(SupplierFeedRoutes.FEED, new SupplierFeed("northfield", List.of(bad, good)),
                "requestId", "broken-1");

        MockEndpoint.assertIsSatisfied(camel);
        // The first attempt and two redeliveries.
        assertThat(attempts).hasValue(3);
        // One of two outcomes never arrives: the summary is closed by the timeout.
        org.awaitility.Awaitility.await().untilAsserted(() -> assertThat(summaries.latest())
                .anyMatch(summary -> summary.feedId().equals("broken-1") && summary.received() == 1
                        && "timeout".equals(summary.completedBy())));
    }
}
