package com.shopcentral.starter;

import java.util.UUID;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * What an application gets by having {@code shopcentral-starter} on its classpath. Spring Boot finds this class
 * through {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}; it is never
 * scanned and never imported by hand.
 *
 * <p>It is written the way Boot's own auto-configurations are: every bean is conditional, so the application
 * always has the last word.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(OncePerRequestFilter.class)
@ConditionalOnProperty(prefix = "shopcentral.request-id", name = "enabled", matchIfMissing = true)
@EnableConfigurationProperties(RequestIdProperties.class)
public class ShopCentralAutoConfiguration {

    /** A random UUID, unless the application declares its own generator. */
    @Bean
    @ConditionalOnMissingBean
    RequestIdGenerator requestIdGenerator() {
        return () -> UUID.randomUUID().toString();
    }

    /** A servlet {@code Filter} bean is registered with the embedded server by Spring Boot, for every URL. */
    @Bean
    @ConditionalOnMissingBean
    RequestIdFilter requestIdFilter(RequestIdProperties properties, RequestIdGenerator generator) {
        return new RequestIdFilter(properties.header(), generator);
    }
}
