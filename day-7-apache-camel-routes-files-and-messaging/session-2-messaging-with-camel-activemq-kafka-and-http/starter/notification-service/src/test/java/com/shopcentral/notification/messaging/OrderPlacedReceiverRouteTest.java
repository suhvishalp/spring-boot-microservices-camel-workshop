package com.shopcentral.notification.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import com.shopcentral.notification.confirmation.infrastructure.ActiveMqOrderPlacedRoute;
import com.shopcentral.notification.confirmation.infrastructure.KafkaOrderPlacedRoute;
import com.shopcentral.notification.confirmation.infrastructure.OrderPlacedNoticeRoute;
import com.shopcentral.notification.testing.Messaging;
import com.shopcentral.notification.testing.NotificationServiceTest;
import com.shopcentral.testing.Http;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * D7-S2 Lab 2 · A receiver route in the notification service: the JSON message unmarshalled to a bean and
 * processed. The application consumes the queue of the tests' own ActiveMQ; a test puts a message on it, as
 * order-service does, and waits for the confirmation.
 */
@Disabled("enable in Lab 2")
@NotificationServiceTest
@ExtendWith(OutputCaptureExtension.class)
class OrderPlacedReceiverRouteTest {

    @LocalServerPort
    int port;
    @Autowired
    CamelContext camel;
    @Autowired
    ProducerTemplate template;
    @Autowired
    JdbcTemplate jdbc;
    Http http;
    String orderNumber;

    @BeforeEach
    void client() {
        http = new Http(port);
        orderNumber = Messaging.newOrderNumber();
        Messaging.catalogueIsWell();
    }

    @Test
    void theReceiverRouteForActiveMqIsTheOneThatExists() {
        assertThat(camel.getRoute(ActiveMqOrderPlacedRoute.ROUTE_ID).getEndpoint().getEndpointUri())
                .isEqualTo("activemq6://queue:shopcentral.orders.placed");
        assertThat(camel.getRoute(OrderPlacedNoticeRoute.ROUTE_ID)).isNotNull();
        assertThat(camel.getRoute(KafkaOrderPlacedRoute.ROUTE_ID)).isNull();
    }

    @Test
    void aJsonMessageOnTheQueueBecomesAConfirmation(CapturedOutput output) {
        template.sendBody(Messaging.QUEUE, Messaging.json(orderNumber, "in", "asha@example.com"));
        Messaging.awaitConfirmation(jdbc, orderNumber);

        Http.Answer confirmation = http.get("/api/notifications/confirmations/" + orderNumber);
        assertThat(confirmation.body().get("email").asString()).isEqualTo("asha@example.com");
        assertThat(confirmation.body().get("storeKey").asString()).isEqualTo("in");
        assertThat(confirmation.body().get("total").get("centAmount").asLong()).isEqualTo(789_412);
        assertThat(confirmation.body().get("total").get("currencyCode").asString()).isEqualTo("INR");
        // The instant of the message, read by Jackson 2 and its java.time module.
        assertThat(confirmation.body().get("placedAt").asString()).isEqualTo("2026-12-09T09:30:00Z");
        assertThat(output.getOut()).contains("Confirmation of " + orderNumber + " sent to asha@example.com: "
                + "789412 INR to pay");
    }

    /** The bean after unmarshalling: the address is tidied before anything is stored. */
    @Test
    void afterUnmarshallingTheNoticeIsCheckedAndTidied() {
        template.sendBody(Messaging.QUEUE, Messaging.json(orderNumber, "in", "  Ravi.K@Example.COM "));
        Messaging.awaitConfirmation(jdbc, orderNumber);

        assertThat(jdbc.queryForObject("SELECT email FROM order_confirmations WHERE order_number = ?",
                String.class, orderNumber)).isEqualTo("ravi.k@example.com");
    }

    /** ... and a message that is JSON but not a usable notice is refused by the check, not stored. */
    @Test
    void aMessageThatIsNotAUsableNoticeIsRefusedInTheRoute(CapturedOutput output) {
        template.sendBody(Messaging.QUEUE, """
                {"orderNumber": "", "storeKey": "in", "email": "nobody", "placedAt": "2026-12-09T09:30:00Z",
                 "total": {"currencyCode": "INR", "centAmount": 1}}""");

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(output.getOut())
                .contains("Not a usable order-placed message"));
    }

    /** A queue delivers at least once. The seam sends one confirmation per order number. */
    @Test
    void theSameMessageTwiceSendsOneConfirmation(CapturedOutput output) {
        String message = Messaging.json(orderNumber, "uk", "meera@example.com");

        template.sendBody(Messaging.QUEUE, message);
        template.sendBody(Messaging.QUEUE, message);

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(output.getOut())
                .contains("OrderPlaced " + orderNumber + " handled: confirmation sent by this message = true")
                .contains("OrderPlaced " + orderNumber + " handled: confirmation sent by this message = false"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_confirmations WHERE order_number = ?",
                Integer.class, orderNumber)).isEqualTo(1);
        assertThat(output.getOut().lines().filter(line -> line.contains("Confirmation of " + orderNumber)))
                .hasSize(1);
    }

    /**
     * The request id crosses the queue in a header and is put back into the logging context here: the lines
     * of this service carry it, and the row remembers it. {@code trace.sh} follows an order through the queue.
     */
    @Test
    void theRequestIdOfTheMessageIsOnEveryLogLineAndInTheRow(CapturedOutput output) {
        String requestId = "queue-" + orderNumber;

        template.sendBodyAndHeader(Messaging.QUEUE, Messaging.json(orderNumber, "in", "asha@example.com"),
                "requestId", requestId);
        Messaging.awaitConfirmation(jdbc, orderNumber);

        assertThat(jdbc.queryForObject("SELECT request_id FROM order_confirmations WHERE order_number = ?",
                String.class, orderNumber)).isEqualTo(requestId);
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(output.getOut().lines()
                .filter(line -> line.contains("[" + requestId + "]")))
                .anyMatch(line -> line.contains("taken from the queue shopcentral.orders.placed"))
                .anyMatch(line -> line.contains("Confirmation of " + orderNumber + " sent to"))
                .anyMatch(line -> line.contains("OrderPlaced " + orderNumber + " handled")));
    }

    /** A message sent by hand has no such header: it gets an id of its own, so its lines still belong together. */
    @Test
    void aMessageWithoutARequestIdGetsOne() {
        template.sendBody(Messaging.QUEUE, Messaging.json(orderNumber, "in", "asha@example.com"));
        Messaging.awaitConfirmation(jdbc, orderNumber);

        assertThat(jdbc.queryForObject("SELECT request_id FROM order_confirmations WHERE order_number = ?",
                String.class, orderNumber)).startsWith("msg-");
    }
}
