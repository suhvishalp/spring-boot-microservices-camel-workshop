package com.shopcentral.boot;

import static org.assertj.core.api.Assertions.assertThat;

import com.shopcentral.starter.RequestIdFilter;
import com.shopcentral.starter.ShopCentralAutoConfiguration;
import com.shopcentral.testing.Http;
import com.shopcentral.testing.ShopCentralTest;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;

/** D1-S2 Lab 5 · a starter of your own, seen from the application that uses it. */
@ShopCentralTest
@ExtendWith(OutputCaptureExtension.class)
class RequestIdTest {

    @LocalServerPort
    int port;
    @Autowired
    ApplicationContext context;

    @Test
    void theApplicationGotTheFilterWithoutDeclaringOrScanningIt() {
        assertThat(context.getBean(RequestIdFilter.class)).isNotNull();
        assertThat(context.getBean(ShopCentralAutoConfiguration.class)).isNotNull();
        // The starter's package is not under the application's scan root: only the imports file brings it in.
        assertThat(context.getBeanNamesForType(RequestIdFilter.class)).containsExactly("requestIdFilter");
    }

    @Test
    void everyResponseCarriesARequestId() {
        String generated = new Http(port).get("/api/stores").header("X-Request-Id");

        assertThat(generated).hasSize(36);
    }

    @Test
    void aCallersRequestIdIsKeptEvenOnAnError() {
        var answer = new Http(port).get("/api/products/no-such-product", "X-Request-Id", "browse-7");

        assertThat(answer.status()).isEqualTo(404);
        assertThat(answer.header("X-Request-Id")).isEqualTo("browse-7");
    }

    @Disabled("enable in Lab 5")
    @Test
    void theRequestIdIsOnTheLogLinesOfTheRequest(CapturedOutput output) {
        new Http(port).post("/api/orders", """
                {"storeKey": "uk", "email": "sam@example.com", "lines": [{"sku": "BOOK-JAVA-PB", "quantity": 1}]}""",
                "X-Request-Id", "checkout-42");

        assertThat(output.getOut()).containsPattern("\\[checkout-42] .*OrderPlaced orderNumber=SC-");
    }
}
