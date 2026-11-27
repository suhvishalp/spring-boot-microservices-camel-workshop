package com.shopcentral.catalog.product.api;

import java.util.List;

import com.shopcentral.catalog.product.application.ProductService;
import com.shopcentral.catalog.product.domain.Product;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The product resource. {@code /api/products} is the collection, {@code /api/products/{key}} one product.
 * The design decisions are in {@code docs/api-design.md}.
 */
@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductService products;

    public ProductController(ProductService products) {
        this.products = products;
    }

    // TODO(lab-2.3): GET on the collection answers a page, never everything: return PageResult<ProductResponse>,
    //                and take status, page (default 0) and size (default 20) as query parameters.
    // TODO(lab-4.2): constrain the two numbers: page is 0 or more, size is between 1 and 100.
    /** Every product, or with {@code ?category=} the products of that category and the categories below it. */
    @GetMapping
    public List<Product> list(@RequestParam(required = false) String category) {
        return products.list(category);
    }

    // TODO(lab-2.3): answer a ProductResponse, so that the JSON no longer follows the domain object.
    @GetMapping("/{key}")
    public Product get(@PathVariable String key) {
        return products.get(key);
    }

    // TODO(lab-3.2): POST on the collection creates: 201, a Location header, the new product as the body.
    // TODO(lab-4.2): validate the body.

    // TODO(lab-3.3): PUT on /{key} replaces the product's details: 200 and the product.
    // TODO(lab-4.2): validate the body.

    // TODO(lab-3.4): DELETE on /{key}: 204 without a body.
}
