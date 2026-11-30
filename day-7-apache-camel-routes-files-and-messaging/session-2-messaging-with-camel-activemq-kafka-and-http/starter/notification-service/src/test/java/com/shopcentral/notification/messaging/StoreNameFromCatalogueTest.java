package com.shopcentral.notification.messaging;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.shopcentral.notification.confirmation.infrastructure.OrderPlacedNoticeRoute;
import com.shopcentral.notification.testing.Messaging;
import com.shopcentral.notification.testing.NotificationServiceTest;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * D7-S2 Lab 5 · Calling the catalogue's REST API from a route. The message has the store's key; the route asks
 * the catalogue for its name ({@code GET /api/stores/{key}}, {@code camel-http}) and the confirmation carries
 * it. The catalogue is WireMock.
 */
@Disabled("enable in Lab 5")
@NotificationServiceTest
@ExtendWith(OutputCaptureExtension.class)
class StoreNameFromCatalogueTest {

    @Autowired
    CamelContext camel;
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

    @Test
    void theRouteAsksTheCatalogueAndTheConfirmationHasTheStoresName(CapturedOutput output) {
        template.sendBody(Messaging.QUEUE, Messaging.json(orderNumber, "uk", "meera@example.com"));
        Messaging.awaitConfirmation(jdbc, orderNumber);

        assertThat(storeNameOf(orderNumber)).isEqualTo("ShopCentral United Kingdom");
        assertThat(output.getOut()).contains("Confirmation of " + orderNumber
                + " sent to meera@example.com: 789412 INR to pay (ShopCentral United Kingdom)");
        Messaging.CATALOG.verify(1, getRequestedFor(urlEqualTo("/api/stores/uk")));
        assertThat(camel.getRoute(OrderPlacedNoticeRoute.STORE_ROUTE_ID)).isNotNull();
    }

    /** A GET with the request id and nothing of the broker's: no body, no JMS headers. */
    @Test
    void theHttpRequestCarriesTheRequestIdAndNothingOfTheMessage() {
        template.sendBodyAndHeader(Messaging.QUEUE, Messaging.json(orderNumber, "in", "asha@example.com"),
                "requestId", "http-" + orderNumber);
        Messaging.awaitConfirmation(jdbc, orderNumber);

        Messaging.CATALOG.verify(1, getRequestedFor(urlEqualTo("/api/stores/in"))
                .withHeader("X-Request-Id", equalTo("http-" + orderNumber))
                .withHeader("Accept", equalTo("application/json")));
        LoggedRequest request = Messaging.CATALOG.findAll(getRequestedFor(urlEqualTo("/api/stores/in"))).get(0);
        assertThat(request.getBodyAsString()).isEmpty();
        assertThat(request.getHeaders().keys()).noneMatch(name -> name.startsWith("JMS")
                || name.equalsIgnoreCase("requestId") || name.equalsIgnoreCase("orderNumber"));
    }

    /** Another service's trouble is not a reason to keep a confirmation back. */
    @Test
    void whenTheCatalogueIsDownTheConfirmationGoesOutWithoutTheName(CapturedOutput output) {
        Messaging.CATALOG.stubFor(get(urlEqualTo("/api/stores/in"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        template.sendBody(Messaging.QUEUE, Messaging.json(orderNumber, "in", "asha@example.com"));
        Messaging.awaitConfirmation(jdbc, orderNumber);

        assertThat(storeNameOf(orderNumber)).isNull();
        assertThat(output.getOut()).contains("The catalogue did not give the name of store 'in'")
                .contains("the confirmation of " + orderNumber + " goes out without it");
    }

    @Test
    void aStoreTheCatalogueDoesNotKnowIsNotAReasonEither(CapturedOutput output) {
        template.sendBody(Messaging.QUEUE, Messaging.json(orderNumber, "atlantis", "asha@example.com"));
        Messaging.awaitConfirmation(jdbc, orderNumber);

        assertThat(storeNameOf(orderNumber)).isNull();
        assertThat(output.getOut()).contains("The catalogue did not give the name of store 'atlantis'")
                .contains("404");
    }

    private String storeNameOf(String orderNumber) {
        return jdbc.queryForObject("SELECT store_name FROM order_confirmations WHERE order_number = ?",
                String.class, orderNumber);
    }
}
