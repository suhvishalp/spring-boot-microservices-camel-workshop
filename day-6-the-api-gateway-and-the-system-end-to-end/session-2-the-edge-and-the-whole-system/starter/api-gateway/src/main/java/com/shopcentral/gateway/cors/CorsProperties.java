package com.shopcentral.gateway.cors;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code shopcentral.gateway.cors.*}: which web pages may call the API from a browser.
 *
 * @param allowedOrigins the origins (scheme, host and port) of the pages that may; never {@code *} for an API
 *                       that will one day carry credentials
 * @param allowedMethods the methods a page may use
 * @param allowedHeaders the request headers a page may send
 * @param exposedHeaders the response headers a page's script may read; a browser hides all but a few
 * @param maxAge         how long a browser may remember the answer to a preflight request
 */
@ConfigurationProperties("shopcentral.gateway.cors")
public record CorsProperties(@DefaultValue List<String> allowedOrigins,
                             @DefaultValue({"GET", "POST", "PUT", "DELETE"}) List<String> allowedMethods,
                             @DefaultValue({"Content-Type", "Accept", "X-Request-Id"}) List<String> allowedHeaders,
                             @DefaultValue({"X-Request-Id", "Location", "Retry-After"}) List<String> exposedHeaders,
                             @DefaultValue("30m") Duration maxAge) {
}
