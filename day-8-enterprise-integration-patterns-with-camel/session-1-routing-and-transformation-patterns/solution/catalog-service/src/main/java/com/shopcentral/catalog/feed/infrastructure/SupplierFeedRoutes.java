package com.shopcentral.catalog.feed.infrastructure;

import com.shopcentral.catalog.feed.application.SupplierFeedImporter;
import com.shopcentral.catalog.feed.domain.SupplierFeed;
import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.dataformat.JsonLibrary;
import org.springframework.stereotype.Component;

/**
 * The supplier feed, from a folder into the catalogue, routed by its content (Day 8). Day 7's two file routes
 * are one now, and behind it the feed is taken apart: every item finds its own way.
 *
 * <pre>
 * feeds/inbox/*.json|xml|csv
 *   supplier-feed-file      choice on the file's extension: unmarshal JSON, or XML and translate   (D8-S1 Lab 1)
 *     -&gt; direct:feed                                                                              (Lab 2)
 *   supplier-feed           split into one message per item                                        (Lab 4)
 *     -&gt; direct:feed-item
 *   supplier-feed-item      content-based router; FeedItemRules decides                            (Labs 2, 4)
 *     -&gt; direct:feed-rejected   the supplier has not agreed to deliver this category: a warning
 *     -&gt; direct:feed-review     a category that is reviewed: a file in feeds/review, not imported
 *     -&gt; direct:feed-accepted   multicast to                                                       (Lab 3)
 *          direct:feed-import     a pipeline that ends in SupplierFeedImporter.importFeed   THE SEAM
 *          direct:feed-audit      one line in the log "feed-audit"
 * </pre>
 *
 * Every {@code direct:} endpoint is a route that can be called by name from anywhere in this CamelContext:
 * the file route calls {@code direct:feed}, and so can a test or another route that gets a feed some other
 * way. The importer is unchanged and still decides what an item does to the catalogue; the routes decide where
 * an item goes before it gets there.
 */
@Component
public class SupplierFeedRoutes extends RouteBuilder {

    public static final String FILE_ROUTE_ID = "supplier-feed-file";
    public static final String FEED_ROUTE_ID = "supplier-feed";
    public static final String ITEM_ROUTE_ID = "supplier-feed-item";

    /** A whole feed as a {@link SupplierFeed}: the reusable way in. */
    public static final String FEED = "direct:feed";

    /** The header every message of a feed carries: who sent the feed. */
    public static final String SUPPLIER = "supplier";

    private final SupplierFeedImporter importer;
    private final FeedTranslator translator;
    private final FeedItemRules rules;

    public SupplierFeedRoutes(SupplierFeedImporter importer, FeedTranslator translator, FeedItemRules rules) {
        this.importer = importer;
        this.translator = translator;
        this.rules = rules;
    }

    @Override
    public void configure() {
        // ---- Lab 1: choice and the Simple language -------------------------------------------------------
        // One consumer for every kind of feed file. Which data format fits is decided per message.
        from("file:{{shopcentral.feed.inbox}}?delay={{shopcentral.feed.poll-delay}}&readLock=changed"
                + "&move=../done/${file:name}&moveFailed=../error/${file:name}&include=.*\\.(json|xml|csv)")
                .routeId(FILE_ROUTE_ID)
                .onCompletion().process(FeedFileRequestId::clear).end()
                .process(new FeedFileRequestId())
                .log("Feed file ${file:name} taken from the inbox (${file:size} bytes)")
                // choice: the first when(...) whose predicate is true gets the message; otherwise, the rest.
                // The predicates are Simple: ${file:ext} is the extension of the file the message came from.
                .choice()
                    .when(simple("${file:ext} == 'json'"))
                        .unmarshal().json(JsonLibrary.Jackson, SupplierFeed.class)
                        // endChoice(): "back to the choice". The Java DSL loses track of where it is after
                        // some steps (unmarshal() is one); without it the next .when does not compile.
                        .endChoice()
                    .when(simple("${file:ext} == 'xml'"))
                        .unmarshal().jacksonXml(HarbourlineCatalogue.class)
                        .bean(translator, "fromHarbourline")
                        .endChoice()
                    .otherwise()
                        .throwException(IllegalArgumentException.class,
                                "No data format for a .${file:ext} feed: ${file:name} is put aside")
                .end()
                // A second choice, on the bean this time: Simple reads properties and calls methods of the body.
                .choice()
                    .when(simple("${body.supplier} == null || ${body.supplier} == ''"))
                        .throwException(IllegalArgumentException.class,
                                "Feed file ${file:name} does not say which supplier it is from")
                    .when(simple("${body.items.size} == 0"))
                        .log(LoggingLevel.WARN, "Feed file ${file:name} from ${body.supplier} is empty: nothing to do")
                    .otherwise()
                        .to(FEED)
                        .log("Feed file ${file:name} from ${header.supplier}: ${header.feedSize} item(s) routed")
                .end();

        // ---- Lab 2: a reusable endpoint; Lab 4: the splitter ------------------------------------------------
        from(FEED)
                .routeId(FEED_ROUTE_ID)
                // Headers travel with every message the splitter makes; the body will be one item.
                .setHeader(SUPPLIER, simple("${body.supplier}"))
                .setHeader("feedSize", simple("${body.items.size}"))
                // The Splitter: one message per element of the list, each sent through the steps up to end().
                .split(simple("${body.items}"))
                    .to("direct:feed-item")
                .end();

        // ---- Lab 4: the content-based router; Lab 2: complex deciders as bean predicates --------------------
        from("direct:feed-item")
                .routeId(ITEM_ROUTE_ID)
                .setHeader("sku", simple("${body.sku}"))
                .choice()
                    // A decision that needs configuration and more than one line is a method of a bean.
                    .when(method(rules, "outsideAgreement"))
                        .to("direct:feed-rejected")
                    // One that fits into a line stays in the route: Simple's "in" over a list from properties.
                    .when(simple("${body.categoryKey} in '{{shopcentral.feed.review-categories}}'"))
                        .to("direct:feed-review")
                    .otherwise()
                        .to("direct:feed-accepted")
                .end();

        // The error route of the feed: an item that is not taken, and why.
        from("direct:feed-rejected")
                .routeId("supplier-feed-rejected")
                .log(LoggingLevel.WARN, "feed-audit", "REJECTED ${header.supplier} ${body.sku}: ${header.supplier} "
                        + "has no agreement for category '${body.categoryKey}'");

        // Put aside for a person: the item as a JSON file, feeds/review/<supplier>-<sku>.json.
        from("direct:feed-review")
                .routeId("supplier-feed-review")
                .log(LoggingLevel.INFO, "feed-audit", "REVIEW ${header.supplier} ${body.sku}: category '${body.categoryKey}' is "
                        + "reviewed before it enters the catalogue")
                .marshal().json(JsonLibrary.Jackson, true)
                .to("file:{{shopcentral.feed.inbox}}/../review?fileName=${header.supplier}-${header.sku}.json");

        // ---- Lab 3: pipeline and multicast ----------------------------------------------------------------
        // Multicast: the SAME message to several endpoints, each gets its own copy. (to(a).to(b), a pipeline,
        // would hand b whatever a returned.) One after the other, on the thread that brought the message;
        // .multicast().parallelProcessing() would send both at once on threads of Camel's pool, where the
        // logging context has no request id, and the rest of the route would go on there too.
        from("direct:feed-accepted")
                .routeId("supplier-feed-accepted")
                .multicast()
                    .to("direct:feed-import", "direct:feed-audit")
                .end();

        // Pipeline: the steps one after the other, each working on the result of the one before. Every route
        // is a pipeline without saying so; .pipeline() says so.
        from("direct:feed-import")
                .routeId("supplier-feed-import")
                .pipeline()
                    .bean(translator, "feedOfOne")
                    .bean(importer, "importFeed(${body.supplier}, ${body.items})")
                    .log("Item ${header.sku} of ${header.supplier} imported: ${body.created} created, "
                            + "${body.updated} updated, ${body.unchanged} unchanged, ${body.rejected.size} rejected")
                .end();

        from("direct:feed-audit")
                .routeId("supplier-feed-audit")
                .log(LoggingLevel.INFO, "feed-audit", "ACCEPTED ${header.supplier} ${body.sku}: product "
                        + "'${body.productKey}', category '${body.categoryKey}'");
    }
}
