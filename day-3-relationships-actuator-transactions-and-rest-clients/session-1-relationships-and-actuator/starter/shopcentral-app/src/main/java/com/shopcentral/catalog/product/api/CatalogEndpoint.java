package com.shopcentral.catalog.product.api;

import com.shopcentral.catalog.product.application.ProductService;

/**
 * An Actuator endpoint of our own: {@code /actuator/catalog}, for the people who run the application, beside
 * {@code health} and {@code metrics}. It is not part of the shop's API: it lives under the management path, is
 * exposed (or not) with {@code management.endpoints.web.exposure.include}, and can move to another port with
 * {@code management.server.port}.
 */
// TODO(lab-4.3): make this class a bean and an Actuator endpoint with the id "catalog"
public class CatalogEndpoint {

    private final ProductService products;

    public CatalogEndpoint(ProductService products) {
        this.products = products;
    }

    // TODO(lab-4.4): a read operation, GET /actuator/catalog: how big the catalogue is

    // TODO(lab-4.5): a read operation with a selector, GET /actuator/catalog/{status}
}
