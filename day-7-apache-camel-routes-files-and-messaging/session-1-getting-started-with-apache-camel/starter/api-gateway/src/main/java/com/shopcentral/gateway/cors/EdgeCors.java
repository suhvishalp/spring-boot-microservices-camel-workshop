package com.shopcentral.gateway.cors;

import com.shopcentral.starter.RequestIdFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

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
@Component
public class EdgeCors extends CorsFilter implements Ordered {

    public static final int ORDER = RequestIdFilter.ORDER + 2;

    public EdgeCors(CorsProperties properties) {
        super(source(properties));
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    private static UrlBasedCorsConfigurationSource source(CorsProperties properties) {
        CorsConfiguration rules = new CorsConfiguration();
        rules.setAllowedOrigins(properties.allowedOrigins());
        rules.setAllowedMethods(properties.allowedMethods());
        rules.setAllowedHeaders(properties.allowedHeaders());
        rules.setExposedHeaders(properties.exposedHeaders());
        rules.setMaxAge(properties.maxAge());
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", rules);
        return source;
    }
}
