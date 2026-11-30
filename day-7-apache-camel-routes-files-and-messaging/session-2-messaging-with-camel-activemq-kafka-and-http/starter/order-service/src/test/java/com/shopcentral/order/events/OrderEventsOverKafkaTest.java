package com.shopcentral.order.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.shopcentral.order.order.infrastructure.ActiveMqOrderEventRoute;
import com.shopcentral.order.order.infrastructure.KafkaOrderEventRoute;
import com.shopcentral.order.testing.Checkouts;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.testing.Http;
import com.shopcentral.testing.Kafka;
import org.apache.camel.CamelContext;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * D7-S2 Lab 4 · Sending on Kafka with Camel. One property, {@code shopcentral.order-events.transport=kafka},
 * and the application has the other sender route: this test class therefore starts an application of its own,
 * against the tests' own Kafka (Testcontainers, the image of {@code compose.yaml}). The test reads the topic
 * with Kafka's plain consumer.
 */
@Disabled("enable in Lab 4")
@OrderServiceTest
class OrderEventsOverKafkaTest {

    static final String TOPIC = "shopcentral.orders.placed";

    @DynamicPropertySource
    static void kafkaInsteadOfActiveMq(DynamicPropertyRegistry registry) {
        registry.add("shopcentral.order-events.transport", () -> "kafka");
        registry.add("camel.component.kafka.brokers", Kafka::brokers);
    }

    @LocalServerPort
    int port;
    @Autowired
    CamelContext camel;
    Http http;
    String email;

    @BeforeEach
    void client() {
        http = new Http(port);
        email = Checkouts.newEmail();
        Upstreams.reset();
        Upstreams.standardQuote();
    }

    @Test
    void thePropertyDecidesWhichSenderRouteExists() {
        assertThat(camel.getRoute(KafkaOrderEventRoute.ROUTE_ID)).isNotNull();
        assertThat(camel.getRoute(ActiveMqOrderEventRoute.ROUTE_ID)).isNull();
    }

    @Test
    void theSameEventIsARecordOnTheTopicWithTheOrderNumberAsItsKey() {
        Http.Answer placed = http.post("/api/orders", Checkouts.order(email), "X-Request-Id", "topic-1");

        assertThat(placed.status()).isEqualTo(201);
        String orderNumber = placed.body().get("orderNumber").asString();
        ConsumerRecord<String, String> record = recordOf(orderNumber);
        assertThat(record.key()).isEqualTo(orderNumber);
        JsonNode event = JsonMapper.builder().build().readTree(record.value());
        assertThat(event.get("email").asString()).isEqualTo(email);
        assertThat(event.get("total").get("centAmount").asLong()).isEqualTo(789_412);
        assertThat(event.get("placedAt").isString()).isTrue();
        // The request id is a header of the record; Kafka's headers are bytes.
        assertThat(new String(record.headers().lastHeader("requestId").value(), StandardCharsets.UTF_8))
                .isEqualTo("topic-1");
    }

    /** A topic is a log: reading it takes nothing away, and a second group reads the same record again. */
    @Test
    void aRecordStaysInTheTopicForEveryGroupThatReadsIt() {
        String orderNumber = http.post("/api/orders", Checkouts.order(email)).body().get("orderNumber").asString();

        assertThat(recordOf(orderNumber).value()).contains(orderNumber);
        assertThat(recordOf(orderNumber).value()).contains(orderNumber);
    }

    /** Reads the topic from its beginning as a new consumer group, until the record of this order comes by. */
    private static ConsumerRecord<String, String> recordOf(String orderNumber) {
        Map<String, Object> settings = Map.of("bootstrap.servers", Kafka.brokers(),
                "group.id", "test-" + UUID.randomUUID(), "auto.offset.reset", "earliest",
                "key.deserializer", StringDeserializer.class, "value.deserializer", StringDeserializer.class);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(settings)) {
            consumer.subscribe(List.of(TOPIC));
            long deadline = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    if (orderNumber.equals(record.key())) {
                        return record;
                    }
                }
            }
        }
        throw new AssertionError("No record for " + orderNumber + " on " + TOPIC);
    }
}
