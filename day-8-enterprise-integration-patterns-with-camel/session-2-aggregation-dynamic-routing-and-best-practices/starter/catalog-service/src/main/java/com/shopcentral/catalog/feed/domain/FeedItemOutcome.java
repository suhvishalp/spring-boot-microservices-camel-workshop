package com.shopcentral.catalog.feed.domain;

/**
 * What became of one item of a feed (D8-S2): the message every way through the feed's routes ends with, and
 * what the aggregator collects into a {@link FeedSummary}.
 *
 * @param detail for a rejected item, why
 */
public record FeedItemOutcome(String sku, Result result, String detail) {

    public enum Result {
        /** Imported: a new product. */
        CREATED,
        /** Imported: a new or renamed variant of a known product. */
        UPDATED,
        /** Imported, and nothing had to change. */
        UNCHANGED,
        /** Put aside for a person to look at; not imported. */
        REVIEW,
        /** Not taken: by the route (no agreement) or by the importer (its own rules). */
        REJECTED
    }
}
