package com.shopcentral.catalog.store.api;

import com.shopcentral.catalog.store.application.StoreService;

/**
 * The stores over HTTP, with Spring MVC. It replaces {@code StoreRoutes}:
 *
 * <pre>
 * api.get("/api/stores", request -> Response.ok(stores.list()));
 * api.get("/api/stores/{key}", request -> Response.ok(stores.get(request.pathParam("key"))));
 * </pre>
 */
// TODO(lab-4.6): make this a @RestController for "/api/stores" with two @GetMapping methods:
//  list() answers every store, get(key) answers one, the key taken from the path with @PathVariable.
public class StoreController {

    private final StoreService stores;

    public StoreController(StoreService stores) {
        this.stores = stores;
    }
}
