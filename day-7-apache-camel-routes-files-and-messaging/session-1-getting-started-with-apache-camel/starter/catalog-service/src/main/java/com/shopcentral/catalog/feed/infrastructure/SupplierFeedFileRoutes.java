package com.shopcentral.catalog.feed.infrastructure;

import com.shopcentral.catalog.feed.application.SupplierFeedImporter;
import org.apache.camel.builder.RouteBuilder;
import org.springframework.stereotype.Component;

/**
 * The supplier feed, from a folder into the catalogue (D7-S1 Labs 3 and 4). A supplier's file is dropped into
 * the inbox ({@code shopcentral.feed.inbox}, {@code feeds/inbox}); a route takes it, turns it into the
 * importer's model and calls {@link SupplierFeedImporter#importFeed}, the same method the HTTP route
 * {@code POST /api/supplier-feeds/{supplier}} ends in. The routes add a way in; the rules stay where they are.
 *
 * <pre>
 * feeds/inbox/northfield.json  --&gt; supplier-feed-json: unmarshal JSON --------------------.
 *                                                                                        +--&gt; importFeed
 * feeds/inbox/harbourline.xml  --&gt; supplier-feed-xml:  unmarshal XML --&gt; FeedTranslator --'
 *
 * afterwards the file is in feeds/done/, or in feeds/error/ when the route failed
 * </pre>
 *
 * Two routes, one per format, each with its own {@code include} filter on the same folder. On Day 8 they
 * become one route that chooses by the file's extension.
 */
@Component
public class SupplierFeedFileRoutes extends RouteBuilder {

    public static final String JSON_ROUTE_ID = "supplier-feed-json";
    public static final String XML_ROUTE_ID = "supplier-feed-xml";

    // Used from Lab 4 on; until then the route hands the file to the bean "supplierFeedFile" by its name.
    private final SupplierFeedImporter importer;
    private final FeedTranslator translator;

    public SupplierFeedFileRoutes(SupplierFeedImporter importer, FeedTranslator translator) {
        this.importer = importer;
        this.translator = translator;
    }

    @Override
    public void configure() {
        // TODO(lab-3.1) the URI of the inbox: the file component as a consumer, with delay, readLock, move
        //               and moveFailed
        // TODO(lab-3.2) the route supplier-feed-json: the inbox with include=.*\.json, a request id per file,
        //               a log line, the bean "supplierFeedFile", a log line with the report
        // TODO(lab-4.1) in supplier-feed-json: unmarshal the JSON into a SupplierFeed and call the importer,
        //               in the place of the bean "supplierFeedFile"
        // TODO(lab-4.4) the route supplier-feed-xml: include=.*\.xml, unmarshal into a HarbourlineCatalogue,
        //               translate, call the importer
    }
}
