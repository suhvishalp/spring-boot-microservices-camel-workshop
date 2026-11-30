package com.shopcentral.gateway;

import com.shopcentral.gateway.testing.GatewayTest;
import org.springframework.test.context.ActiveProfiles;

/** D6-S1 Lab 4 · The filters of the routes in Java ({@code before}, {@code after}, {@code filter}) do the same. */
@GatewayTest
@ActiveProfiles("java-routes")
class FiltersInJavaTest extends FiltersContract {
}
