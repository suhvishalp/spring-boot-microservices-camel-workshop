package com.shopcentral.starter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestTemplateAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;

/** D4-S1 Lab 4 · correlation ids: the request id of the logging context goes out with every client request. */
@Disabled("enable in Lab 4")
class RequestIdPropagationTest {

    final ApplicationContextRunner service = new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(
            ShopCentralClientAutoConfiguration.class, RestClientAutoConfiguration.class,
            RestTemplateAutoConfiguration.class));

    @AfterEach
    void forget() {
        MDC.clear();
    }

    @Test
    void aRestClientFromBootsBuilderSendsTheIdOfTheRequestBeingHandled() {
        service.run(context -> {
            RestClient.Builder builder = context.getBean(RestClient.Builder.class);
            MockRestServiceServer other = MockRestServiceServer.bindTo(builder).build();
            other.expect(requestTo("http://other/api/x")).andExpect(header("X-Request-Id", "trace-1"))
                    .andRespond(withSuccess());

            MDC.put(RequestIdFilter.MDC_KEY, "trace-1");
            builder.build().get().uri("http://other/api/x").retrieve().toBodilessEntity();

            other.verify();
        });
    }

    @Test
    void aRestTemplateFromBootsBuilderSendsItToo() {
        service.run(context -> {
            RestTemplate template = context.getBean(RestTemplateBuilder.class).build();
            MockRestServiceServer other = MockRestServiceServer.bindTo(template).build();
            other.expect(requestTo("http://other/api/x")).andExpect(header("X-Request-Id", "trace-2"))
                    .andRespond(withSuccess());

            MDC.put(RequestIdFilter.MDC_KEY, "trace-2");
            template.getForObject("http://other/api/x", String.class);

            other.verify();
        });
    }

    @Test
    void outsideARequestThereIsNoIdAndNoHeader() {
        service.run(context -> {
            RestClient.Builder builder = context.getBean(RestClient.Builder.class);
            MockRestServiceServer other = MockRestServiceServer.bindTo(builder).build();
            other.expect(requestTo("http://other/api/x")).andExpect(headerDoesNotExist("X-Request-Id"))
                    .andRespond(withSuccess());

            builder.build().get().uri("http://other/api/x").retrieve().toBodilessEntity();

            other.verify();
        });
    }

    @Test
    void theHeaderNameFollowsTheSettingAndTheSwitchTurnsItOff() {
        service.withPropertyValues("shopcentral.request-id.header=X-Correlation-Id").run(context -> {
            RestClient.Builder builder = context.getBean(RestClient.Builder.class);
            MockRestServiceServer other = MockRestServiceServer.bindTo(builder).build();
            other.expect(requestTo("http://other/api/x")).andExpect(header("X-Correlation-Id", "trace-3"))
                    .andRespond(withSuccess());
            MDC.put(RequestIdFilter.MDC_KEY, "trace-3");
            builder.build().get().uri("http://other/api/x").retrieve().toBodilessEntity();
            other.verify();
        });
        service.withPropertyValues("shopcentral.request-id.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(RequestIdPropagationInterceptor.class));
    }
}
