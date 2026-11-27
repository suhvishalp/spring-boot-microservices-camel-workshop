package com.shopcentral.catalog.product.api;

import com.shopcentral.catalog.product.application.ProductService;
import com.shopcentral.shared.http.HttpApi;
import com.shopcentral.shared.http.Response;
import com.shopcentral.shared.http.Routes;
import org.springframework.stereotype.Component;

@Component
public final class ProductRoutes implements Routes {

    private final ProductService products;

    public ProductRoutes(ProductService products) {
        this.products = products;
    }

    @Override
    public void register(HttpApi api) {
        api.get("/api/categories", request -> Response.ok(products.categories()));
        api.get("/api/products",
                request -> Response.ok(products.list(request.queryParam("category").orElse(null))));
        api.get("/api/products/{key}", request -> Response.ok(products.get(request.pathParam("key"))));
    }
}
