package com.shopcentral.order.events;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.http.Fault;
import com.shopcentral.order.testing.Checkouts;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * D6-S2 · The order event reaches notification-service, over HTTP until Day 7, and Lab 4's request id is in the
 * audit trail. The adapter is {@code NotifyingOrderEventPublisher}; what it cannot do is the reason for the
 * queue that replaces it.
 */
@OrderServiceTest
@ExtendWith(OutputCaptureExtension.class)
class OrderEventNotificationTest {

    static final String NOTICES = "/api/notifications/order-placed";

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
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
    void afterAnOrderIsStoredNotificationServiceIsToldOnceWithTheEventAndTheRequestId() {
        Http.Answer placed = http.post("/api/orders", Checkouts.order(email), "X-Request-Id", "notify-1");

        assertThat(placed.status()).isEqualTo(201);
        Upstreams.NOTIFICATION.verify(1, postRequestedFor(urlEqualTo(NOTICES))
                .withHeader("X-Request-Id", equalTo("notify-1"))
                .withRequestBody(matchingJsonPath("$.orderNumber", equalTo(placed.body().get("orderNumber").asString())))
                .withRequestBody(matchingJsonPath("$.email", equalTo(email)))
                .withRequestBody(matchingJsonPath("$.storeKey", equalTo("in")))
                .withRequestBody(matchingJsonPath("$.total.centAmount", equalTo("789412")))
                .withRequestBody(matchingJsonPath("$.total.currencyCode", equalTo("INR")))
                .withRequestBody(matchingJsonPath("$.placedAt")));
    }

    /** The order is committed before anybody is told: a notification-service that is down cannot undo it. */
    @Test
    void whenNotificationServiceIsDownTheOrderStandsAndTheEventIsLost(CapturedOutput output) {
        Upstreams.NOTIFICATION.stubFor(post(urlEqualTo(NOTICES))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        Http.Answer placed = http.post("/api/orders", Checkouts.order(email));

        assertThat(placed.status()).isEqualTo(201);
        String orderNumber = placed.body().get("orderNumber").asString();
        assertThat(http.get("/api/orders/" + orderNumber).status()).isEqualTo(200);
        assertThat(output.getOut()).contains("OrderPlaced orderNumber=" + orderNumber
                + " did not reach notification-service").contains("no confirmation will be sent");
        // Told once, never again: there is no retry and nowhere to keep the event. That is Day 7's problem.
        Upstreams.NOTIFICATION.verify(1, postRequestedFor(urlEqualTo(NOTICES)));
    }

    @Test
    void anErrorStatusOfNotificationServiceDoesNotFailTheOrderEither() {
        Upstreams.NOTIFICATION.stubFor(post(urlEqualTo(NOTICES)).willReturn(aResponse().withStatus(500)));

        assertThat(http.post("/api/orders", Checkouts.order(email)).status()).isEqualTo(201);
    }

    @Test
    void aCheckoutThatFailsTellsNobody() {
        Http.Answer failed = http.post("/api/orders", Checkouts.order(email), "X-Fail-At-Step", "3");

        assertThat(failed.status()).isEqualTo(502);
        Upstreams.NOTIFICATION.verify(0, anyRequestedFor(anyUrl()));
    }

    /** The event is still kept and logged as before: the seam Camel plugs into did not move. */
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
