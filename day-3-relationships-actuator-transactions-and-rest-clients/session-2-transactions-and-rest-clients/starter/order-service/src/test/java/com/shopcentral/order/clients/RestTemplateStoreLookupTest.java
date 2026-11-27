package com.shopcentral.order.clients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;

import com.shopcentral.order.catalog.domain.StoreInfo;
import com.shopcentral.order.catalog.domain.StoreLookup;
import com.shopcentral.order.catalog.infrastructure.CatalogClientConfiguration;
import com.shopcentral.order.catalog.infrastructure.RestTemplateStoreLookup;
import com.shopcentral.order.shared.infrastructure.ClientProperties;
import com.shopcentral.shared.domain.NotFoundException;
import com.shopcentral.shared.domain.UpstreamException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

/**
 * D3-S2 Lab 3 · {@code RestTemplate}, for reading existing code. Tested the way existing code tests it:
 * {@code MockRestServiceServer} replaces the template's connection, so no request leaves the JVM.
 */
@Disabled("enable in Lab 3")
class RestTemplateStoreLookupTest {

    MockRestServiceServer catalog;
    StoreLookup stores;

    @BeforeEach
    void client() {
        ClientProperties.Service service = new ClientProperties.Service("http://catalog.test");
        RestTemplate template = new CatalogClientConfiguration().catalogRestTemplate(new RestTemplateBuilder(),
                new ClientProperties(service, service, Duration.ofSeconds(1), Duration.ofSeconds(1)));
        catalog = MockRestServiceServer.bindTo(template).build();
        stores = new RestTemplateStoreLookup(template);
    }

    @Test
    void itAsksForTheStoreWithAnAcceptHeaderAndReadsOnlyWhatOrdersNeed() {
        catalog.expect(requestTo("http://catalog.test/api/stores/uk"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Accept", "application/json"))
                .andRespond(withSuccess("""
                        {"key": "uk", "name": "ShopCentral United Kingdom", "countryCode": "GB",
                         "currencyCode": "GBP"}""", MediaType.APPLICATION_JSON));

        assertThat(stores.find("uk")).isEqualTo(new StoreInfo("uk", "GBP"));
        catalog.verify();
    }

    @Test
    void theErrorHandlerTurnsA404IntoOurNotFound() {
        catalog.expect(requestTo("http://catalog.test/api/stores/mars"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body("""
                                {"status": 404, "detail": "Store 'mars' was not found"}"""));

        assertThatThrownBy(() -> stores.find("mars")).isInstanceOf(NotFoundException.class)
                .hasMessage("Store 'mars' was not found");
    }

    @Test
    void theErrorHandlerTurnsA500IntoABadGateway() {
        catalog.expect(requestTo("http://catalog.test/api/stores/in"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> stores.find("in")).isInstanceOfSatisfying(UpstreamException.class, failure -> {
            assertThat(failure.service()).isEqualTo("catalog-service");
            assertThat(failure.status()).isEqualTo(HttpStatus.BAD_GATEWAY);
        });
    }
}
