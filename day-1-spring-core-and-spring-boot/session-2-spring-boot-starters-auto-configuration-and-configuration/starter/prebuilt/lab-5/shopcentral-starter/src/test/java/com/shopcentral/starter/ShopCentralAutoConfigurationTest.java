package com.shopcentral.starter;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** D1-S2 Lab 5 · a starter of your own: the auto-configuration, its conditions, and how Boot finds it. */
@Disabled("enable in Lab 5")
class ShopCentralAutoConfigurationTest {

    final WebApplicationContextRunner web = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ShopCentralAutoConfiguration.class));

    @Test
    void bootFindsTheAutoConfigurationThroughTheImportsFile() throws Exception {
        ClassPathResource imports = new ClassPathResource(
                "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports");

        assertThat(imports.getContentAsString(java.nio.charset.StandardCharsets.UTF_8).trim())
                .isEqualTo(ShopCentralAutoConfiguration.class.getName());
    }

    @Test
    void aWebApplicationGetsTheFilterAndAGenerator() {
        web.run(context -> {
            assertThat(context).hasSingleBean(RequestIdFilter.class);
            assertThat(context).hasSingleBean(RequestIdGenerator.class);
            assertThat(context.getBean(RequestIdProperties.class).header()).isEqualTo("X-Request-Id");
        });
    }

    @Test
    void anApplicationWithoutAWebServerGetsNothing() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ShopCentralAutoConfiguration.class))
                .run(context -> assertThat(context).doesNotHaveBean(RequestIdFilter.class));
    }

    @Test
    void aPropertySwitchesItOff() {
        web.withPropertyValues("shopcentral.request-id.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(RequestIdFilter.class));
    }

    @Test
    void theApplicationsOwnGeneratorReplacesOurs() {
        web.withBean(RequestIdGenerator.class, () -> () -> "fixed-id").run(context -> {
            assertThat(context).hasSingleBean(RequestIdGenerator.class);
            assertThat(context.getBean(RequestIdGenerator.class).next()).isEqualTo("fixed-id");
        });
    }

    @Test
    void theFilterKeepsAUsableIdAndReplacesAnUnusableOne() throws Exception {
        RequestIdFilter filter = new RequestIdFilter("X-Request-Id", () -> "generated");

        assertThat(answerTo(filter, "checkout-42")).isEqualTo("checkout-42");
        assertThat(answerTo(filter, null)).isEqualTo("generated");
        assertThat(answerTo(filter, "two words\nand a line break")).isEqualTo("generated");
        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void theHeaderNameIsASetting() {
        web.withPropertyValues("shopcentral.request-id.header=X-Correlation-Id")
                .withBean(RequestIdGenerator.class, () -> () -> "fixed-id")
                .run(context -> {
                    MockHttpServletResponse response = new MockHttpServletResponse();
                    context.getBean(RequestIdFilter.class)
                            .doFilter(new MockHttpServletRequest(), response, new MockFilterChain());
                    assertThat(response.getHeader("X-Correlation-Id")).isEqualTo("fixed-id");
                });
    }

    private static String answerTo(RequestIdFilter filter, String given) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (given != null) {
            request.addHeader("X-Request-Id", given);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getHeader("X-Request-Id");
    }
}
