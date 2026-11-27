package com.shopcentral.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import com.shopcentral.inventory.testing.InventoryServiceTest;
import com.shopcentral.testing.ApiCollections;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.servlet.HandlerMapping;

/** D4-S1 Lab 2 · inventory-service as a client sees it: stock, and reservations that hold and release it. */
@Disabled("enable in Lab 2")
@InventoryServiceTest
@ExtendWith(OutputCaptureExtension.class)
class InventoryApiTest {

    @LocalServerPort
    int port;
    @Autowired
    List<HandlerMapping> handlerMappings;
    Http http;
    String reference;

    @BeforeEach
    void client() {
        http = new Http(port);
        reference = "test-" + UUID.randomUUID();
    }

    @Test
    void theStockOfASkuSaysWhatIsLeftToPromise() {
        Http.Answer stock = http.get("/api/inventory/stock/BOOK-JAVA-HB");

        assertThat(stock.status()).isEqualTo(200);
        assertThat(stock.body().get("onHand").asInt()).isEqualTo(5);
        assertThat(stock.body().get("available").asInt())
                .isEqualTo(5 - stock.body().get("reserved").asInt());
        assertThat(http.get("/api/inventory/stock/NO-SUCH-SKU").status()).isEqualTo(404);
    }

    @Test
    void aReservationHoldsStockAndReleasingItGivesTheStockBack() {
        int before = available("PAN-26");

        Http.Answer reserved = http.post("/api/inventory/reservations", reserve(reference, "PAN-26", 3));

        assertThat(reserved.status()).isEqualTo(201);
        String id = reserved.body().get("id").asString();
        assertThat(reserved.header("Location")).isEqualTo("/api/inventory/reservations/" + id);
        assertThat(reserved.body().get("status").asString()).isEqualTo("HELD");
        assertThat(available("PAN-26")).isEqualTo(before - 3);

        assertThat(http.delete("/api/inventory/reservations/" + id).status()).isEqualTo(204);

        assertThat(available("PAN-26")).isEqualTo(before);
        assertThat(http.get("/api/inventory/reservations/" + id).body().get("status").asString())
                .isEqualTo("RELEASED");
    }

    /** Both are safe to repeat, which is what a caller needs when an answer got lost on the way. */
    @Test
    void reservingAndReleasingTwiceDoesItOnce() {
        int before = available("PAN-30");

        Http.Answer first = http.post("/api/inventory/reservations", reserve(reference, "PAN-30", 2));
        Http.Answer again = http.post("/api/inventory/reservations", reserve(reference, "PAN-30", 2));

        assertThat(first.status()).isEqualTo(201);
        assertThat(again.status()).isEqualTo(200);
        assertThat(again.body().get("id").asString()).isEqualTo(first.body().get("id").asString());
        assertThat(available("PAN-30")).isEqualTo(before - 2);

        String id = first.body().get("id").asString();
        assertThat(http.delete("/api/inventory/reservations/" + id).status()).isEqualTo(204);
        assertThat(http.delete("/api/inventory/reservations/" + id).status()).isEqualTo(204);
        assertThat(available("PAN-30")).isEqualTo(before);
    }

    /** One local transaction: the first line was held, the second could not be, and the first is not held either. */
    @Test
    void whenOneLineCannotBeHeldNoLineIs() {
        int kurtas = available("KURTA-L");

        Http.Answer refused = http.post("/api/inventory/reservations", """
                {"reference": "%s", "lines": [{"sku": "KURTA-L", "quantity": 1},
                                              {"sku": "SCARF-RED", "quantity": 3}]}""".formatted(reference));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.header("Content-Type")).isEqualTo("application/problem+json");
        assertThat(refused.body().get("detail").asString()).isEqualTo("Only 2 of SCARF-RED available, 3 wanted");
        assertThat(available("KURTA-L")).isEqualTo(kurtas);
        assertThat(available("SCARF-RED")).isEqualTo(2);
    }

    @Test
    void anUnknownSkuAndAnEmptyReservationAreRefused() {
        assertThat(http.post("/api/inventory/reservations", reserve(reference, "NO-SUCH-SKU", 1)).status())
                .isEqualTo(404);
        assertThat(http.post("/api/inventory/reservations", """
                {"reference": "", "lines": []}""").body().get("errors")).hasSize(2);
        assertThat(http.delete("/api/inventory/reservations/no-such-reservation").status()).isEqualTo(404);
    }

    /** D4-S1 Lab 4: the caller's request id is answered, and it is on this service's log lines. */
    @Test
    void theCallersRequestIdIsOnEveryLogLineOfTheRequest(CapturedOutput output) {
        Http.Answer reserved = http.post("/api/inventory/reservations", reserve(reference, "KNIFE-20", 1),
                "X-Request-Id", "trace-4711");

        assertThat(reserved.header("X-Request-Id")).isEqualTo("trace-4711");
        assertThat(output.getOut().lines().filter(line -> line.contains("[trace-4711]")))
                .anyMatch(line -> line.contains("Reserved " + reserved.body().get("id").asString()))
                .anyMatch(line -> line.contains("POST /api/inventory/reservations -> 201"));
        http.delete("/api/inventory/reservations/" + reserved.body().get("id").asString());
    }

    @Test
    void everyRequestOfTheHttpFilesAndThePostmanFolderHasAControllerMethod() {
        assertThat(ApiCollections.ofHttpFiles()).hasSizeGreaterThanOrEqualTo(5);
        assertThat(ApiCollections.withoutAHandler(ApiCollections.ofHttpFiles(), handlerMappings)).isEmpty();
        assertThat(ApiCollections.ofPostmanFolder("inventory-service")).hasSizeGreaterThanOrEqualTo(4);
        assertThat(ApiCollections.withoutAHandler(ApiCollections.ofPostmanFolder("inventory-service"),
                handlerMappings)).isEmpty();
    }

    private int available(String sku) {
        return http.get("/api/inventory/stock/" + sku).body().get("available").asInt();
    }

    private static String reserve(String reference, String sku, int quantity) {
        return """
                {"reference": "%s", "lines": [{"sku": "%s", "quantity": %d}]}""".formatted(reference, sku, quantity);
    }
}
