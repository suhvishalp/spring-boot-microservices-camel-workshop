package com.shopcentral.catalog.product.application;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.shopcentral.catalog.product.domain.Category;
import com.shopcentral.catalog.product.domain.CategoryRepository;
import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductDetails;
import com.shopcentral.catalog.product.domain.ProductQuery;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.product.domain.ProductStatus;
import com.shopcentral.catalog.product.domain.ProductSummary;
import com.shopcentral.catalog.product.domain.Variant;
import com.shopcentral.shared.domain.ConflictException;
import com.shopcentral.shared.domain.InvalidRequestException;
import com.shopcentral.shared.domain.NotFoundException;
import com.shopcentral.shared.domain.PageResult;
import org.springframework.stereotype.Service;

/** The catalogue's use cases, and the only way another module reads products. */
@Service
public class ProductService {

    private final ProductRepository products;
    private final CategoryRepository categories;

    public ProductService(ProductRepository products, CategoryRepository categories) {
        this.products = products;
        this.categories = categories;
    }

    public List<Category> categories() {
        return categories.findAll();
    }

    /**
     * One page of products.
     *
     * @param categoryKey only this category and the categories below it; {@code null} for all
     * @param status      only this status; {@code null} for all
     * @param text        only products with this text in their name; {@code null} for all
     */
    public PageResult<Product> list(String categoryKey, ProductStatus status, String text, int page, int size) {
        Set<String> keys = categoryKey == null ? Set.of() : withDescendants(categoryKey);
        return products.find(new ProductQuery(keys, status, text, page, size));
    }

    public List<ProductSummary> summaries(ProductStatus status) {
        return products.findSummaries(status);
    }

    /** How many products there are in each status; a status without products is 0. */
    public Map<ProductStatus, Long> countByStatus() {
        Map<ProductStatus, Long> counts = new EnumMap<>(ProductStatus.class);
        for (ProductStatus status : ProductStatus.values()) {
            counts.put(status, products.countByStatus(status));
        }
        return counts;
    }

    public Product get(String key) {
        return products.findByKey(key).orElseThrow(() -> new NotFoundException("Product", key));
    }

    /** The product that sells this SKU. */
    public Product bySku(String sku) {
        return products.findBySku(sku).orElseThrow(() -> new NotFoundException("SKU", sku));
    }

    /** A new product without variants. The key is the caller's choice and must be free. */
    public Product create(String key, ProductDetails details) {
        if (products.existsByKey(key)) {
            throw new ConflictException("A product with the key '" + key + "' already exists");
        }
        requireCategory(details.categoryKey());
        Product product = new Product(key, details.name(), details.description(), details.brand(),
                details.categoryKey(), details.status(), List.of());
        products.save(product);
        return product;
    }

    /** Replaces the details of an existing product; its variants stay. */
    public Product replace(String key, ProductDetails details) {
        Product existing = get(key);
        requireCategory(details.categoryKey());
        Product replaced = existing.withDetails(details);
        products.save(replaced);
        return replaced;
    }

    public void delete(String key) {
        get(key);
        products.deleteByKey(key);
    }

    /** Adds a variant to a product. A SKU belongs to one variant in the whole catalogue. */
    public Product addVariant(String productKey, Variant variant) {
        Product product = get(productKey);
        if (products.existsBySku(variant.sku())) {
            throw new ConflictException("A variant with the SKU '" + variant.sku() + "' already exists");
        }
        Product changed = product.withVariant(variant);
        products.save(changed);
        return changed;
    }

    /** Removes one variant; the product stays. */
    public void removeVariant(String productKey, String sku) {
        Product product = get(productKey);
        if (product.variant(sku).isEmpty()) {
            throw new NotFoundException("Variant", sku);
        }
        products.save(product.withoutVariant(sku));
    }

    /**
     * Lists the product in exactly these categories. Its main category has to be one of them: that one is
     * changed by replacing the product.
     */
    public Product categorise(String productKey, Set<String> categoryKeys) {
        Product product = get(productKey);
        categoryKeys.forEach(this::requireCategory);
        if (!categoryKeys.contains(product.categoryKey())) {
            throw new InvalidRequestException("The main category '" + product.categoryKey()
                    + "' must be one of the categories");
        }
        Product changed = product.withCategories(categoryKeys);
        products.save(changed);
        return changed;
    }

    private void requireCategory(String categoryKey) {
        if (categories.findByKey(categoryKey).isEmpty()) {
            throw new InvalidRequestException("Category '" + categoryKey + "' does not exist");
        }
    }

    private Set<String> withDescendants(String categoryKey) {
        categories.findByKey(categoryKey).orElseThrow(() -> new NotFoundException("Category", categoryKey));
        Set<String> keys = new HashSet<>(Set.of(categoryKey));
        boolean grew = true;
        while (grew) {
            grew = false;
            for (Category category : categories.findAll()) {
                if (category.parentKey() != null && keys.contains(category.parentKey())) {
                    grew |= keys.add(category.key());
                }
            }
        }
        return keys;
    }
}
