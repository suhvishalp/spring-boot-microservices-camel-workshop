package com.shopcentral.catalog.feed.application;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import com.shopcentral.catalog.feed.domain.FeedSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The summaries of the feeds that were handled, the newest first: what {@code GET /api/supplier-feeds/summaries}
 * shows. In memory, the last twenty; a summary is also one line in the log.
 */
@Service
public class FeedSummaries {

    private static final Logger log = LoggerFactory.getLogger(FeedSummaries.class);
    private static final int KEPT = 20;

    private final Deque<FeedSummary> latest = new ArrayDeque<>();

    public synchronized FeedSummary record(FeedSummary summary) {
        latest.addFirst(summary);
        while (latest.size() > KEPT) {
            latest.removeLast();
        }
        String counts = summary.received() + " of " + summary.expected() + " item(s): " + summary.imported()
                + " imported (" + summary.created() + " created, " + summary.updated() + " updated, "
                + summary.unchanged() + " unchanged), " + summary.review() + " for review, " + summary.rejected()
                + " rejected";
        if (summary.complete()) {
            log.info("Feed {} of {} is complete (by {}): {}", summary.feedId(), summary.supplier(),
                    summary.completedBy(), counts);
        } else {
            log.warn("Feed {} of {} is INCOMPLETE (closed by {}): {}; {} item(s) never reported back",
                    summary.feedId(), summary.supplier(), summary.completedBy(), counts,
                    summary.expected() - summary.received());
        }
        return summary;
    }

    public synchronized List<FeedSummary> latest() {
        return List.copyOf(latest);
    }
}
