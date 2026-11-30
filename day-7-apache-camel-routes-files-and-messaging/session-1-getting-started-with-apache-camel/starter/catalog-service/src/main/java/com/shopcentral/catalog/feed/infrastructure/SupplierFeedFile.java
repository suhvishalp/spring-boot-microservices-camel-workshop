package com.shopcentral.catalog.feed.infrastructure;

import java.io.File;

import com.shopcentral.catalog.feed.application.SupplierFeedImporter;
import com.shopcentral.catalog.feed.domain.FeedReport;
import com.shopcentral.catalog.feed.domain.SupplierFeed;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads one feed file, {@code {"supplier": "...", "items": [...]}}, with Spring's own JSON mapper and hands it
 * to the importer. Until Day 6 this class imported one file at start-up; that part is gone, and the method
 * that is left has no caller until the file route of D7-S1 Lab 3 calls it for every file in the inbox.
 *
 * <p>TODO(lab-4.2) delete this class: from Lab 4 the route unmarshals the file itself.
 */
@Component
public class SupplierFeedFile {

    private final JsonMapper json;
    private final SupplierFeedImporter importer;

    public SupplierFeedFile(JsonMapper json, SupplierFeedImporter importer) {
        this.json = json;
        this.importer = importer;
    }

    public FeedReport importFile(File file) {
        SupplierFeed feed = json.readValue(file, SupplierFeed.class);
        return importer.importFeed(feed.supplier(), feed.items());
    }
}
