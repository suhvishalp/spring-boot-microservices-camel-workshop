package com.shopcentral.gateway.routes;

import static org.springframework.cloud.gateway.server.mvc.filter.AfterFilterFunctions.addResponseHeader;
import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.removeRequestHeader;
import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.rewritePath;
import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.uri;
import static org.springframework.cloud.gateway.server.mvc.filter.LoadBalancerFilterFunctions.lb;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;
import static org.springframework.cloud.gateway.server.mvc.predicate.GatewayRequestPredicates.header;
import static org.springframework.cloud.gateway.server.mvc.predicate.GatewayRequestPredicates.method;
import static org.springframework.cloud.gateway.server.mvc.predicate.GatewayRequestPredicates.path;
import static org.springframework.cloud.gateway.server.mvc.predicate.GatewayRequestPredicates.query;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Lab 4 · The same routes in Java. Active with the profile {@code java-routes}
 * ({@code RUN_ARGS=--spring.profiles.active=java-routes}); the routes of {@code application.yml} are then left
 * out. Read the two side by side: every line of the configuration has its line here.
 *
 * <pre>
 * configuration                                Java
 * - id: pricing                                route("pricing")
 *   uri: lb://pricing-service                    .filter(lb("pricing-service"))
 *   predicates:
 *     - Path=/api/pricing/**                     .route(path("/api/pricing/**"), http())
 *   filters:
 *     - RewritePath=…, AddResponseHeader=…       .before(rewritePath(…))  .after(addResponseHeader(…))
 * </pre>
 *
 * A route in the WebMVC gateway <em>is</em> a Spring MVC {@code RouterFunction}: a predicate, and a handler,
 * here {@code http()}, which forwards. That is why a route can be written with the same API as any functional
 * endpoint, and why the predicates combine with {@code and}, {@code or} and {@code negate}.
 *
 * <p><strong>When to prefer which.</strong> Configuration: the route table is data, readable by people who do
 * not read Java, and can differ per environment without a build. Java: when a route needs logic that a list of
 * names and arguments cannot express (a predicate computed from several things, a filter with a loop or a
 * dependency on another bean), and when the compiler should check it. Many systems keep the table in
 * configuration and write only their own filters in Java, as this one does.
 */
@Configuration(proxyBeanMethods = false)
@Profile("java-routes")
public class JavaRoutes {

    /** One bean with all routes. Order matters as in the configuration: the first that matches takes the request. */
    @Bean
    RouterFunction<ServerResponse> shopRoutes(@Value("${CATALOG2_PORT:8091}") int secondCatalogPort) {
        // TODO(lab-4.4): the order of application.yml: catalogCanary(secondCatalogPort) and catalogSearch() in
        //  front of supplierFeed(), and stock() in front of the route inventory.
        return supplierFeed()
                .and(route("catalog")
                        .route(path("/api/stores/**", "/api/categories/**", "/api/products/**", "/api/variants/**"),
                                http())
                        .filter(lb("catalog-service"))
                        .build())
                .and(route("pricing")
                        .route(path("/api/pricing/**"), http())
                        .filter(lb("pricing-service"))
                        .build())
                .and(route("inventory")
                        .route(path("/api/inventory/**"), http())
                        .filter(lb("inventory-service"))
                        .build())
                .and(route("order")
                        .route(path("/api/orders/**", "/api/order-events/**", "/api/order-attempts/**",
                                "/api/carts/**", "/api/diagnostics/**"), http())
                        // TODO(lab-4.5): the filter of this route: X-Fail-At-Step is taken off, before.
                        .filter(lb("order-service"))
                        .build());
    }

    // TODO(lab-4.1): catalogSearch(): a path, the method GET and the query parameter q, combined with and();
    //  lb("catalog-service"); after: the response header X-Gateway-Route.

    // TODO(lab-4.2): catalogCanary(int port): a path and the header X-Canary: true; no lb(), but
    //  before(uri("http://localhost:" + port)); after: the response header.

    /** Two predicates, combined: a path and a method. */
    private static RouterFunction<ServerResponse> supplierFeed() {
        return route("supplier-feed")
                .route(path("/api/supplier-feeds/**").and(method(HttpMethod.POST)), http())
                .filter(lb("catalog-service"))
                .build();
    }

    // TODO(lab-4.3): stock(): GET /api/stock/{sku}; before: rewritePath to /api/inventory/stock/${sku} (a plain
    //  ${sku} here: this is Java, not YAML); lb("inventory-service"); after: the response header.
}
