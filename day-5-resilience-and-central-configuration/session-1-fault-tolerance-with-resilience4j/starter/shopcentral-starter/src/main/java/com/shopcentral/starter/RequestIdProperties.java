package com.shopcentral.starter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code shopcentral.request-id.*}
 *
 * @param enabled {@code false} switches the request id off
 * @param header  the header the id is read from, answered in, and sent on to other services in
 * @param logRequests one log line per answered request (not for {@code /actuator})
 */
@ConfigurationProperties("shopcentral.request-id")
public record RequestIdProperties(@DefaultValue("true") boolean enabled,
                                  @DefaultValue("X-Request-Id") String header,
                                  @DefaultValue("true") boolean logRequests) {
}
