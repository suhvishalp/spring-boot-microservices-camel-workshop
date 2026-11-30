package com.shopcentral.testing;

import org.testcontainers.activemq.ActiveMQContainer;

/**
 * The tests' own ActiveMQ Classic: the image of {@code compose.yaml}, one container per test run of a module,
 * started the first time it is asked for. The account is the image's default, {@code admin} / {@code admin},
 * which is also what the services use unless told otherwise.
 */
public final class ActiveMq {

    private static ActiveMQContainer container;

    private ActiveMq() {
    }

    /** The running container. Asked again, the same one. */
    public static synchronized ActiveMQContainer container() {
        if (container == null) {
            container = new ActiveMQContainer("apache/activemq-classic:6.2.0")
                    .withEnv("ACTIVEMQ_OPTS_MEMORY", "-Xms64M -Xmx256M");
            container.start();
        }
        return container;
    }

    /** {@code tcp://localhost:<port>}: what {@code camel.component.activemq6.broker-url} is set to. */
    public static String brokerUrl() {
        return container().getBrokerUrl();
    }
}
