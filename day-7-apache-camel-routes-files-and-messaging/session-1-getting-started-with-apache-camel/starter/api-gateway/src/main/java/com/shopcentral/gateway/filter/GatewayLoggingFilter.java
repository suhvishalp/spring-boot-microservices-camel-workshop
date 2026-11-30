package com.shopcentral.gateway.filter;

import java.io.IOException;
import java.net.URI;

import com.shopcentral.starter.RequestIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.server.mvc.common.MvcUtils;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * D6-S1 Lab 3 · A custom global logging filter. One line for every request the gateway handled:
 *
 * <pre>
 * [checkout-42] gateway.routes : POST /api/orders -> route order -> http://localhost:8083/api/orders -> 201 (187 ms)
 * [5f0c9d0e-…]  gateway.routes : GET /api/nothing -> no route -> 404 (3 ms)
 * [7c1d2e3f-…]  gateway.routes : GET /api/stock/KURTA-M -> answered by the gateway -> 200 (2 ms)     a fallback, a 429, a preflight
 * </pre>
 *
 * It answers the first question about any request through a gateway: which route took it, where did it go,
 * and how long did the service take.
 *
 * <p><strong>Global</strong> here means a servlet {@code Filter}: it is around every request, before any route
 * is chosen. The gateway leaves what it decided as request attributes (the route's id, the address the request
 * was sent to); after {@code chain.doFilter} this filter reads them. A filter written <em>on a route</em>
 * ({@code filters:} in the configuration, {@code .filter(...)} in Java) only sees the requests of that route.
 *
 * <p>{@code Ordered}, just inside the request-id filter: the line carries the id, and the time includes
 * everything the gateway did.
 */
@Component
public class GatewayLoggingFilter extends OncePerRequestFilter implements Ordered {

    /** A logger of its own, so that these lines can be switched off or sent elsewhere by name. */
    private static final Logger log = LoggerFactory.getLogger("gateway.routes");

    @Override
    public int getOrder() {
        return RequestIdFilter.ORDER + 1;
    }

    /** Actuator is not routed; a health check every second would drown the lines that matter. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/actuator");
    }

    /**
     * The address the request was sent to. For an {@code lb://} route the gateway notes the whole of it; for a
     * route with a plain address, only that address, and the path is the request's.
     */
    private static String sentTo(Object target, HttpServletRequest request, String query) {
        if (!(target instanceof URI uri)) {
            return "?";
        }
        return uri.getPath() == null || uri.getPath().isEmpty() ? uri + request.getRequestURI() + query
                : uri.toString();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long started = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            long millis = (System.nanoTime() - started) / 1_000_000;
            Object route = request.getAttribute(MvcUtils.GATEWAY_ROUTE_ID_ATTR);
            Object target = request.getAttribute(MvcUtils.GATEWAY_REQUEST_URL_ATTR);
            String query = request.getQueryString() == null ? "" : "?" + request.getQueryString();
            if (route == null) {
                // Not every request without a forwarded answer lacked a route: a preflight, a 429 and a fallback
                // are answered by the gateway itself.
                log.info("{} {}{} -> {} -> {} ({} ms)", request.getMethod(), request.getRequestURI(), query,
                        response.getStatus() == HttpServletResponse.SC_NOT_FOUND ? "no route"
                                : "answered by the gateway", response.getStatus(), millis);
            } else {
                log.info("{} {}{} -> route {} -> {} -> {} ({} ms)", request.getMethod(), request.getRequestURI(),
                        query, route, sentTo(target, request, query), response.getStatus(), millis);
            }
        }
    }
}
