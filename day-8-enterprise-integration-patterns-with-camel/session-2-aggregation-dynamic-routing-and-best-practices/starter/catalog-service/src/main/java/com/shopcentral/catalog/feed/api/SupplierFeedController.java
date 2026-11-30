package com.shopcentral.catalog.feed.api;

import java.util.List;

import com.shopcentral.catalog.feed.application.FeedSummaries;
import com.shopcentral.catalog.feed.application.SupplierFeedImporter;
import com.shopcentral.catalog.feed.domain.FeedReport;
import com.shopcentral.catalog.feed.domain.FeedSummary;
import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * A supplier's feed over HTTP. {@code @RestController} is {@code @Controller} plus {@code @ResponseBody}: the
 * return value is not the name of a view, it is the body, written by a message converter. {@code @RequestBody}
 * is the same in the other direction: a converter reads the JSON array into the list.
 *
 * <p>An item that cannot be used is not an HTTP error: the answer is 200 with the report, and the report says
 * what was rejected.
 */
@RestController
public class SupplierFeedController {

    private final SupplierFeedImporter importer;
    private final FeedSummaries summaries;

    public SupplierFeedController(SupplierFeedImporter importer, FeedSummaries summaries) {
        this.importer = importer;
        this.summaries = summaries;
    }

    /** D8-S2: what became of the feeds that arrived as files, the newest first; one summary per feed. */
    @GetMapping("/api/supplier-feeds/summaries")
    public List<FeedSummary> summaries() {
        return summaries.latest();
    }

    @PostMapping("/api/supplier-feeds/{supplier}")
    public FeedReport importFeed(@PathVariable String supplier, @RequestBody List<SupplierFeedItem> items) {
        return importer.importFeed(supplier, items);
    }
}
