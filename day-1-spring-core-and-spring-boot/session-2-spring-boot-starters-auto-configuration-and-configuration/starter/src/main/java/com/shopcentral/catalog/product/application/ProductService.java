package com.shopcentral.catalog.product.application;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.shopcentral.catalog.product.domain.Category;
import com.shopcentral.catalog.product.domain.CategoryRepository;
import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.shared.domain.NotFoundException;
import org.springframework.stereotype.Service;

/** The catalogue's use cases, and the only way another module reads products. */
@Service
public final class ProductService {

    private final ProductRepository products;
    private final CategoryRepository categories;

    public ProductService(ProductRepository products, CategoryRepository categories) {
        this.products = products;
        this.categories = categories;
    }

    public List<Category> categories() {
        return categories.findAll();
    }

    /** Every product, or the products of one category and the categories below it. */
    public List<Product> list(String categoryKey) {
        if (categoryKey == null) {
            return products.findAll();
        }
        Set<String> keys = withDescendants(categoryKey);
        return products.findAll().stream().filter(product -> keys.contains(product.categoryKey())).toList();
    }

    public Product get(String key) {
        return products.findByKey(key).orElseThrow(() -> new NotFoundException("Product", key));
    }

    /** The product that sells this SKU. */
    public Product bySku(String sku) {
        return products.findBySku(sku).orElseThrow(() -> new NotFoundException("SKU", sku));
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
