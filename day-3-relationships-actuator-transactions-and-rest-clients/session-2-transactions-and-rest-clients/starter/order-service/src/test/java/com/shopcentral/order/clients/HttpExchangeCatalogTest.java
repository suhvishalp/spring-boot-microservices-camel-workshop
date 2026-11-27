package com.shopcentral.order.clients;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.time.Duration;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.shopcentral.order.catalog.domain.SkuInfo;
import com.shopcentral.order.catalog.infrastructure.CatalogClientConfiguration;
import com.shopcentral.order.catalog.infrastructure.CatalogHttpApi;
import com.shopcentral.order.catalog.infrastructure.HttpExchangeProductLookup;
import com.shopcentral.order.shared.infrastructure.ClientProperties;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.shared.domain.NotFoundException;
import com.shopcentral.shared.domain.UpstreamException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

/** D3-S2 Lab 4 · declarative clients with {@code @HttpExchange}: an interface, and a proxy that sends requests. */
@Disabled("enable in Lab 4")
class HttpExchangeCatalogTest {

    static final WireMockServer CATALOG = new WireMockServer(options().dynamicPort());

    static {
        CATALOG.start();
    }

    CatalogHttpApi catalog;

    @BeforeEach
    void client() {
        CATALOG.resetAll();
        ClientProperties.Service service = new ClientProperties.Service(CATALOG.baseUrl());
        catalog = new CatalogClientConfiguration().catalogHttpApi(RestClient.builder(),
                new ClientProperties(service, service, Duration.ofMillis(300), Duration.ofMillis(300)));
    }

    @AfterAll
    static void stop() {
        CATALOG.stop();
    }

    @Test
    void nobodyWroteAClassForTheInterface() {
        assertThat(Proxy.isProxyClass(catalog.getClass())).isTrue();
        assertThat(CatalogHttpApi.class.isInterface()).isTrue();
    }

    @Test
    void aMethodCallIsAGetWithThePathOfTheAnnotationsAndTheArgumentInIt() {
        CATALOG.stubFor(get(urlEqualTo("/api/variants/KURTA-M")).willReturn(Upstreams.json("""
                {"sku": "KURTA-M", "name": "Size M", "productKey": "cotton-kurta", "productName": "Cotton Kurta",
                 "status": "PUBLISHED"}""")));

        SkuInfo sku = catalog.variant("KURTA-M");

        assertThat(sku.lineName()).isEqualTo("Cotton Kurta, Size M");
        assertThat(sku.onSale()).isTrue();
        CATALOG.verify(getRequestedFor(urlEqualTo("/api/variants/KURTA-M"))
                .withHeader("Accept", equalTo("application/json")));
    }

    @Test
    void theErrorMappingIsTheRestClientsBehindTheProxy() {
        CATALOG.stubFor(get(urlEqualTo("/api/variants/NO-SUCH-SKU"))
                .willReturn(Upstreams.problem(404, "SKU 'NO-SUCH-SKU' was not found")));
        CATALOG.stubFor(get(urlEqualTo("/api/variants/BROKEN")).willReturn(Upstreams.problem(500, "oops")));

        assertThatThrownBy(() -> catalog.variant("NO-SUCH-SKU")).isInstanceOf(NotFoundException.class)
                .hasMessage("SKU 'NO-SUCH-SKU' was not found");
        assertThatThrownBy(() -> catalog.variant("BROKEN")).isInstanceOf(UpstreamException.class);
    }

    @Test
    void theAdapterTurnsASlowAnswerIntoAGatewayTimeout() {
        CATALOG.stubFor(get(urlEqualTo("/api/variants/SLOW")).willReturn(Upstreams.json("{}").withFixedDelay(2_000)));

        assertThatThrownBy(() -> new HttpExchangeProductLookup(catalog).bySku("SLOW"))
                .isInstanceOfSatisfying(UpstreamException.class,
                        failure -> assertThat(failure.status()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT));
    }
}
