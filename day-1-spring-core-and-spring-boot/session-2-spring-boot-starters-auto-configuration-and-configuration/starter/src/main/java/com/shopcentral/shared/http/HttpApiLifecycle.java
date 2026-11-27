package com.shopcentral.shared.http;

import java.util.List;

import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * Opens the port when the container has finished creating every singleton, and closes it first when the container
 * shuts down. A {@code @PostConstruct} on {@link HttpApi} would open the port while other beans are still being
 * created: a request could arrive at a half-built application.
 */
@Component
public class HttpApiLifecycle implements SmartLifecycle {

    private final HttpApi api;
    private final List<Routes> routes;

    public HttpApiLifecycle(HttpApi api, List<Routes> routes) {
        this.api = api;
        this.routes = routes;
    }

    @Override
    public void start() {
        routes.forEach(group -> group.register(api));
        api.start();
    }

    @Override
    public void stop() {
        api.stop();
    }

    @Override
    public boolean isRunning() {
        return api.isRunning();
    }
}
