package com.shopcentral.gateway;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code shopcentral.gateway.*}
 *
 * @param connectTimeout how long the gateway waits for a connection to a service
 * @param readTimeout    how long it waits for the service's answer. Longer than any service's own patience
 *                       with the services it calls: the gateway must not give up on a checkout that
 *                       order-service is still, legitimately, working on
 */
@ConfigurationProperties("shopcentral.gateway")
public record GatewayProperties(@DefaultValue("1s") Duration connectTimeout,
                                @DefaultValue("15s") Duration readTimeout) {
}
