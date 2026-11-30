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
        // TODO(lab-1.1) the first outcome of a feed (summary == null) starts a FeedSummary from its headers;
        //   every later one is added to the summary collected so far.
        return outcome;
    }
}
