package com.shopcentral.starter;

/**
 * What an application gets by having {@code shopcentral-starter} on its classpath. Spring Boot finds this class
 * through {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}; it is never
 * scanned and never imported by hand.
 *
 * <p>It is written the way Boot's own auto-configurations are: every bean is conditional, so the application
 * always has the last word.
 */
// TODO(lab-5.2): @AutoConfiguration, with three conditions on the class (a servlet web application, the class
//  OncePerRequestFilter present, the property shopcentral.request-id.enabled not false) and
//  @EnableConfigurationProperties(RequestIdProperties.class); then two @Bean methods, each
//  @ConditionalOnMissingBean: a RequestIdGenerator (a random UUID) and the RequestIdFilter.
public class ShopCentralAutoConfiguration {
}
