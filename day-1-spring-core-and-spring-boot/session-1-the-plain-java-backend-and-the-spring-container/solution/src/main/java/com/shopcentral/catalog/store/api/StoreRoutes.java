package com.shopcentral.catalog.store.api;

import com.shopcentral.catalog.store.application.StoreService;
import com.shopcentral.shared.http.HttpApi;
import com.shopcentral.shared.http.Response;
import com.shopcentral.shared.http.Routes;
import org.springframework.stereotype.Component;

@Component
public final class StoreRoutes implements Routes {

    private final StoreService stores;

    public StoreRoutes(StoreService stores) {
        this.stores = stores;
    }

    @Override
    public void register(HttpApi api) {
        api.get("/api/stores", request -> Response.ok(stores.list()));
        api.get("/api/stores/{key}", request -> Response.ok(stores.get(request.pathParam("key"))));
    }
}
