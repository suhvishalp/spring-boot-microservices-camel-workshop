package com.shopcentral.boot;

import static org.assertj.core.api.Assertions.assertThat;

import com.shopcentral.ShopCentralApplication;
import com.shopcentral.catalog.product.application.ProductService;
import com.shopcentral.testing.ShopCentralTest;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.Environment;

/** D1-S2 Lab 1 · add Boot: the parent, starters, {@code @SpringBootApplication} taken apart. */
@Disabled("enable in Lab 1")
@ShopCentralTest
class BootApplicationTest {

    @Autowired
    ApplicationContext context;
    @Autowired
    Environment environment;

    @Test
    void theApplicationStartsAsASpringBootApplication() {
        assertThat(context.getBean(ProductService.class).list(null)).hasSize(10);
        assertThat(environment.getProperty("spring.application.name")).isEqualTo("shopcentral");
    }

    @Test
    void springBootApplicationIsThreeAnnotationsInOne() {
        assertThat(SpringBootApplication.class.isAnnotationPresent(SpringBootConfiguration.class)).isTrue();
        assertThat(SpringBootApplication.class.isAnnotationPresent(EnableAutoConfiguration.class)).isTrue();
        assertThat(SpringBootApplication.class.isAnnotationPresent(ComponentScan.class)).isTrue();
        // ... and @SpringBootConfiguration is a @Configuration, so our class is all three.
        assertThat(AnnotatedElementUtils.hasAnnotation(ShopCentralApplication.class, Configuration.class)).isTrue();
        assertThat(AnnotatedElementUtils.hasAnnotation(ShopCentralApplication.class, ComponentScan.class)).isTrue();
        assertThat(AnnotatedElementUtils.hasAnnotation(ShopCentralApplication.class, EnableAutoConfiguration.class))
                .isTrue();
    }

    @Test
    void scanningStartsAtThePackageOfTheApplicationClass() {
        assertThat(AutoConfigurationPackages.get(context)).containsExactly("com.shopcentral");
    }

    @Test
    void theStartersBroughtTheLibrariesAndBootChoseTheirVersions() {
        // spring-boot-starter brings Logback behind SLF4J; spring-boot-starter-jackson brings Jackson 3.
        assertThat(org.slf4j.LoggerFactory.getILoggerFactory().getClass().getName())
                .isEqualTo("ch.qos.logback.classic.LoggerContext");
        assertThat(tools.jackson.databind.json.JsonMapper.class.getPackage().getImplementationVersion())
                .startsWith("3.");
    }
}
