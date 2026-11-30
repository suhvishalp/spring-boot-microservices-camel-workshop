package com.shopcentral.gateway.routes;

import static org.springframework.cloud.gateway.server.mvc.filter.AfterFilterFunctions.addResponseHeader;
import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.removeRequestHeader;
import static org.springframework.cloud.gateway.server.mvc.filter.CircuitBreakerFilterFunctions.circuitBreaker;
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
 * D6-S1 Lab 4 · The same routes in Java. Active with the profile {@code java-routes}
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
        return catalogCanary(secondCatalogPort)
                .and(catalogSearch())
                .and(supplierFeed())
                .and(route("catalog")
                        .route(path("/api/stores/**", "/api/categories/**", "/api/products/**", "/api/variants/**"),
                                http())
                        .filter(lb("catalog-service"))
                        .build())
                .and(route("pricing")
                        .route(path("/api/pricing/**"), http())
                        .filter(lb("pricing-service"))
                        .build())
                .and(stock())
                .and(route("inventory")
                        .route(path("/api/inventory/**"), http())
                        .filter(lb("inventory-service"))
                        .build())
                .and(route("notification")
                        .route(path("/api/notifications/**").and(method(HttpMethod.GET)), http())
                        .filter(lb("notification-service"))
                        .build())
                .and(route("order")
                        .route(path("/api/orders/**", "/api/order-events/**", "/api/order-attempts/**",
                                "/api/carts/**", "/api/diagnostics/**"), http())
                        .before(removeRequestHeader("X-Fail-At-Step"))
                        .filter(lb("order-service"))
                        .build());
    }

    /** A predicate on a header; an address in the place of a service name. */
    private static RouterFunction<ServerResponse> catalogCanary(int port) {
        return route("catalog-canary")
                .route(path("/api/products/**").and(header("X-Canary", "true")), http())
                .before(uri("http://localhost:" + port))
                .after(addResponseHeader("X-Gateway-Route", "catalog-canary"))
                .build();
    }

    /** A predicate on the method and on a query parameter. */
    private static RouterFunction<ServerResponse> catalogSearch() {
        return route("catalog-search")
                .route(path("/api/products").and(method(HttpMethod.GET)).and(query("q")), http())
                .filter(lb("catalog-service"))
                .after(addResponseHeader("X-Gateway-Route", "catalog-search"))
                .build();
    }

    private static RouterFunction<ServerResponse> supplierFeed() {
        return route("supplier-feed")
                .route(path("/api/supplier-feeds/**").and(method(HttpMethod.POST)), http())
                .filter(lb("catalog-service"))
                .build();
    }

    /**
     * A filter that rewrites the path: /api/stock/{sku} outside, /api/inventory/stock/{sku} inside. And, from
     * D6-S2 Lab 3, a circuit breaker with a fallback around the whole route.
     */
    private static RouterFunction<ServerResponse> stock() {
        return route("stock")
                .route(path("/api/stock/{sku}").and(method(HttpMethod.GET)), http())
                .filter(circuitBreaker(breaker -> breaker.setId("stock")
                        .setFallbackUri("forward:/fallback/stock")
                        .setStatusCodes("500", "502", "503", "504")))
                .before(rewritePath("/api/stock/(?<sku>.*)", "/api/inventory/stock/${sku}"))
                .filter(lb("inventory-service"))
                .after(addResponseHeader("X-Gateway-Route", "stock"))
                .build();
    }
}
