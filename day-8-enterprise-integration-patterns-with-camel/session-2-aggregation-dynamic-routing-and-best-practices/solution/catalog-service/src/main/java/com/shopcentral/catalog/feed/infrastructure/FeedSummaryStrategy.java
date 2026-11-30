package com.shopcentral.catalog.feed.infrastructure;

import com.shopcentral.catalog.feed.domain.FeedItemOutcome;
import com.shopcentral.catalog.feed.domain.FeedSummary;
import org.apache.camel.AggregationStrategy;
import org.apache.camel.Exchange;

/**
 * How the aggregator puts the outcomes of one feed together (D8-S2 Lab 1). Camel calls {@link #aggregate} once
 * per message that arrives for a group: {@code summary} is what was collected so far ({@code null} for the
 * first message), {@code outcome} is the newcomer. What is returned is kept until the next one arrives or the
 * group completes.
 */
public class FeedSummaryStrategy implements AggregationStrategy {

    @Override
    public Exchange aggregate(Exchange summary, Exchange outcome) {
        FeedItemOutcome item = outcome.getMessage().getBody(FeedItemOutcome.class);
        if (summary == null) {
            // The first outcome of a feed: its headers say which feed, whose, and how many items to expect.
            outcome.getMessage().setBody(FeedSummary.of(
                    outcome.getMessage().getHeader(SupplierFeedRoutes.FEED_ID, String.class),
                    outcome.getMessage().getHeader(SupplierFeedRoutes.SUPPLIER, String.class),
                    outcome.getMessage().getHeader(SupplierFeedRoutes.FEED_SIZE, Integer.class)).plus(item));
            return outcome;
        }
        summary.getMessage().setBody(summary.getMessage().getBody(FeedSummary.class).plus(item));
        return summary;
    }
}
