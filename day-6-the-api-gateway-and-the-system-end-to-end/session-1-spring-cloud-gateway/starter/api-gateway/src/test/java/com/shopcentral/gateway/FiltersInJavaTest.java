package com.shopcentral.gateway;

import com.shopcentral.gateway.testing.GatewayTest;
import org.junit.jupiter.api.Disabled;
import org.springframework.test.context.ActiveProfiles;

/** Lab 4 · The filters of the routes in Java ({@code before}, {@code after}, {@code filter}) do the same. */
@Disabled("enable in Lab 4")
@GatewayTest
@ActiveProfiles("java-routes")
class FiltersInJavaTest extends FiltersContract {
}
