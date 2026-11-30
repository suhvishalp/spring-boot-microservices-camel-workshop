package com.shopcentral.notification.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import com.shopcentral.notification.testing.Messaging;
import com.shopcentral.notification.testing.NotificationServiceTest;
import com.shopcentral.testing.Http;
import org.apache.camel.ProducerTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * D7-S2 Lab 3 · An XML message on the same queue. The same receiver route, the same bean, another data format:
 * the route looks at the first character of the message.
 */
@Disabled("enable in Lab 3")
@NotificationServiceTest
class XmlOrderPlacedMessageTest {

    @LocalServerPort
    int port;
    @Autowired
    ProducerTemplate template;
    @Autowired
    JdbcTemplate jdbc;
    String orderNumber;

    @BeforeEach
    void client() {
        orderNumber = Messaging.newOrderNumber();
        Messaging.catalogueIsWell();
    }

    /** The sample of {@code messages/}, with an order number of this test's own. */
    @Test
    void anXmlMessageOnTheSameQueueBecomesAConfirmationToo() throws Exception {
        String xml = Files.readString(Path.of("../messages/order-placed.xml")).replace("SC-9002", orderNumber);

        template.sendBody(Messaging.QUEUE, xml);
        Messaging.awaitConfirmation(jdbc, orderNumber);

        Http.Answer confirmation = new Http(port).get("/api/notifications/confirmations/" + orderNumber);
        assertThat(confirmation.body().get("email").asString()).isEqualTo("meera@example.com");
        assertThat(confirmation.body().get("storeKey").asString()).isEqualTo("uk");
        assertThat(confirmation.body().get("total").get("currencyCode").asString()).isEqualTo("GBP");
        assertThat(confirmation.body().get("total").get("centAmount").asLong()).isEqualTo(4_999);
        assertThat(confirmation.body().get("placedAt").asString()).isEqualTo("2026-12-09T09:30:00Z");
    }

    @Test
    void xmlAndJsonMessagesOfTheSameOrderAreOneOrder() throws Exception {
        String xml = Files.readString(Path.of("../messages/order-placed.xml")).replace("SC-9002", orderNumber);

        template.sendBody(Messaging.QUEUE, xml);
        Messaging.awaitConfirmation(jdbc, orderNumber);
        template.sendBody(Messaging.QUEUE, Messaging.json(orderNumber, "uk", "meera@example.com"));
        template.sendBody(Messaging.QUEUE, Messaging.json(orderNumber + "-b", "uk", "meera@example.com"));
        // The queue keeps the order of the messages: when the last is confirmed, the second was handled.
        Messaging.awaitConfirmation(jdbc, orderNumber + "-b");

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_confirmations WHERE order_number = ?",
                Integer.class, orderNumber)).isEqualTo(1);
    }
}
