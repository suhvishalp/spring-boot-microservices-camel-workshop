package com.shopcentral.config;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/** The one repository the shared test server serves. */
final class Repositories {

    static final ConfigRepository SERVED = ConfigRepository.fresh();

    private Repositories() {
    }

    /** Tells the server under test where its repository is: what CONFIG_GIT_URI does for run.sh. */
    static class Initializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

        @Override
        public void initialize(ConfigurableApplicationContext context) {
            TestPropertyValues.of("spring.cloud.config.server.git.uri=" + SERVED.uri()).applyTo(context);
        }
    }
}
