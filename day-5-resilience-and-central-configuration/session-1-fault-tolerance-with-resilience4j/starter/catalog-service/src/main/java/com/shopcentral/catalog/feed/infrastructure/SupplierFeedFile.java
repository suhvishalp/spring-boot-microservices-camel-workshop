package com.shopcentral.catalog.feed.infrastructure;

import java.nio.file.Path;
import java.util.List;

import com.shopcentral.catalog.feed.application.SupplierFeedImporter;
import com.shopcentral.catalog.feed.domain.FeedReport;
import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import com.shopcentral.catalog.FeedProperties;
import jakarta.annotation.PostConstruct;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.stereotype.Component;

/**
 * Reads one feed file, {@code {"supplier": "...", "items": [...]}}, and hands it to the importer. The file named
 * by {@code shopcentral.feed.file} is imported once at start-up.
 */
@Component
public final class SupplierFeedFile {

    /** The file's content. */
    public record Feed(String supplier, List<SupplierFeedItem> items) {
    }

    private final JsonMapper json;
    private final SupplierFeedImporter importer;
    private final FeedProperties properties;

    public SupplierFeedFile(JsonMapper json, SupplierFeedImporter importer, FeedProperties properties) {
        this.json = json;
        this.importer = importer;
        this.properties = properties;
    }

    /**
     * Runs when this bean has its dependencies. The importer, and the product repository behind it, are
     * dependencies of this bean, so their own {@code @PostConstruct} methods have already run: the seed is loaded.
     */
    @PostConstruct
    void importConfiguredFile() {
        if (!properties.file().isBlank()) {
            importFile(Path.of(properties.file()));
        }
    }

    public FeedReport importFile(Path file) {
        Feed feed = json.readValue(file.toFile(), Feed.class);
        return importer.importFeed(feed.supplier(), feed.items());
    }
}
