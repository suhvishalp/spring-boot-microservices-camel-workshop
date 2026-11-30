package com.shopcentral.catalog.feed.infrastructure;

import com.shopcentral.catalog.feed.domain.FeedItemOutcome;
import com.shopcentral.catalog.feed.domain.FeedItemOutcome.Result;
import com.shopcentral.catalog.feed.domain.FeedReport;
import org.apache.camel.Header;
import org.springframework.stereotype.Component;

/**
 * Turns the end of each way through the feed's routes into the same kind of message, a {@link FeedItemOutcome}
 * (D8-S2 Lab 1): the aggregator can only put together what looks alike.
 */
@Component
public class FeedOutcomes {

    /** The importer's report on a feed of one item. */
    public FeedItemOutcome imported(@Header("sku") String sku, FeedReport report) {
        if (!report.rejected().isEmpty()) {
            // "Item 1: category 'garden' does not exist": the position is always 1 here and says nothing.
            return new FeedItemOutcome(sku, Result.REJECTED, report.rejected().get(0).replaceFirst("^Item 1: ", ""));
        }
        return new FeedItemOutcome(sku, report.created() > 0 ? Result.CREATED
                : report.updated() > 0 ? Result.UPDATED : Result.UNCHANGED, null);
    }

    public FeedItemOutcome review(@Header("sku") String sku) {
        return new FeedItemOutcome(sku, Result.REVIEW, null);
    }

    public FeedItemOutcome rejected(@Header("sku") String sku, @Header("reason") String reason) {
        return new FeedItemOutcome(sku, Result.REJECTED, reason);
    }
}
