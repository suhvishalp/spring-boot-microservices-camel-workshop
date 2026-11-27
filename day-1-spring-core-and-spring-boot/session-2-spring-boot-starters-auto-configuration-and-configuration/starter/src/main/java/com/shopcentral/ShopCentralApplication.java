package com.shopcentral;

import com.shopcentral.shared.config.AppConfig;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/**
 * ShopCentral on the Spring container. The composition root is gone: this class says where the description of the
 * application is ({@link ShopCentralConfiguration}) and Spring creates the objects, in the right order.
 *
 * <p>Run it: {@code ./mvnw -q compile exec:java}
 */
// TODO(lab-1.3): @SpringBootApplication and SpringApplication.run replace the hand-made container below.
public final class ShopCentralApplication {

    private ShopCentralApplication() {
    }

    public static void main(String[] args) {
        // The container closes itself when the JVM is asked to stop: stop() and @PreDestroy callbacks run.
        start(AppConfig.load()).registerShutdownHook();
    }

    /** Builds and starts the container; {@code close()} on the result ends the application. */
    public static AnnotationConfigApplicationContext start(AppConfig config) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.registerBean(AppConfig.class, () -> config);     // an object we already have, offered as a bean
        context.register(ShopCentralConfiguration.class);
        context.refresh();                                        // create, inject, initialise, start
        return context;
    }
}
