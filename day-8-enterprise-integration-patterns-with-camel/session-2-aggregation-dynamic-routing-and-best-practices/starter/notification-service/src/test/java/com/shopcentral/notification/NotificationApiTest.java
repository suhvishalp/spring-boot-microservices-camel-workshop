package com.shopcentral.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.shopcentral.notification.confirmation.application.ConfirmationService;
import com.shopcentral.notification.confirmation.domain.OrderPlacedNotice;
import com.shopcentral.notification.testing.NotificationServiceTest;
import com.shopcentral.shared.domain.Money;
import com.shopcentral.testing.ApiCollections;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.HandlerMapping;

/**
 * D6-S2 · notification-service, the pre-built fifth service: it is told that an order was placed, "sends" a
 * confirmation and records it. One confirmation per order, however often it is told.
 */
@NotificationServiceTest
@ExtendWith(OutputCaptureExtension.class)
class NotificationApiTest {

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ConfirmationService confirmations;
    @Autowired
    List<HandlerMapping> handlerMappings;
    Http http;
    String orderNumber;

    @BeforeEach
    void client() {
        http = new Http(port);
        orderNumber = "T-" + UUID.randomUUID().toString().substring(0, 12);
    }

    @Test
    void anOrderThatWasPlacedGetsOneConfirmationSentAndRecorded(CapturedOutput output) {
        Http.Answer sent = http.post("/api/notifications/order-placed", notice(orderNumber, "asha@example.com"));

        assertThat(sent.status()).isEqualTo(201);
        assertThat(sent.header("Location")).isEqualTo("/api/notifications/confirmations/" + orderNumber);
        assertThat(sent.body().get("email").asString()).isEqualTo("asha@example.com");
        assertThat(sent.body().get("total").get("centAmount").asLong()).isEqualTo(789_412);
        assertThat(output.getOut()).contains("order-confirmations")
                .contains("Confirmation of " + orderNumber + " sent to asha@example.com: 789412 INR to pay");
        assertThat(http.get("/api/notifications/confirmations/" + orderNumber).body().get("storeKey").asString())
                .isEqualTo("in");
    }

    /** Safe to repeat over HTTP today; on Day 7 the same rule absorbs a message that is delivered twice. */
    @Test
    void theSameNoticeTwiceSendsOneConfirmation(CapturedOutput output) {
        Http.Answer first = http.post("/api/notifications/order-placed", notice(orderNumber, "ravi@example.com"));
        Http.Answer again = http.post("/api/notifications/order-placed", notice(orderNumber, "ravi@example.com"));

        assertThat(first.status()).isEqualTo(201);
        assertThat(again.status()).isEqualTo(200);
        assertThat(again.body().get("sentAt").asString()).isEqualTo(first.body().get("sentAt").asString());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_confirmations WHERE order_number = ?",
                Integer.class, orderNumber)).isEqualTo(1);
        assertThat(output.getOut().lines().filter(line -> line.contains("Confirmation of " + orderNumber)))
                .hasSize(1);
    }

    /** Two notices at the same moment: the unique key lets one in. */
    @Test
    void twoNoticesAtOnceStillSendOne() throws Exception {
        OrderPlacedNotice notice = new OrderPlacedNotice(orderNumber, "uk", "meera@example.com",
                Money.of("GBP", 4_999), java.time.Instant.parse("2026-12-08T09:30:00Z"));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Boolean> tell = () -> confirmations.orderPlaced(notice).sent();
            Future<Boolean> one = pool.submit(tell);
            Future<Boolean> two = pool.submit(tell);

            assertThat(List.of(one.get(), two.get())).containsExactlyInAnyOrder(true, false);
        } finally {
            pool.shutdownNow();
        }
    }

    /** D6-S2 Lab 4: the row remembers the request id it arrived under. */
    @Test
    void theConfirmationRemembersTheRequestIdItArrivedUnder() {
        http.post("/api/notifications/order-placed", notice(orderNumber, "asha@example.com"),
                "X-Request-Id", "trace-" + orderNumber);

        assertThat(jdbc.queryForObject("SELECT order_number FROM order_confirmations WHERE request_id = ?",
                String.class, "trace-" + orderNumber)).isEqualTo(orderNumber);
        assertThat(http.get("/api/notifications/confirmations/" + orderNumber).body().get("requestId").asString())
                .isEqualTo("trace-" + orderNumber);
    }

    @Test
    void theNewestConfirmationsCanBeListedForOneShopper() {
        String email = orderNumber.toLowerCase() + "@example.com";
        http.post("/api/notifications/order-placed", notice(orderNumber, email));
        http.post("/api/notifications/order-placed", notice(orderNumber + "-2", email));

        Http.Answer mine = http.get("/api/notifications/confirmations?email=" + email);

        assertThat(mine.body()).hasSize(2);
        assertThat(mine.body().get(0).get("orderNumber").asString()).isEqualTo(orderNumber + "-2");
        assertThat(http.get("/api/notifications/confirmations").body().size()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void anUnknownOrderAndAnIncompleteNoticeAreRefusedInTheErrorContract() {
        Http.Answer unknown = http.get("/api/notifications/confirmations/NO-SUCH-ORDER");
        Http.Answer incomplete = http.post("/api/notifications/order-placed", """
                {"orderNumber": "", "email": "not-an-address"}""");

        assertThat(unknown.status()).isEqualTo(404);
        assertThat(unknown.header("Content-Type")).isEqualTo("application/problem+json");
        assertThat(incomplete.status()).isEqualTo(400);
        assertThat(incomplete.body().get("errors").size()).isGreaterThanOrEqualTo(4);
    }

    /** Its own database, and nothing but its own table in it. */
    @Test
    void itOwnsOneTableInItsOwnDatabase() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("notification");
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = "
                + "DATABASE() ORDER BY table_name", String.class))
                .containsExactly("flyway_schema_history", "order_confirmations");
        assertThat(http.get("/actuator/health").body().get("components").get("serviceDatabase").get("details")
                .toString()).contains("notification");
    }

    @Test
    void everyRequestOfTheHttpFilesAndThePostmanFolderHasAControllerMethod() {
        assertThat(ApiCollections.ofHttpFiles()).hasSizeGreaterThanOrEqualTo(5);
        assertThat(ApiCollections.withoutAHandler(ApiCollections.ofHttpFiles(), handlerMappings)).isEmpty();
        assertThat(ApiCollections.ofPostmanFolder("notification-service")).hasSizeGreaterThanOrEqualTo(4);
        assertThat(ApiCollections.withoutAHandler(ApiCollections.ofPostmanFolder("notification-service"),
                handlerMappings)).isEmpty();
    }

    private static String notice(String orderNumber, String email) {
        return """
                {"orderNumber": "%s", "storeKey": "in", "email": "%s",
                 "total": {"currencyCode": "INR", "centAmount": 789412}, "placedAt": "2026-12-08T09:30:00Z"}"""
                .formatted(orderNumber, email);
    }
}
