package com.shopcentral.shared.http;

/** A group of routes that registers itself with the HTTP layer. Every {@code api} package has one. */
public interface Routes {

    void register(HttpApi api);
}
