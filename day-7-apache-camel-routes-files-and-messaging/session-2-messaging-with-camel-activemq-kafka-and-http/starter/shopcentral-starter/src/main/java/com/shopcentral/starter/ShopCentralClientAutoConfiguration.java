package com.shopcentral.starter;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.boot.restclient.RestTemplateCustomizer;
import org.springframework.context.annotation.Bean;

/**
 * For a service that calls other services: the request id travels with every outgoing request. Spring Boot
 * applies every {@code RestClientCustomizer} bean to the {@code RestClient.Builder} it hands out, and every
 * {@code RestTemplateCustomizer} to what a {@code RestTemplateBuilder} builds; {@code @HttpExchange} clients
 * are built on a {@code RestClient}. So no client in any service has to remember the header.
 *
 * <p>A client made with {@code RestClient.builder()} or {@code new RestTemplate()} gets none of this.
 */
@AutoConfiguration(beforeName = {
        "org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration",
        "org.springframework.boot.restclient.autoconfigure.RestTemplateAutoConfiguration"})
@ConditionalOnClass(RestClientCustomizer.class)
@ConditionalOnProperty(prefix = "shopcentral.request-id", name = "enabled", matchIfMissing = true)
@EnableConfigurationProperties(RequestIdProperties.class)
public class ShopCentralClientAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    RequestIdPropagationInterceptor requestIdPropagationInterceptor(RequestIdProperties properties) {
        return new RequestIdPropagationInterceptor(properties.header());
    }

    @Bean
    RestClientCustomizer requestIdRestClientCustomizer(RequestIdPropagationInterceptor interceptor) {
        return builder -> builder.requestInterceptor(interceptor);
    }

    @Bean
    RestTemplateCustomizer requestIdRestTemplateCustomizer(RequestIdPropagationInterceptor interceptor) {
        return template -> template.getInterceptors().add(interceptor);
    }
}
