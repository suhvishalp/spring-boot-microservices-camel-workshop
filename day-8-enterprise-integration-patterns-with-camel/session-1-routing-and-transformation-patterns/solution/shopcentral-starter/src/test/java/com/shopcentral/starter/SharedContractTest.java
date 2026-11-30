package com.shopcentral.starter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.shopcentral.shared.api.ApiExceptionHandler;
import com.shopcentral.shared.api.DataApiExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * D3-S2 Lab 5 · what every service shares arrives through the starter: the error contract, and the health
 * indicator for the service's own database.
 */
class SharedContractTest {

    final WebApplicationContextRunner web = new WebApplicationContextRunner().withConfiguration(
            AutoConfigurations.of(ShopCentralAutoConfiguration.class, ShopCentralHealthAutoConfiguration.class));

    @Test
    void aServiceWithADatabaseGetsTheHandlerThatKnowsConcurrentWrites() {
        web.run(context -> {
            assertThat(context).hasSingleBean(ApiExceptionHandler.class);
            assertThat(context.getBean(ApiExceptionHandler.class)).isInstanceOf(DataApiExceptionHandler.class);
        });
    }

    @Test
    void aServiceWithoutSpringsDataAccessGetsThePlainHandler() {
        web.withClassLoader(new FilteredClassLoader(OptimisticLockingFailureException.class)).run(context -> {
            assertThat(context).hasSingleBean(ApiExceptionHandler.class);
            assertThat(context).doesNotHaveBean(DataApiExceptionHandler.class);
        });
    }

    @Test
    void aServicesOwnHandlerReplacesOurs() {
        ApiExceptionHandler own = new ApiExceptionHandler();

        web.withBean("ownHandler", ApiExceptionHandler.class, () -> own)
                .run(context -> assertThat(context.getBean(ApiExceptionHandler.class)).isSameAs(own));
    }

    @Test
    void theHealthIndicatorNeedsAJdbcTemplateAndTheNameOfTheDatabase() {
        web.run(context -> assertThat(context).doesNotHaveBean(ServiceDatabaseHealthIndicator.class));
        web.withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
                .run(context -> assertThat(context).doesNotHaveBean(ServiceDatabaseHealthIndicator.class));
        web.withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
                .withPropertyValues("shopcentral.database.name=orders")
                .run(context -> assertThat(context).hasSingleBean(ServiceDatabaseHealthIndicator.class));
    }
}
