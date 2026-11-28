package com.shopcentral.gateway;

import com.shopcentral.gateway.testing.GatewayTest;
import org.junit.jupiter.api.Disabled;

/**
 * Lab 2 · Filters: path rewriting, headers and request ids. {@code RewritePath},
 * {@code AddResponseHeader} and {@code RemoveRequestHeader} are filters of single routes in
 * {@code application.yml}; the request id is {@code filter/RequestIdRelay}, a filter of every route. The tests
 * are those of {@link FiltersContract}.
 */
@Disabled("enable in Lab 2")
@GatewayTest
class FiltersTest extends FiltersContract {
}
