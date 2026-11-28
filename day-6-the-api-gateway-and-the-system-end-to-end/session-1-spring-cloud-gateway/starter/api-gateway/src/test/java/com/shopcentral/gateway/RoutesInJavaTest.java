package com.shopcentral.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.shopcentral.gateway.routes.JavaRoutes;
import com.shopcentral.gateway.testing.GatewayTest;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

/**
 * Lab 4 · The same routes in Java. A second gateway, started with the profile {@code java-routes}: the
 * routes of {@code application.yml} are left out and {@link JavaRoutes} declares them. The tests are again
 * those of {@link RoutesContract}, and so are the filter tests ({@code FiltersInJavaTest}).
 */
@Disabled("enable in Lab 4")
@GatewayTest
@ActiveProfiles("java-routes")
class RoutesInJavaTest extends RoutesContract {

    @Autowired
    ApplicationContext context;
    @Autowired
    Environment environment;

    @Test
    void withTheProfileTheRoutesComeFromJavaAndNotFromTheConfiguration() {
        assertThat(context.getBeansOfType(JavaRoutes.class)).hasSize(1);
        assertThat(environment.getProperty("spring.cloud.gateway.server.webmvc.routes[0].id")).isNull();
    }
}
