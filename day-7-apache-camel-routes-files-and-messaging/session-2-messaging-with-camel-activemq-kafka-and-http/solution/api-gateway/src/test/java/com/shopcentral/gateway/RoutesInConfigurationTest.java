package com.shopcentral.gateway;

import com.shopcentral.gateway.testing.GatewayTest;

/**
 * D6-S1 Lab 1 · Routes, declared in configuration: predicates on path, method, header and query, and
 * {@code lb://} URIs. The routes are the list under {@code spring.cloud.gateway.server.webmvc.routes} in
 * {@code application.yml}; the tests are those of {@link RoutesContract}.
 */
@GatewayTest
class RoutesInConfigurationTest extends RoutesContract {
}
