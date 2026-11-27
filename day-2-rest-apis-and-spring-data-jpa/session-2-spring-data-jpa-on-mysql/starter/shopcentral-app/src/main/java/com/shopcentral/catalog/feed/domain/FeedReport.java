package com.shopcentral.catalog.feed.domain;

import java.util.List;

/** What an import did with a feed. {@code rejected} has one sentence per item that was not accepted. */
public record FeedReport(String supplier, int received, int created, int updated, int unchanged,
                         List<String> rejected) {
}
