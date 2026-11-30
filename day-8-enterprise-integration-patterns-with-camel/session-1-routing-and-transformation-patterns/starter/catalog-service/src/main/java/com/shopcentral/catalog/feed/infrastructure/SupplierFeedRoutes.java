package com.shopcentral.catalog.feed.infrastructure;

import com.shopcentral.catalog.feed.application.SupplierFeedImporter;
import com.shopcentral.catalog.feed.domain.SupplierFeed;
import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.dataformat.JsonLibrary;
import org.springframework.stereotype.Component;

/**
 * The supplier feed, from a folder into the catalogue, routed by its content (Day 8). Day 7's two file routes
 * become one, and behind it the feed is taken apart: every item finds its own way.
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
 *
 * <p>As the session starts, this class holds Day 7's two file routes and three small routes that are ready
 * (rejected, review, audit). The picture above is what it looks like when Lab 4 is done.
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
        // The inbox of Day 7, without the include filter: each route below adds its own.
        //   readLock=changed   a file that is still growing (somebody is copying it) is left for the next look
        //   move               where the file goes when the route has finished; relative to the inbox
        //   moveFailed         where it goes when the route threw: it is not tried again
        String inbox = "file:{{shopcentral.feed.inbox}}?delay={{shopcentral.feed.poll-delay}}&readLock=changed"
                + "&move=../done/${file:name}&moveFailed=../error/${file:name}";

        // TODO(lab-1.1): one consumer for every kind of feed file: include=.*\\.(json|xml|csv), the route id
        //                FILE_ROUTE_ID, and the second route goes.
        // TODO(lab-1.2): a choice on ${file:ext} picks the data format: json, xml (and translate), otherwise
        //                throw.
        // TODO(lab-1.3): a second choice, on the bean: no supplier (throw), no items (warn), otherwise import.
        from(inbox + "&include=.*\\.json")
                .routeId("supplier-feed-json")
                .onCompletion().process(FeedFileRequestId::clear).end()
                .process(new FeedFileRequestId())
                .log("Feed file ${file:name} taken from the inbox (${file:size} bytes)")
                .unmarshal().json(JsonLibrary.Jackson, SupplierFeed.class)
                .bean(importer, "importFeed(${body.supplier}, ${body.items})")
                .log("Feed file ${file:name} imported: ${body.received} received, ${body.created} created, "
                        + "${body.updated} updated, ${body.unchanged} unchanged, ${body.rejected.size} rejected");

        from(inbox + "&include=.*\\.xml")
                .routeId("supplier-feed-xml")
                .onCompletion().process(FeedFileRequestId::clear).end()
                .process(new FeedFileRequestId())
                .log("Feed file ${file:name} taken from the inbox (${file:size} bytes)")
                .unmarshal().jacksonXml(HarbourlineCatalogue.class)
                .bean(translator, "fromHarbourline")
                .bean(importer, "importFeed(${body.supplier}, ${body.items})")
                .log("Feed file ${file:name} imported: ${body.received} received, ${body.created} created, "
                        + "${body.updated} updated, ${body.unchanged} unchanged, ${body.rejected.size} rejected");

        // ---- Lab 2: a reusable endpoint; Lab 4: the splitter ------------------------------------------------
        // TODO(lab-2.1): from(FEED), the route FEED_ROUTE_ID: the headers "supplier" and "feedSize", and the
        //                importer's call, which moves here from the file route.
        // TODO(lab-4.1): in the route of lab-2.1, the splitter takes the place of the importer's call.

        // ---- Lab 2: complex deciders as bean predicates; Lab 4: the content-based router --------------------
        // TODO(lab-2.3): from("direct:feed-item"), the route ITEM_ROUTE_ID: the header "sku", and a choice that
        //                asks the bean: outside the agreement to direct:feed-rejected, otherwise to
        //                direct:feed-accepted.
        // TODO(lab-4.2): in the route of lab-2.3, a second when(...) between the two: a reviewed category goes
        //                to direct:feed-review.

        // Ready. The error route of the feed: an item that is not taken, and why.
        from("direct:feed-rejected")
                .routeId("supplier-feed-rejected")
                .log(LoggingLevel.WARN, "feed-audit", "REJECTED ${header.supplier} ${body.sku}: ${header.supplier} "
                        + "has no agreement for category '${body.categoryKey}'");

        // Ready. Put aside for a person: the item as a JSON file, feeds/review/<supplier>-<sku>.json.
        from("direct:feed-review")
                .routeId("supplier-feed-review")
                .log(LoggingLevel.INFO, "feed-audit", "REVIEW ${header.supplier} ${body.sku}: category '${body.categoryKey}' is "
                        + "reviewed before it enters the catalogue")
                .marshal().json(JsonLibrary.Jackson, true)
                .to("file:{{shopcentral.feed.inbox}}/../review?fileName=${header.supplier}-${header.sku}.json");

        // ---- Lab 3: pipeline and multicast ----------------------------------------------------------------
        // TODO(lab-3.1): from("direct:feed-import"), the route "supplier-feed-import": a pipeline of three
        //                steps, from an item to a feed of one to the importer's report, and a log line.
        // TODO(lab-3.2): from("direct:feed-accepted"), the route "supplier-feed-accepted": a multicast to
        //                direct:feed-import and direct:feed-audit.

        // Ready. One line per accepted item in the log "feed-audit".
        from("direct:feed-audit")
                .routeId("supplier-feed-audit")
                .log(LoggingLevel.INFO, "feed-audit", "ACCEPTED ${header.supplier} ${body.sku}: product "
                        + "'${body.productKey}', category '${body.categoryKey}'");
    }
}
