package com.shopcentral.catalog.product.application;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.shopcentral.catalog.product.domain.Category;
import com.shopcentral.catalog.product.domain.CategoryRepository;
import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductDetails;
import com.shopcentral.catalog.product.domain.ProductQuery;
import com.shopcentral.catalog.product.domain.ProductRepository;
import com.shopcentral.catalog.product.domain.ProductStatus;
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

    // TODO(lab-2.2): answer one page instead of every product. The signature becomes
    //                PageResult<Product> list(String categoryKey, ProductStatus status, int page, int size),
    //                and the ProductQuery carries all four to the repository.
    /** Every product, or the products of one category and the categories below it. */
    public List<Product> list(String categoryKey) {
        Set<String> keys = categoryKey == null ? Set.of() : withDescendants(categoryKey);
        return products.find(new ProductQuery(keys, null, 0, Integer.MAX_VALUE)).items();
    }

    public Product get(String key) {
        return products.findByKey(key).orElseThrow(() -> new NotFoundException("Product", key));
    }

    /** The product that sells this SKU. */
    public Product bySku(String sku) {
        return products.findBySku(sku).orElseThrow(() -> new NotFoundException("SKU", sku));
    }

    // TODO(lab-3.1): create(String key, ProductDetails details): a new product without variants. A key that is
    //                taken is a ConflictException; a category that does not exist is refused by requireCategory.

    // TODO(lab-3.1): replace(String key, ProductDetails details): the details of an existing product replaced
    //                (Product.withDetails), its variants kept. A product that does not exist is not created.

    // TODO(lab-3.1): delete(String key): a product that does not exist is a NotFoundException, like get(key).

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
