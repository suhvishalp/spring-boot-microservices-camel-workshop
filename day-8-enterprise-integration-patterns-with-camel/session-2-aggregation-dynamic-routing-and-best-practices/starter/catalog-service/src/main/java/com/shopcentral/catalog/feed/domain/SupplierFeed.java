package com.shopcentral.catalog.feed.domain;

import java.util.List;

/**
 * A whole feed as the importer takes it: who sent it, and its lines. It is also, field for field, what the
 * first supplier's JSON file contains ({@code feeds/northfield.json}), so that file is unmarshalled straight
 * into this record. A supplier with a format of its own is translated into it.
 */
public record SupplierFeed(String supplier, List<SupplierFeedItem> items) {
}
