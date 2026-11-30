package com.shopcentral.catalog.feed.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.shopcentral.catalog.feed.domain.FeedReport;
import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import com.shopcentral.catalog.product.domain.CategoryRepository;
import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.product.domain.ProductStatus;
import com.shopcentral.catalog.product.domain.Variant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Brings a supplier's feed into the catalogue. This is the one way in for feeds, whoever delivers them: a file at
 * start-up today, an integration route later.
 *
 * <p>A SKU of an unknown product creates the product as a draft; a new SKU of a known product adds a variant; a
 * known SKU with another name renames the variant. An item that cannot be used is rejected and the rest goes on.
 */
@Service
public final class SupplierFeedImporter {

    private static final Logger log = LoggerFactory.getLogger(SupplierFeedImporter.class);

    private final ProductRepository products;
    private final CategoryRepository categories;

    public SupplierFeedImporter(ProductRepository products, CategoryRepository categories) {
        this.products = products;
        this.categories = categories;
    }

    public FeedReport importFeed(String supplier, List<SupplierFeedItem> items) {
        int created = 0;
        int updated = 0;
        int unchanged = 0;
        List<String> rejected = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            SupplierFeedItem item = items.get(i);
            Optional<String> problem = problemWith(item);
            if (problem.isPresent()) {
                rejected.add("Item " + (i + 1) + ": " + problem.get());
                continue;
            }
            Variant variant = new Variant(item.sku(), item.variantName());
            Optional<Product> existing = products.findByKey(item.productKey());
            if (existing.isEmpty()) {
                products.save(new Product(item.productKey(), item.name(), null, item.brand(), item.categoryKey(),
                        ProductStatus.DRAFT, List.of(variant)));
                created++;
            } else if (existing.get().variant(item.sku()).filter(variant::equals).isPresent()) {
                unchanged++;
            } else {
                products.save(existing.get().withVariant(variant));
                updated++;
            }
        }
        FeedReport report = new FeedReport(supplier, items.size(), created, updated, unchanged, rejected);
        log.info("Supplier feed from {}: {} received, {} created, {} updated, {} unchanged, {} rejected",
                supplier, report.received(), created, updated, unchanged, rejected.size());
        return report;
    }

    private Optional<String> problemWith(SupplierFeedItem item) {
        if (isBlank(item.productKey()) || isBlank(item.sku()) || isBlank(item.name())
                || isBlank(item.variantName())) {
            return Optional.of("productKey, name, sku and variantName are required");
        }
        if (isBlank(item.categoryKey()) || categories.findByKey(item.categoryKey()).isEmpty()) {
            return Optional.of("category '" + item.categoryKey() + "' does not exist");
        }
        Optional<Product> owner = products.findBySku(item.sku());
        if (owner.isPresent() && !owner.get().key().equals(item.productKey())) {
            return Optional.of("SKU " + item.sku() + " already belongs to product '" + owner.get().key() + "'");
        }
        return Optional.empty();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
