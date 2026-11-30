package com.shopcentral.gateway.fallback;

import com.shopcentral.gateway.testing.GatewayTest;
import org.springframework.test.context.ActiveProfiles;

/** D6-S2 Lab 3 · The same breaker and fallback on the route in Java: {@code .filter(circuitBreaker(...))}. */
@GatewayTest
@ActiveProfiles("java-routes")
class StockFallbackInJavaTest extends StockFallbackContract {
}
