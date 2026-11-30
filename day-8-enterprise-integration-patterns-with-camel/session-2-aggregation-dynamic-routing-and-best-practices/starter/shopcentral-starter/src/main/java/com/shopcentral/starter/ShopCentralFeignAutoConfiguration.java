package com.shopcentral.starter;

import feign.RequestInterceptor;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * The request id for Feign clients. Feign does not use {@code RestClient}, so the interceptor of
 * {@link ShopCentralClientAutoConfiguration} never sees its requests; Feign has an interceptor type of its own,
 * and every bean of that type is applied to every Feign client.
 */
@AutoConfiguration
@ConditionalOnClass(RequestInterceptor.class)
@ConditionalOnProperty(prefix = "shopcentral.request-id", name = "enabled", matchIfMissing = true)
@EnableConfigurationProperties(RequestIdProperties.class)
public class ShopCentralFeignAutoConfiguration {

    @Bean
    RequestInterceptor requestIdFeignInterceptor(RequestIdProperties properties) {
        return template -> {
            String requestId = MDC.get(RequestIdFilter.MDC_KEY);
            if (requestId != null && !template.headers().containsKey(properties.header())) {
                template.header(properties.header(), requestId);
            }
        };
    }
}
