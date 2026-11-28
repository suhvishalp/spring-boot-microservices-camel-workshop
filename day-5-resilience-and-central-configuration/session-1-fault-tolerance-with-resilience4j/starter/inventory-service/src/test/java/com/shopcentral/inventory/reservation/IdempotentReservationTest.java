package com.shopcentral.inventory.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import com.shopcentral.inventory.testing.InventoryServiceTest;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * D5-S1 Lab 3 · The idempotency key, seen from the service that honours it. The caller chooses a
 * {@code reference} before it sends the request; that name is all it needs to repeat the request safely, and to
 * take the reservation back when it never learned its id.
 */
@Disabled("enable in Lab 3")
@InventoryServiceTest
class IdempotentReservationTest {

    @LocalServerPort
    int port;
    Http http;
    String reference;

    @BeforeEach
    void client() {
        http = new Http(port);
        http.delete("/actuator/faults");
        reference = "key-" + UUID.randomUUID();
    }

    @Test
    void theSameKeyThreeTimesHoldsTheStockOnceAndAnswersTheSameReservation() {
        int before = available();

        Http.Answer first = http.post("/api/inventory/reservations", reserve(reference, 2));
        Http.Answer second = http.post("/api/inventory/reservations", reserve(reference, 2));
        Http.Answer third = http.post("/api/inventory/reservations", reserve(reference, 2));

        assertThat(first.status()).isEqualTo(201);
        assertThat(second.status()).isEqualTo(200);
        assertThat(third.status()).isEqualTo(200);
        assertThat(third.body().get("id").asString()).isEqualTo(first.body().get("id").asString());
        assertThat(available()).isEqualTo(before - 2);
        http.delete("/api/inventory/reservations?reference=" + reference);
    }

    @Test
    void anotherKeyIsAnotherReservation() {
        int before = available();

        http.post("/api/inventory/reservations", reserve(reference, 1));
        http.post("/api/inventory/reservations", reserve(reference + "-b", 1));

        assertThat(available()).isEqualTo(before - 2);
        http.delete("/api/inventory/reservations?reference=" + reference);
        http.delete("/api/inventory/reservations?reference=" + reference + "-b");
        assertThat(available()).isEqualTo(before);
    }

    /** What the caller whose request timed out does: it has no id, only the key it chose. */
    @Test
    void aReservationCanBeReleasedByItsKeyAndThatIsSafeToRepeat() {
        int before = available();
        String id = http.post("/api/inventory/reservations", reserve(reference, 3)).body().get("id").asString();

        assertThat(http.delete("/api/inventory/reservations?reference=" + reference).status()).isEqualTo(204);
        assertThat(http.delete("/api/inventory/reservations?reference=" + reference).status()).isEqualTo(204);

        assertThat(available()).isEqualTo(before);
        assertThat(http.get("/api/inventory/reservations/" + id).body().get("status").asString())
                .isEqualTo("RELEASED");
    }

    /** The request that never arrived left nothing behind; saying "release it" is still not an error. */
    @Test
    void releasingAKeyNothingIsHeldUnderIsNotAnError() {
        assertThat(http.delete("/api/inventory/reservations?reference=never-seen-" + reference).status())
                .isEqualTo(204);
        assertThat(http.delete("/api/inventory/reservations").status()).isEqualTo(400);
    }

    private int available() {
        return http.get("/api/inventory/stock/PAN-30").body().get("available").asInt();
    }

    private static String reserve(String reference, int quantity) {
        return """
                {"reference": "%s", "lines": [{"sku": "PAN-30", "quantity": %d}]}""".formatted(reference, quantity);
    }
}
