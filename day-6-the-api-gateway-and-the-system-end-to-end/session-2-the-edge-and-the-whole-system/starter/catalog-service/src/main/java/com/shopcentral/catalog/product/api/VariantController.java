package com.shopcentral.catalog.product.api;

import com.shopcentral.catalog.product.application.ProductService;
import com.shopcentral.catalog.product.domain.Product;
import com.shopcentral.catalog.product.domain.ProductStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A SKU is unique in the whole catalogue, so a variant can be asked for without knowing its product:
 * {@code GET /api/variants/{sku}}. This is the question order-service asks. Inside one application it called
 * {@code ProductService.bySku}; between two services the same question needs a route.
 */
@RestController
@RequestMapping("/api/variants")
public class VariantController {

    /** A variant with the little of its product an order line needs. */
    public record SkuResponse(String sku, String name, String productKey, String productName,
                              ProductStatus status) {
    }

    private final ProductService products;

    public VariantController(ProductService products) {
        this.products = products;
    }

    @GetMapping("/{sku}")
    public SkuResponse get(@PathVariable String sku) {
        Product product = products.bySku(sku);
        return new SkuResponse(sku, product.variant(sku).orElseThrow().name(), product.key(), product.name(),
                product.status());
    }
}
