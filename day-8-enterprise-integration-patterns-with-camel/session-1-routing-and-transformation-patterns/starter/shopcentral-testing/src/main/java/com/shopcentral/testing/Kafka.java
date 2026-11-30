package com.shopcentral.testing;

import org.testcontainers.kafka.KafkaContainer;

/**
 * The tests' own Kafka: the image of {@code compose.yaml} (one node, KRaft), one container per test run of a
 * module, started the first time it is asked for.
 */
public final class Kafka {

    private static KafkaContainer container;

    private Kafka() {
    }

    /** The running container. Asked again, the same one. */
    public static synchronized KafkaContainer container() {
        if (container == null) {
            container = new KafkaContainer("apache/kafka:4.4.0")
                    .withEnv("KAFKA_HEAP_OPTS", "-Xms128m -Xmx384m");
            container.start();
        }
        return container;
    }

    /** {@code localhost:<port>}: what {@code camel.component.kafka.brokers} is set to. */
    public static String brokers() {
        return container().getBootstrapServers();
    }
}
