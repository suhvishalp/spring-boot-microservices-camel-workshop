package com.shopcentral.catalog.product.api;

import java.util.List;

import com.shopcentral.catalog.product.application.ProductService;
import com.shopcentral.catalog.product.domain.Category;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    private final ProductService products;

    public CategoryController(ProductService products) {
        this.products = products;
    }

    @GetMapping
    public List<Category> list() {
        return products.categories();
    }
}
