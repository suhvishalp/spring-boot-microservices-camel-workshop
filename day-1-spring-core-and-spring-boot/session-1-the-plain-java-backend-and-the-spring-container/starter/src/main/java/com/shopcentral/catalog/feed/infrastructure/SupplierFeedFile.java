package com.shopcentral.catalog.feed.infrastructure;

import java.nio.file.Path;
import java.util.List;

import com.shopcentral.catalog.feed.application.SupplierFeedImporter;
import com.shopcentral.catalog.feed.domain.FeedReport;
import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import com.shopcentral.shared.config.AppConfig;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads one feed file, {@code {"supplier": "...", "items": [...]}}, and hands it to the importer.
 */
// TODO(lab-2.7): @Component
public final class SupplierFeedFile {

    /** The file's content. */
    public record Feed(String supplier, List<SupplierFeedItem> items) {
    }

    private final JsonMapper json;
    private final SupplierFeedImporter importer;
    private final AppConfig config;

    public SupplierFeedFile(JsonMapper json, SupplierFeedImporter importer, AppConfig config) {
        this.json = json;
        this.importer = importer;
        this.config = config;
    }

    /** Imports the file named by {@code shopcentral.feed.file}, if there is one. */
    // TODO(lab-5.2): @PostConstruct
    void importConfiguredFile() {
        String file = config.get("shopcentral.feed.file");
        if (!file.isBlank()) {
            importFile(Path.of(file));
        }
    }

    public FeedReport importFile(Path file) {
        Feed feed = json.readValue(file.toFile(), Feed.class);
        return importer.importFeed(feed.supplier(), feed.items());
    }
}
