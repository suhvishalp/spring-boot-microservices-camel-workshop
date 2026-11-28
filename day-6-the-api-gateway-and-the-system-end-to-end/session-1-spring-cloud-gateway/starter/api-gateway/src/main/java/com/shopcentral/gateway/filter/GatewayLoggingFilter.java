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
 * Lab 3 · A custom global logging filter. One line for every request the gateway handled:
 *
 * <pre>
 * [checkout-42] gateway.routes : POST /api/orders -> route order -> http://localhost:8083/api/orders -> 201 (187 ms)
 * [5f0c9d0e-…]  gateway.routes : GET /api/nothing -> no route -> 404 (3 ms)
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
// TODO(lab-3.1): make this class a bean (@Component) and let it implement Ordered, with the order
//  RequestIdFilter.ORDER + 1: just inside the filter that puts the request id into the logging context.
public class GatewayLoggingFilter extends OncePerRequestFilter {

    /** A logger of its own, so that these lines can be switched off or sent elsewhere by name. */
    private static final Logger log = LoggerFactory.getLogger("gateway.routes");

    // TODO(lab-3.2): override shouldNotFilter: nothing under /actuator is logged.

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
        // TODO(lab-3.3): take the time before, and in a finally block after chain.doFilter read the two request
        //  attributes the gateway leaves (MvcUtils.GATEWAY_ROUTE_ID_ATTR, MvcUtils.GATEWAY_REQUEST_URL_ATTR)
        //  and write ONE line: with the route, the target (sentTo) and the status, or "no route".
        chain.doFilter(request, response);
    }
}
