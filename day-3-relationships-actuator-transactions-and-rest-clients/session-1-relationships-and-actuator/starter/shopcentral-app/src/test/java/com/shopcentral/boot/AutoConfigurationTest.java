package com.shopcentral.boot;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.stream.Collectors;

import com.shopcentral.testing.ShopCentralTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.condition.ConditionEvaluationReport;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * D1-S2 Lab 2 · auto-configuration and opinionated defaults: what Boot now provides, the conditions report, and
 * a bean of our own in place of Boot's.
 */
@ShopCentralTest
class AutoConfigurationTest {

    @Autowired
    ConfigurableApplicationContext context;
    @Autowired
    Environment environment;

    final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class));

    @Test
    void theJsonMapperWeUsedToCreateIsNowBoots() {
        assertThat(context.getBeanNamesForType(JsonMapper.class)).containsExactly("jacksonJsonMapper");
        assertThat(context.getBeanFactory().getBeanDefinition("jacksonJsonMapper").getResourceDescription())
                .contains("JacksonAutoConfiguration");
    }

    @Test
    void theSettingsWeUsedToReadByHandAreInTheEnvironment() {
        // application.yml is read by Boot; the test's own property wins over the file, as an environment
        // variable or a command-line argument would.
        assertThat(environment.getProperty("shopcentral.pricing.bulk.percent", Integer.class)).isEqualTo(5);
        assertThat(environment.getProperty("server.port")).isEqualTo("0");
        assertThat(environment.getProperty("spring.datasource.username")).isEqualTo("shopcentral");
    }

    @Test
    void theConditionsReportSaysWhyEachAutoConfigurationWasUsedOrNot() {
        ConditionEvaluationReport report = ConditionEvaluationReport.get(context.getBeanFactory());

        String jackson = outcomesOf(report, "JacksonAutoConfiguration");
        assertThat(jackson).contains("@ConditionalOnClass found required class");
        assertThat(jackson).contains("@ConditionalOnMissingBean (types: tools.jackson.databind.json.JsonMapper");
        // The same report is printed at start-up by --debug, under "CONDITIONS EVALUATION REPORT".
        assertThat(report.getConditionAndOutcomesBySource()).isNotEmpty();
    }

    @Test
    void withoutABeanOfOursBootProvidesTheMapper() {
        runner.run(started -> assertThat(started).hasSingleBean(JsonMapper.class));
    }

    @Test
    void aBeanOfOurOwnMakesBootsStepBack() {
        JsonMapper ours = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

        runner.withBean("shopCentralJsonMapper", JsonMapper.class, () -> ours).run(started -> {
            assertThat(started).hasSingleBean(JsonMapper.class);
            assertThat(started.getBean(JsonMapper.class)).isSameAs(ours);
            assertThat(started).doesNotHaveBean("jacksonJsonMapper");
            // ... and the report says so.
            assertThat(outcomesOf(ConditionEvaluationReport.get(started.getBeanFactory()), "jacksonJsonMapper"))
                    .contains("found beans of type 'tools.jackson.databind.json.JsonMapper' shopCentralJsonMapper");
        });
    }

    @Test
    void aPropertyIsTheLighterWayToChangeBootsBean() {
        runner.withPropertyValues("spring.jackson.serialization.indent-output=true").run(started ->
                assertThat(started.getBean(JsonMapper.class).isEnabled(SerializationFeature.INDENT_OUTPUT)).isTrue());
    }

    private static String outcomesOf(ConditionEvaluationReport report, String sourceContains) {
        return report.getConditionAndOutcomesBySource().entrySet().stream()
                .filter(entry -> entry.getKey().contains(sourceContains))
                .map(Map.Entry::getValue)
                .flatMap(outcomes -> outcomes.stream())
                .map(outcome -> outcome.getOutcome().getMessage())
                .collect(Collectors.joining("\n"));
    }
}
