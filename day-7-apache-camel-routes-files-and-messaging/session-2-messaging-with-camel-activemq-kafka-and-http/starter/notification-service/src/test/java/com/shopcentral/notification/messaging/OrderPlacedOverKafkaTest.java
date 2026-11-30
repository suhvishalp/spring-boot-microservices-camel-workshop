package com.shopcentral.notification.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.shopcentral.notification.confirmation.infrastructure.ActiveMqOrderPlacedRoute;
import com.shopcentral.notification.confirmation.infrastructure.KafkaOrderPlacedRoute;
import com.shopcentral.notification.testing.Messaging;
import com.shopcentral.notification.testing.NotificationServiceTest;
import com.shopcentral.testing.Kafka;
import org.apache.camel.CamelContext;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * D7-S2 Lab 4 · Receiving on Kafka with Camel. {@code shopcentral.order-events.transport=kafka} and the
 * application has the other receiver route, so this class starts an application of its own against the tests'
 * own Kafka. The test writes records with Kafka's plain producer, as order-service's route does.
 */
@Disabled("enable in Lab 4")
@NotificationServiceTest
@ExtendWith(OutputCaptureExtension.class)
class OrderPlacedOverKafkaTest {

    static final String TOPIC = "shopcentral.orders.placed";

    @DynamicPropertySource
    static void kafkaInsteadOfActiveMq(DynamicPropertyRegistry registry) {
        registry.add("shopcentral.order-events.transport", () -> "kafka");
        registry.add("camel.component.kafka.brokers", Kafka::brokers);
    }

    @Autowired
    CamelContext camel;
    @Autowired
    JdbcTemplate jdbc;
    String orderNumber;

    @BeforeEach
    void client() {
        orderNumber = Messaging.newOrderNumber();
        Messaging.catalogueIsWell();
    }

    @Test
    void thePropertyDecidesWhichReceiverRouteExists() {
        assertThat(camel.getRoute(KafkaOrderPlacedRoute.ROUTE_ID)).isNotNull();
        assertThat(camel.getRoute(ActiveMqOrderPlacedRoute.ROUTE_ID)).isNull();
    }

    @Disabled("enable in Lab 5: it also expects the store's name")
    @Test
    void aRecordOnTheTopicBecomesAConfirmationUnderItsRequestId(CapturedOutput output) throws Exception {
        send(orderNumber, Messaging.json(orderNumber, "in", "asha@example.com"), "topic-" + orderNumber);
        Messaging.awaitConfirmation(jdbc, orderNumber);

        // The header arrived as bytes and is the request id of this service's log lines and of the row.
        assertThat(jdbc.queryForObject("SELECT request_id FROM order_confirmations WHERE order_number = ?",
                String.class, orderNumber)).isEqualTo("topic-" + orderNumber);
        assertThat(jdbc.queryForObject("SELECT store_name FROM order_confirmations WHERE order_number = ?",
                String.class, orderNumber)).isEqualTo("ShopCentral India");
        assertThat(output.getOut().lines().filter(line -> line.contains("[topic-" + orderNumber + "]")))
                .anyMatch(line -> line.contains("Record " + orderNumber + " taken from the topic " + TOPIC))
                .anyMatch(line -> line.contains("Confirmation of " + orderNumber + " sent to asha@example.com"));
    }

    /** Kafka delivers at least once too, and the same seam absorbs it. */
    @Test
    void theSameRecordTwiceSendsOneConfirmation() throws Exception {
        String message = Messaging.json(orderNumber, "uk", "meera@example.com");

        send(orderNumber, message, null);
        send(orderNumber, message, null);
        send(orderNumber + "-b", Messaging.json(orderNumber + "-b", "uk", "meera@example.com"), null);
        // One partition keeps the order of the records: when the third is confirmed, the second was handled.
        Messaging.awaitConfirmation(jdbc, orderNumber + "-b");

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_confirmations WHERE order_number = ?",
                Integer.class, orderNumber)).isEqualTo(1);
    }

    private static void send(String key, String value, String requestId) throws Exception {
        Map<String, Object> settings = Map.of("bootstrap.servers", Kafka.brokers(),
                "key.serializer", StringSerializer.class, "value.serializer", StringSerializer.class);
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(settings)) {
            ProducerRecord<String, String> record = new ProducerRecord<>(TOPIC, key, value);
            if (requestId != null) {
                record.headers().add("requestId", requestId.getBytes(StandardCharsets.UTF_8));
            }
            producer.send(record).get();
        }
    }
}
