package com.shopcentral.gateway.fallback;

import com.shopcentral.gateway.testing.GatewayTest;

/**
 * D6-S2 Lab 3 · A circuit breaker and fallback at the gateway. The filter {@code CircuitBreaker} on the route
 * {@code stock} in {@code application.yml}, its settings under {@code resilience4j.circuitbreaker.instances.stock}
 * in the configuration repository, and {@code StockFallbackController}. The tests are those of
 * {@link StockFallbackContract}.
 */
@GatewayTest
class StockFallbackTest extends StockFallbackContract {
}
