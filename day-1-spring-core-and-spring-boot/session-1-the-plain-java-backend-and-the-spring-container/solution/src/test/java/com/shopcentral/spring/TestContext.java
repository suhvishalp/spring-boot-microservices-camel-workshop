package com.shopcentral.spring;

import java.util.function.Consumer;

import com.shopcentral.ShopCentralConfiguration;
import com.shopcentral.shared.config.AppConfig;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** Starts the application's container on a free port, optionally with settings and extra beans of the test. */
final class TestContext {

    private TestContext() {
    }

    static AnnotationConfigApplicationContext start(String... keysAndValues) {
        return start(context -> { }, keysAndValues);
    }

    static AnnotationConfigApplicationContext start(Consumer<AnnotationConfigApplicationContext> extraBeans,
                                                    String... keysAndValues) {
        AppConfig config = AppConfig.load().with("server.port", "0");
        for (int i = 0; i < keysAndValues.length; i += 2) {
            config = config.with(keysAndValues[i], keysAndValues[i + 1]);
        }
        AppConfig finalConfig = config;
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.registerBean(AppConfig.class, () -> finalConfig);
        context.register(ShopCentralConfiguration.class);
        extraBeans.accept(context);
        context.refresh();
        return context;
    }
}
