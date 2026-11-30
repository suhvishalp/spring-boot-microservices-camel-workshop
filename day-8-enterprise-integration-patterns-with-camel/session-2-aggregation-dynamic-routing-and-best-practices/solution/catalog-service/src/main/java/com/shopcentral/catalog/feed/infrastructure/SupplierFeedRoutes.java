package com.shopcentral.catalog.feed.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.shopcentral.catalog.FeedProperties;
import com.shopcentral.catalog.feed.application.FeedSummaries;
import com.shopcentral.catalog.feed.application.SupplierFeedImporter;
import com.shopcentral.catalog.feed.domain.FeedReport;
import com.shopcentral.catalog.feed.domain.FeedSummary;
import com.shopcentral.catalog.feed.domain.SupplierFeed;
import org.apache.camel.Exchange;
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
 *     -&gt; direct:feed-outcome    every way ends here with a FeedItemOutcome
 *   supplier-feed-summary   aggregate by feed into a FeedSummary: by size, or by timeout           (D8-S2 Lab 1)
 *
 *   errorHandler: redelivery, then direct:feed-dead-letter; onException for unreadable files       (D8-S2 Lab 4)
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

    /** The headers every message of a feed carries: who sent it, which feed it is, how many items it has. */
    public static final String SUPPLIER = "supplier";
    public static final String FEED_ID = "feedId";
    public static final String FEED_SIZE = "feedSize";

    /** Where every item's way ends, with a {@code FeedItemOutcome}: the aggregator. */
    public static final String OUTCOME = "direct:feed-outcome";

    private final SupplierFeedImporter importer;
    private final FeedTranslator translator;
    private final FeedItemRules rules;
    private final FeedOutcomes outcomes;
    private final FeedSummaries summaries;
    private final FeedProperties properties;

    public SupplierFeedRoutes(SupplierFeedImporter importer, FeedTranslator translator, FeedItemRules rules,
                              FeedOutcomes outcomes, FeedSummaries summaries, FeedProperties properties) {
        this.properties = properties;
        this.importer = importer;
        this.translator = translator;
        this.rules = rules;
        this.outcomes = outcomes;
        this.summaries = summaries;
    }

    @Override
    public void configure() {
        // ---- D8-S2 Lab 4: error handling, for every route of this class ------------------------------------
        // The error handler is what a route does with an exception no step caught. Camel's default logs it with
        // a stack trace and gives up. This one tries the failed step again (a database that was busy for a
        // moment is not a reason to lose an item), and when that did not help sends the message to the
        // dead-letter route and calls the matter handled: the rest of the feed goes on.
        errorHandler(deadLetterChannel("direct:feed-dead-letter")
                // How often and how patiently: settings, shopcentral.feed.redeliveries and redelivery-delay in
                // the configuration repository. The builder wants numbers, so they come through the properties
                // bean and not as {{...}} placeholders.
                .maximumRedeliveries(properties.redeliveries())
                .redeliveryDelay(properties.redeliveryDelay().toMillis())
                .useExponentialBackOff().backOffMultiplier(2)
                .retryAttemptedLogLevel(LoggingLevel.WARN)
                // The dead-letter route gets the message as it came into the failing route (the item), not as
                // the failing step left it; and it writes the log line itself, without a stack trace.
                .useOriginalMessage()
                .logExhausted(false));

        // onException: for these exceptions, something else. A file that cannot be read will not become
        // readable by trying again: no redelivery, one line in the log, and handled(false) leaves the exchange
        // failed, which is what makes the file consumer move the file to feeds/error.
        onException(JsonProcessingException.class, UnreadableFeedException.class)
                .maximumRedeliveries(0)
                .handled(false)
                .logExhausted(false)
                .logRetryAttempted(false)
                // Jackson's messages go on for several lines; the first says what is wrong.
                .setHeader("reason", method(SupplierFeedRoutes.class, "firstLine"))
                .log(LoggingLevel.WARN, "Feed file ${file:name} cannot be used (${header.reason}): it is put "
                        + "aside in the error folder");

        from("direct:feed-dead-letter")
                .routeId("supplier-feed-dead-letter")
                .setHeader("reason", method(SupplierFeedRoutes.class, "firstLine"))
                .log(LoggingLevel.ERROR, "feed-audit", "DEAD LETTER ${header.supplier} ${header.sku}: every attempt "
                        + "failed (${header.reason}); the item is in the dead-letter folder")
                .marshal().json(JsonLibrary.Jackson, true)
                .to("file:{{shopcentral.feed.inbox}}/../dead-letter?fileName=${header.supplier}-${header.sku}.json");

        // ---- Lab 1: choice and the Simple language -------------------------------------------------------
        // One consumer for every kind of feed file. Which data format fits is decided per message.
        from("file:{{shopcentral.feed.inbox}}?delay={{shopcentral.feed.poll-delay}}&readLock=changed"
                + "&move=../done/${file:name}&moveFailed=../error/${file:name}&include=.*\\.(json|xml|csv)")
                .routeId(FILE_ROUTE_ID)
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
                        .throwException(UnreadableFeedException.class, "there is no data format for .${file:ext}")
                .end()
                // A second choice, on the bean this time: Simple reads properties and calls methods of the body.
                .choice()
                    .when(simple("${body.supplier} == null || ${body.supplier} == ''"))
                        .throwException(UnreadableFeedException.class, "it does not say which supplier it is from")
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
                .setHeader(FEED_SIZE, simple("${body.items.size}"))
                // What the items of one feed have in common, for the aggregator: the file's request id, or for
                // a feed that came another way the id of this exchange.
                .process(exchange -> exchange.getMessage().setHeader(FEED_ID, exchange.getMessage()
                        .getHeader(FeedFileRequestId.HEADER, exchange.getExchangeId(), String.class)))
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
                .setHeader("reason", simple("${header.supplier} has no agreement for category '${body.categoryKey}'"))
                .log(LoggingLevel.WARN, "feed-audit", "REJECTED ${header.supplier} ${body.sku}: ${header.reason}")
                // D8-S2 Lab 1: every way ends with a FeedItemOutcome, sent to the aggregator.
                .bean(outcomes, "rejected")
                .to(OUTCOME);

        // Put aside for a person: the item as a JSON file, feeds/review/<supplier>-<sku>.json.
        from("direct:feed-review")
                .routeId("supplier-feed-review")
                .log(LoggingLevel.INFO, "feed-audit", "REVIEW ${header.supplier} ${body.sku}: category "
                        + "'${body.categoryKey}' is reviewed before it enters the catalogue")
                .marshal().json(JsonLibrary.Jackson, true)
                .to("file:{{shopcentral.feed.inbox}}/../review?fileName=${header.supplier}-${header.sku}.json")
                .bean(outcomes, "review")
                .to(OUTCOME);

        // ---- D8-S2 Lab 1: aggregation ------------------------------------------------------------------------
        // The Aggregator: messages that belong together (the same feedId) are collected into one, by
        // FeedSummaryStrategy, until the group is complete. Two rules say when that is:
        //   completionSize     as many outcomes as the feed had items: everything is accounted for
        //   completionTimeout  nothing new for this long: an item was lost on the way (it failed and went to
        //                      the dead-letter route); the summary is closed as it is, and says so
        // The steps inside aggregate()...end() run once per completed group, on the summary.
        from(OUTCOME)
                .routeId("supplier-feed-summary")
                .aggregate(header(FEED_ID), new FeedSummaryStrategy())
                    // An outcome without a feedId belongs to no feed (an item sent to a route by hand): dropped.
                    .ignoreInvalidCorrelationKeys()
                    .completionSize(header(FEED_SIZE))
                    .completionTimeout("{{shopcentral.feed.summary-timeout}}")
                    // Camel notes on the exchange which rule closed the group: size or timeout.
                    .process(exchange -> exchange.getMessage().setBody(exchange.getMessage()
                            .getBody(FeedSummary.class)
                            .completedBy(exchange.getProperty(Exchange.AGGREGATED_COMPLETED_BY, String.class))))
                    .bean(summaries, "record")
                .end();

        // ---- Lab 3: pipeline and multicast ----------------------------------------------------------------
        // Multicast: the SAME message to several endpoints, each gets its own copy. (to(a).to(b), a pipeline,
        // would hand b whatever a returned.) One after the other, on the thread that brought the message;
        // .multicast().parallelProcessing() would send both at once on threads of Camel's pool, where the
        // logging context has no request id, and the rest of the route would go on there too.
        from("direct:feed-accepted")
                .routeId("supplier-feed-accepted")
                // D8-S2: a multicast answers with ONE message. Which, an aggregation strategy says; this one keeps
                // the importer's report, whichever branch finished last.
                .multicast((report, answer) -> report != null
                        && report.getMessage().getBody() instanceof FeedReport ? report : answer)
                    .to("direct:feed-import", "direct:feed-audit")
                .end()
                // No report: the import failed for good and the item went to the dead-letter route (Lab 4). It
                // sends no outcome; the feed's summary will be one short, and closed by its timeout.
                .filter(body().isInstanceOf(FeedReport.class))
                    .bean(outcomes, "imported")
                    .to(OUTCOME)
                .end();

        // Pipeline: the steps one after the other, each working on the result of the one before. Every route
        // is a pipeline without saying so; .pipeline() says so.
        from("direct:feed-import")
                .routeId("supplier-feed-import")
                .pipeline()
                    .bean(translator, "feedOfOne")
                    // The step has an id: a test can find it by that name and put something else in its place.
                    .bean(importer, "importFeed(${body.supplier}, ${body.items})").id("call-importer")
                    .log("Item ${header.sku} of ${header.supplier} imported: ${body.created} created, "
                            + "${body.updated} updated, ${body.unchanged} unchanged, ${body.rejected.size} rejected")
                .end();

        from("direct:feed-audit")
                .routeId("supplier-feed-audit")
                .log(LoggingLevel.INFO, "feed-audit", "ACCEPTED ${header.supplier} ${body.sku}: product "
                        + "'${body.productKey}', category '${body.categoryKey}'");
    }

    /** The first line of the message of the exception that was caught. Camel hands it over by its type. */
    public static String firstLine(Exception failure) {
        String message = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        return message.lines().findFirst().orElse(message);
    }
}
