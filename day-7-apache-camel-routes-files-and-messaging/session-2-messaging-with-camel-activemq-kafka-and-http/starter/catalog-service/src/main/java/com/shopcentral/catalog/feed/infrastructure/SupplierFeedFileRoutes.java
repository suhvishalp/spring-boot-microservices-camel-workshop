package com.shopcentral.catalog.feed.infrastructure;

import com.shopcentral.catalog.feed.application.SupplierFeedImporter;
import com.shopcentral.catalog.feed.domain.SupplierFeed;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.dataformat.JsonLibrary;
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

    private final SupplierFeedImporter importer;
    private final FeedTranslator translator;

    public SupplierFeedFileRoutes(SupplierFeedImporter importer, FeedTranslator translator) {
        this.importer = importer;
        this.translator = translator;
    }

    @Override
    public void configure() {
        // The file component, as a consumer: it looks into the folder every poll-delay and makes one exchange
        // per file, with the file as the body.
        //   readLock=changed   a file that is still growing (somebody is copying it) is left for the next look
        //   move               where the file goes when the route has finished; relative to the inbox
        //   moveFailed         where it goes when the route threw: it is not tried again
        // ${file:name} is the Simple language again, here evaluated by the file component.
        String inbox = "file:{{shopcentral.feed.inbox}}?delay={{shopcentral.feed.poll-delay}}&readLock=changed"
                + "&move=../done/${file:name}&moveFailed=../error/${file:name}";

        from(inbox + "&include=.*\\.json")
                .routeId(JSON_ROUTE_ID)
                .onCompletion().process(FeedFileRequestId::clear).end()
                .process(new FeedFileRequestId())
                .log("Feed file ${file:name} taken from the inbox (${file:size} bytes)")
                // Lab 4: the bytes of the file become a Java bean. camel-jackson, the JSON data format.
                .unmarshal().json(JsonLibrary.Jackson, SupplierFeed.class)
                // The seam. A bean call with arguments taken from the message: ${body.supplier} calls
                // supplier() on the record. What the method returns, a FeedReport, is the new body.
                .bean(importer, "importFeed(${body.supplier}, ${body.items})")
                .log("Feed file ${file:name} imported: ${body.received} received, ${body.created} created, "
                        + "${body.updated} updated, ${body.unchanged} unchanged, ${body.rejected.size} rejected");

        from(inbox + "&include=.*\\.xml")
                .routeId(XML_ROUTE_ID)
                .onCompletion().process(FeedFileRequestId::clear).end()
                .process(new FeedFileRequestId())
                .log("Feed file ${file:name} taken from the inbox (${file:size} bytes)")
                // camel-jacksonxml, the XML data format: the same library, another syntax.
                .unmarshal().jacksonXml(HarbourlineCatalogue.class)
                // The transformation after unmarshalling: the supplier's shape becomes ours.
                .bean(translator, "fromHarbourline")
                .bean(importer, "importFeed(${body.supplier}, ${body.items})")
                .log("Feed file ${file:name} imported: ${body.received} received, ${body.created} created, "
                        + "${body.updated} updated, ${body.unchanged} unchanged, ${body.rejected.size} rejected");
    }
}
