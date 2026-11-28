package com.shopcentral.gateway;

import com.shopcentral.gateway.testing.GatewayTest;

/**
 * D6-S1 Lab 2 · Filters: path rewriting, headers and request ids. {@code RewritePath},
 * {@code AddResponseHeader} and {@code RemoveRequestHeader} are filters of single routes in
 * {@code application.yml}; the request id is {@code filter/RequestIdRelay}, a filter of every route. The tests
 * are those of {@link FiltersContract}.
 */
@GatewayTest
class FiltersTest extends FiltersContract {
}
