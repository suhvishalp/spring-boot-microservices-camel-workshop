package com.shopcentral.catalog.product.api;

import java.util.Map;
import java.util.TreeMap;

import com.shopcentral.catalog.product.application.ProductService;
import com.shopcentral.catalog.product.domain.ProductStatus;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.annotation.Selector;
import org.springframework.stereotype.Component;

/**
 * An Actuator endpoint of our own: {@code /actuator/catalog}, for the people who run the application, beside
 * {@code health} and {@code metrics}. It is not part of the shop's API: it lives under the management path, is
 * exposed (or not) with {@code management.endpoints.web.exposure.include}, and can move to another port with
 * {@code management.server.port}.
 *
 * <p>{@code @Endpoint} is technology-neutral: the same class is served over HTTP and JMX. A
 * {@code @ReadOperation} is a GET, a {@code @WriteOperation} a POST, a {@code @DeleteOperation} a DELETE.
 */
@Component
@Endpoint(id = "catalog")
public class CatalogEndpoint {

    private final ProductService products;

    public CatalogEndpoint(ProductService products) {
        this.products = products;
    }

    /** {@code GET /actuator/catalog}: how big the catalogue is. */
    @ReadOperation
    public Map<String, Object> summary() {
        Map<String, Object> summary = new TreeMap<>();
        summary.put("categories", products.categories().size());
        summary.put("productsByStatus", products.countByStatus());
        summary.put("products", products.countByStatus().values().stream().mapToLong(Long::longValue).sum());
        return summary;
    }

    /** {@code GET /actuator/catalog/PUBLISHED}: a {@code @Selector} parameter is a path segment. */
    @ReadOperation
    public Map<String, Object> byStatus(@Selector ProductStatus status) {
        return Map.of("status", status, "products", products.countByStatus().getOrDefault(status, 0L));
    }
}
