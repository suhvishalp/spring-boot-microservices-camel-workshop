package com.shopcentral.testing;

import org.testcontainers.containers.GenericContainer;

/**
 * The tests' own Redis: the image of {@code compose.yaml}, one container per test run of a module, started the
 * first time it is asked for.
 */
public final class Redis {

    private static GenericContainer<?> container;

    private Redis() {
    }

    /** The running container. Asked again, the same one. */
    public static synchronized GenericContainer<?> container() {
        if (container == null) {
            container = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);
            container.start();
        }
        return container;
    }

    public static int port() {
        return container().getMappedPort(6379);
    }
}
