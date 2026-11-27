package com.shopcentral.catalog.feed.api;

import com.shopcentral.catalog.feed.application.SupplierFeedImporter;

/**
 * A supplier's feed over HTTP: {@code POST /api/supplier-feeds/{supplier}} takes a JSON array of feed items and
 * answers with the report of the import.
 *
 * <p>An item that cannot be used is not an HTTP error: the answer is 200 with the report, and the report says
 * what was rejected.
 */
// TODO(lab-1.2): make this class a controller. Use @Controller first, so that you see what @ResponseBody adds.
public class SupplierFeedController {

    private final SupplierFeedImporter importer;

    public SupplierFeedController(SupplierFeedImporter importer) {
        this.importer = importer;
    }

    // TODO(lab-1.2): the handler method for POST /api/supplier-feeds/{supplier}. The supplier comes from the
    //                path, the items from the body (a List<SupplierFeedItem>), and importer.importFeed(supplier,
    //                items) gives the FeedReport to answer with.

    // TODO(lab-1.3): collapse @Controller and @ResponseBody into @RestController.
}
