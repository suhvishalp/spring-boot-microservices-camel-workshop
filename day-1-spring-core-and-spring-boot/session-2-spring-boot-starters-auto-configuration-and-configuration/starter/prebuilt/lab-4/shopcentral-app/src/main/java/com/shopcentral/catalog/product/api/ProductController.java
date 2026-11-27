package com.shopcentral.catalog.product.api;

import java.util.List;

import com.shopcentral.catalog.product.application.ProductService;
import com.shopcentral.catalog.product.domain.Product;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductService products;

    public ProductController(ProductService products) {
        this.products = products;
    }

    /** Every product, or with {@code ?category=} the products of that category and the categories below it. */
    @GetMapping
    public List<Product> list(@RequestParam(required = false) String category) {
        return products.list(category);
    }

    @GetMapping("/{key}")
    public Product get(@PathVariable String key) {
        return products.get(key);
    }
}
