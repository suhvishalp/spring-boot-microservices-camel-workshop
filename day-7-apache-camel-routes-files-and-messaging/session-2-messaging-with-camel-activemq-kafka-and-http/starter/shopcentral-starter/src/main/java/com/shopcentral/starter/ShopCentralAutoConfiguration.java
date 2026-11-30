package com.shopcentral.starter;

import java.util.UUID;

import com.shopcentral.shared.api.ApiExceptionHandler;
import com.shopcentral.shared.api.DataApiExceptionHandler;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * What a service gets by having {@code shopcentral-starter} on its classpath. Spring Boot finds this class
 * through {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}; it is never
 * scanned and never imported by hand.
 *
 * <p>Two things every ShopCentral service does the same way: the request id on every request, and the error
 * contract. It is written the way Boot's own auto-configurations are: every bean is conditional, so the service
 * always has the last word.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(OncePerRequestFilter.class)
@EnableConfigurationProperties(RequestIdProperties.class)
public class ShopCentralAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "shopcentral.request-id", name = "enabled", matchIfMissing = true)
    static class RequestIdConfiguration {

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
            return new RequestIdFilter(properties.header(), generator, properties.logRequests());
        }
    }

    /** Which instance answered: the header {@code X-Served-By} on every response. */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "shopcentral.served-by", name = "enabled", matchIfMissing = true)
    ServedByFilter servedByFilter(Environment environment) {
        return new ServedByFilter(environment);
    }

    /**
     * The error contract. A service with a database (Spring's data-access exceptions are on its classpath) gets
     * the handler that also knows the failures of concurrent writing; any other gets the plain one. A service
     * that declares an {@link ApiExceptionHandler} bean of its own gets neither.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "shopcentral.error-contract", name = "enabled", matchIfMissing = true)
    static class ErrorContractConfiguration {

        @Bean
        @ConditionalOnMissingBean(ApiExceptionHandler.class)
        @ConditionalOnClass(name = "org.springframework.dao.OptimisticLockingFailureException")
        DataApiExceptionHandler dataApiExceptionHandler() {
            return new DataApiExceptionHandler();
        }

        @Bean
        @ConditionalOnMissingBean(ApiExceptionHandler.class)
        ApiExceptionHandler apiExceptionHandler() {
            return new ApiExceptionHandler();
        }
    }

    /**
     * The API speaks JSON, and adding a library must not change that. From Day 7 two services have Camel's XML
     * data format on the classpath, and with it Jackson's XML module: Spring MVC notices the module and, left
     * alone, registers a converter for it, so that every route would suddenly answer {@code Accept:
     * application/xml}. This takes the XML converters out again; a request for XML stays a 406.
     */
    @Bean
    @ConditionalOnProperty(prefix = "shopcentral.json-only-api", name = "enabled", matchIfMissing = true)
    WebMvcConfigurer jsonOnlyApi() {
        return new WebMvcConfigurer() {
            @Override
            public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
                builder.configureMessageConvertersList(converters -> converters.removeIf(converter ->
                        converter.getSupportedMediaTypes().stream().anyMatch(type ->
                                "xml".equals(type.getSubtype()) || type.getSubtype().endsWith("+xml"))));
            }
        };
    }
}
