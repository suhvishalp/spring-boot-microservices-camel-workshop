package com.shopcentral.catalog.feed.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * One feed, put together again after it was split and its items went their different ways (D8-S2 Lab 1).
 *
 * @param feedId      what the items of one feed have in common: the request id the file route gave the file
 * @param expected    how many items the feed had when it was split
 * @param received    how many outcomes arrived; less than {@code expected} when an item was lost on the way
 * @param rejections  one sentence per rejected item
 * @param completedBy why the summary was closed: {@code size} (every outcome arrived) or {@code timeout} (the
 *                    wait for the missing ones ended); {@code null} while it is still being collected
 */
public record FeedSummary(String feedId, String supplier, int expected, int received, int created, int updated,
                          int unchanged, int review, int rejected, List<String> rejections, String completedBy) {

    public static FeedSummary of(String feedId, String supplier, int expected) {
        return new FeedSummary(feedId, supplier, expected, 0, 0, 0, 0, 0, 0, List.of(), null);
    }

    /** This summary and one more outcome. */
    public FeedSummary plus(FeedItemOutcome outcome) {
        List<String> all = new ArrayList<>(rejections);
        if (outcome.result() == FeedItemOutcome.Result.REJECTED) {
            all.add(outcome.sku() + ": " + outcome.detail());
        }
        return new FeedSummary(feedId, supplier, expected, received + 1,
                created + count(outcome, FeedItemOutcome.Result.CREATED),
                updated + count(outcome, FeedItemOutcome.Result.UPDATED),
                unchanged + count(outcome, FeedItemOutcome.Result.UNCHANGED),
                review + count(outcome, FeedItemOutcome.Result.REVIEW),
                rejected + count(outcome, FeedItemOutcome.Result.REJECTED), List.copyOf(all), completedBy);
    }

    public FeedSummary completedBy(String completedBy) {
        return new FeedSummary(feedId, supplier, expected, received, created, updated, unchanged, review, rejected,
                rejections, completedBy);
    }

    /** Whether every item of the feed is accounted for. */
    public boolean complete() {
        return received == expected;
    }

    public int imported() {
        return created + updated + unchanged;
    }

    private static int count(FeedItemOutcome outcome, FeedItemOutcome.Result result) {
        return outcome.result() == result ? 1 : 0;
    }
}
