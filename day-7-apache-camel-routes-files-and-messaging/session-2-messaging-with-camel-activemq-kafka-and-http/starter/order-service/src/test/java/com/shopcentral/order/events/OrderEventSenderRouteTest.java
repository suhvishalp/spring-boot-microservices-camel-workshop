package com.shopcentral.order.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.shopcentral.order.order.infrastructure.ActiveMqOrderEventRoute;
import com.shopcentral.order.order.infrastructure.KafkaOrderEventRoute;
import com.shopcentral.order.testing.Checkouts;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.testing.Http;
import org.apache.camel.CamelContext;
import org.apache.camel.ConsumerTemplate;
import org.apache.camel.Exchange;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * D7-S2 Lab 1 · ActiveMQ as a container; a sender route in the order service. The application runs against the
 * tests' own ActiveMQ Classic (Testcontainers, the image of {@code compose.yaml}); a test places an order over
 * HTTP and then takes the message from the queue itself, as notification-service would.
 */
@Disabled("enable in Lab 1")
@OrderServiceTest
@ExtendWith(OutputCaptureExtension.class)
class OrderEventSenderRouteTest {

    static final String QUEUE = "activemq6:queue:shopcentral.orders.placed";

    @LocalServerPort
    int port;
    @Autowired
    CamelContext camel;
    @Autowired
    ConsumerTemplate consumer;
    @Autowired
    JdbcTemplate jdbc;
    Http http;
    String email;

    @BeforeEach
    void anEmptyQueue() {
        http = new Http(port);
        email = Checkouts.newEmail();
        Upstreams.reset();
        Upstreams.standardQuote();
        // The other test classes share this application and its broker: their orders are on the queue too.
        while (consumer.receive(QUEUE, 300) != null) {
            // taken, and not looked at
        }
    }

    @Test
    void theSenderRouteForActiveMqIsTheOneThatExists() {
        assertThat(camel.getRoute(ActiveMqOrderEventRoute.ROUTE_ID)).isNotNull();
        assertThat(camel.getRoute(ActiveMqOrderEventRoute.ROUTE_ID).getEndpoint().getEndpointUri())
                .isEqualTo("direct://order-placed");
        assertThat(camel.getRoute(KafkaOrderEventRoute.ROUTE_ID)).isNull();
    }

    @Test
    void afterAnOrderIsStoredTheEventIsOnTheQueueAsJson() {
        Http.Answer placed = http.post("/api/orders", Checkouts.order(email));

        assertThat(placed.status()).isEqualTo(201);
        Exchange message = consumer.receive(QUEUE, 5000);
        assertThat(message).as("a message on the queue").isNotNull();
        // A text message: readable in the broker's console, and by any consumer in any language.
        assertThat(message.getMessage().getBody()).isInstanceOf(String.class);
        JsonNode event = JsonMapper.builder().build().readTree(message.getMessage().getBody(String.class));
        assertThat(event.get("orderNumber").asString()).isEqualTo(placed.body().get("orderNumber").asString());
        assertThat(event.get("storeKey").asString()).isEqualTo("in");
        assertThat(event.get("email").asString()).isEqualTo(email);
        assertThat(event.get("total").get("currencyCode").asString()).isEqualTo("INR");
        assertThat(event.get("total").get("centAmount").asLong()).isEqualTo(789_412);
        // The decision about the format: an ISO-8601 instant, as the REST API writes it; not a number.
        assertThat(event.get("placedAt").isString()).isTrue();
        assertThat(event.get("placedAt").asString()).matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d(\\.\\d+)?Z");
        assertThat(event.propertyNames()).containsExactlyInAnyOrder("orderNumber", "storeKey", "email", "total",
                "placedAt");
    }

    /** The id of the shopper's request leaves with the message, as a header: the queue has no HTTP headers. */
    @Test
    void theRequestIdTravelsInAHeaderOfTheMessage(CapturedOutput output) {
        Http.Answer placed = http.post("/api/orders", Checkouts.order(email), "X-Request-Id", "queue-1");

        Exchange message = consumer.receive(QUEUE, 5000);
        assertThat(message.getMessage().getHeader("requestId")).isEqualTo("queue-1");
        assertThat(message.getMessage().getHeader("orderNumber"))
                .isEqualTo(placed.body().get("orderNumber").asString());
        // The route ran on the request's thread: its log line carries the id.
        assertThat(output.getOut().lines().filter(line -> line.contains("[queue-1]")))
                .anyMatch(line -> line.contains("OrderPlaced " + placed.body().get("orderNumber").asString()
                        + " sent to the queue shopcentral.orders.placed"));
    }

    @Test
    void oneOrderIsOneMessage() {
        http.post("/api/orders", Checkouts.order(email));

        assertThat(consumer.receive(QUEUE, 5000)).isNotNull();
        assertThat(consumer.receive(QUEUE, 500)).isNull();
    }

    @Test
    void aCheckoutThatFailsSendsNothing() {
        Http.Answer failed = http.post("/api/orders", Checkouts.order(email), "X-Fail-At-Step", "3");

        assertThat(failed.status()).isEqualTo(502);
        assertThat(consumer.receive(QUEUE, 500)).isNull();
    }

    /** The event is still kept and logged as before: the seam Camel plugged into did not move. */
    @Test
    void theEventIsStillInTheOutboxAndInTheLog(CapturedOutput output) {
        Http.Answer placed = http.post("/api/orders", Checkouts.order(email));

        String orderNumber = placed.body().get("orderNumber").asString();
        assertThat(http.get("/api/order-events").body().toString()).contains(orderNumber);
        assertThat(output.getOut()).contains("OrderPlaced orderNumber=" + orderNumber + " store=in email=" + email);
    }

    /** D6-S2 Lab 4: a row of the orders database that can be found by the request id. */
    @Test
    void theAuditTrailRemembersTheRequestId() {
        http.post("/api/orders", Checkouts.order(email), "X-Request-Id", "trace-" + email.substring(11, 23));

        assertThat(jdbc.queryForObject("SELECT outcome FROM order_attempts WHERE request_id = ?", String.class,
                "trace-" + email.substring(11, 23))).isEqualTo("PLACED");
        assertThat(http.get("/api/order-attempts").body().get(0).get("requestId").asString())
                .isEqualTo("trace-" + email.substring(11, 23));
    }
}
