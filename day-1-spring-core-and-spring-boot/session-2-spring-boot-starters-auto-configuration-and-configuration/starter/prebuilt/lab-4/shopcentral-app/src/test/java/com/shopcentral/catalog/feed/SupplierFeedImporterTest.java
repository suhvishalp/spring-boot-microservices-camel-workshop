package com.shopcentral.catalog.feed;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import com.shopcentral.catalog.feed.application.SupplierFeedImporter;
import com.shopcentral.catalog.feed.domain.FeedReport;
import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import com.shopcentral.catalog.feed.infrastructure.SupplierFeedFile;
import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductStatus;
import com.shopcentral.catalog.product.infrastructure.InMemoryCategoryRepository;
import com.shopcentral.catalog.product.infrastructure.InMemoryProductRepository;
import com.shopcentral.catalog.FeedProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The supplier-feed seam: one method that every way of delivering a feed ends in. */
class SupplierFeedImporterTest {

    final JsonMapper json = JsonMapper.builder().build();
    final InMemoryProductRepository products = new InMemoryProductRepository(json);
    final SupplierFeedImporter importer = new SupplierFeedImporter(products, new InMemoryCategoryRepository(json));

    @BeforeEach
    void loadTheSeed() {
        products.load();
    }

    @Test
    void anUnknownProductIsCreatedAsADraft() {
        FeedReport report = importer.importFeed("northfield", List.of(
                new SupplierFeedItem("wool-jumper", "Wool Jumper", "Northfield", "men", "JUMPER-M", "Size M")));

        assertThat(report.created()).isEqualTo(1);
        Product jumper = products.findByKey("wool-jumper").orElseThrow();
        assertThat(jumper.status()).isEqualTo(ProductStatus.DRAFT);
        assertThat(jumper.variants()).hasSize(1);
    }

    @Test
    void aNewSkuOfAKnownProductAddsAVariantAndAKnownSkuIsLeftAlone() {
        FeedReport report = importer.importFeed("northfield", List.of(
                new SupplierFeedItem("linen-shirt", "Linen Shirt", "Northfield", "men", "SHIRT-XL", "Size XL"),
                new SupplierFeedItem("linen-shirt", "Linen Shirt", "Northfield", "men", "SHIRT-M", "Size M")));

        assertThat(report.updated()).isEqualTo(1);
        assertThat(report.unchanged()).isEqualTo(1);
        assertThat(products.findByKey("linen-shirt").orElseThrow().variants()).hasSize(3);
    }

    @Test
    void anItemThatCannotBeUsedIsRejectedAndTheRestGoesOn() {
        FeedReport report = importer.importFeed("northfield", List.of(
                new SupplierFeedItem("garden-chair", "Garden Chair", "Northfield", "garden", "CHAIR-1", "Oak"),
                new SupplierFeedItem("wool-jumper", "Wool Jumper", "Northfield", "men", "KURTA-M", "Size M"),
                new SupplierFeedItem("wool-jumper", "Wool Jumper", "Northfield", "men", "", "Size M"),
                new SupplierFeedItem("wool-jumper", "Wool Jumper", "Northfield", "men", "JUMPER-M", "Size M")));

        assertThat(report.received()).isEqualTo(4);
        assertThat(report.created()).isEqualTo(1);
        assertThat(report.rejected()).containsExactly(
                "Item 1: category 'garden' does not exist",
                "Item 2: SKU KURTA-M already belongs to product 'cotton-kurta'",
                "Item 3: productKey, name, sku and variantName are required");
    }

    @Test
    void aFeedFileEndsInTheSameMethod() {
        FeedReport report = new SupplierFeedFile(json, importer, new FeedProperties("")).importFile(Path.of("../feeds/northfield.json"));

        assertThat(report).isEqualTo(new FeedReport("northfield", 5, 1, 2, 1,
                List.of("Item 5: category 'garden' does not exist")));
    }
}
