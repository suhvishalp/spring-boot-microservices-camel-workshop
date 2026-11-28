package com.shopcentral.gateway.cors;

import com.shopcentral.starter.RequestIdFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * D6-S2 Lab 1 · CORS once, at the edge. A browser lets a page of {@code http://localhost:3000} call an API on
 * {@code http://localhost:8080} only if the API says that this origin may. The gateway says it, for every
 * route, in one place; no service has a line of CORS configuration, and none needs one, because no browser
 * talks to a service.
 *
 * <p>Spring's own {@code CorsFilter}, given the rules of {@link CorsProperties} for {@code /api/**}. It answers
 * a preflight request ({@code OPTIONS} with {@code Access-Control-Request-Method}) itself, so a preflight never
 * reaches a route or a service; it refuses a request from an origin that is not listed with a 403; and it adds
 * the {@code Access-Control-*} headers to the answers of the others.
 *
 * <p>Ordered right after the request-id and logging filters and before the rate limiter: a preflight is logged,
 * and is not counted against anybody's limit.
 */
// TODO(lab-1.1): make this class the gateway's CORS filter: a @Component that extends Spring's CorsFilter and
//  implements Ordered, with a constructor that takes CorsProperties and hands source(properties) to super,
//  and getOrder() returning ORDER.
public class EdgeCors {

    /** After the request-id filter and the logging filter; the rate limiter of Lab 2 comes one later. */
    public static final int ORDER = RequestIdFilter.ORDER + 2;

    private static UrlBasedCorsConfigurationSource source(CorsProperties properties) {
        CorsConfiguration rules = new CorsConfiguration();
        // TODO(lab-1.2): the rules, from the properties: allowed origins, methods and headers, the exposed
        //  headers and the max age.
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        // TODO(lab-1.3): the same rules for every route: register them for /api/**.
        return source;
    }
}
