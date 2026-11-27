package com.shopcentral.shared.http;

import java.util.List;

import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * Opens the port when the container has finished creating every singleton, and closes it first when the container
 * shuts down.
 */
// TODO(lab-5.3): make this class a @Component that implements SmartLifecycle
public class HttpApiLifecycle {

    private final HttpApi api;
    private final List<Routes> routes;

    public HttpApiLifecycle(HttpApi api, List<Routes> routes) {
        this.api = api;
        this.routes = routes;
    }

    // TODO(lab-5.3): start() registers every group of routes and starts the api; stop() stops it;
    //                isRunning() asks the api
}
