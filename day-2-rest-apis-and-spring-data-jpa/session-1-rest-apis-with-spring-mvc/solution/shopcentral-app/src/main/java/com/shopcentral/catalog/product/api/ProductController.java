package com.shopcentral.catalog.product.api;

import java.net.URI;

import com.shopcentral.catalog.product.application.ProductService;
import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductStatus;
import com.shopcentral.shared.domain.PageResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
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

    /** GET on the collection: safe, and always a page. */
    @GetMapping
    public PageResult<ProductResponse> list(@RequestParam(required = false) String category,
                                            @RequestParam(required = false) ProductStatus status,
                                            @RequestParam(defaultValue = "0") @Min(0) int page,
                                            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return products.list(category, status, page, size).map(ProductResponse::from);
    }

    @GetMapping("/{key}")
    public ProductResponse get(@PathVariable String key) {
        return ProductResponse.from(products.get(key));
    }

    /** POST on the collection creates: 201, and {@code Location} says where the new product is. */
    @PostMapping
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody CreateProductRequest request) {
        Product created = products.create(request.key(), request.details());
        return ResponseEntity.created(URI.create("/api/products/" + created.key()))
                .body(ProductResponse.from(created));
    }

    /** PUT replaces what is at this URI. Sending it twice leaves the same product: idempotent. */
    @PutMapping("/{key}")
    public ProductResponse replace(@PathVariable String key, @Valid @RequestBody ReplaceProductRequest request) {
        return ProductResponse.from(products.replace(key, request.details()));
    }

    /** DELETE answers 204 without a body; the second DELETE finds nothing and answers 404. */
    @DeleteMapping("/{key}")
    public ResponseEntity<Void> delete(@PathVariable String key) {
        products.delete(key);
        return ResponseEntity.noContent().build();
    }
}
