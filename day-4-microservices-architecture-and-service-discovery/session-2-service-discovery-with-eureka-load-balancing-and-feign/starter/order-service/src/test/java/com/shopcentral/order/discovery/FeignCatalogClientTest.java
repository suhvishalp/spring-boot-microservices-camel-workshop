package com.shopcentral.order.discovery;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;

import com.shopcentral.order.catalog.domain.ProductLookup;
import com.shopcentral.order.catalog.infrastructure.CatalogFeignClient;
import com.shopcentral.order.catalog.infrastructure.FeignProductLookup;
import com.shopcentral.order.testing.OrderServiceTest;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.shared.domain.NotFoundException;
import com.shopcentral.shared.domain.UpstreamException;
import com.shopcentral.starter.RequestIdFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.HttpStatus;

/** D4-S2 Lab 4 · the Feign proxy: the same call with OpenFeign, and service discovery with Feign. */
@Disabled("enable in Lab 4")
@OrderServiceTest
class FeignCatalogClientTest {

    @Autowired
    CatalogFeignClient catalog;
    @Autowired
    ProductLookup productLookup;

    @BeforeEach
    void stubs() {
        Upstreams.reset();
    }

    @AfterEach
    void forget() {
        MDC.clear();
    }

    @Test
    void theInterfaceNamesAServiceNotAnAddressAndSpringMakesTheProxy() {
        FeignClient annotation = CatalogFeignClient.class.getAnnotation(FeignClient.class);

        assertThat(annotation.name()).isEqualTo("catalog-service");
        assertThat(annotation.url()).isEmpty();
        assertThat(Proxy.isProxyClass(catalog.getClass())).isTrue();
    }

    @Test
    void aCallIsResolvedByServiceNameAndReadIntoOurRecord() {
        assertThat(catalog.variant("KURTA-M").lineName()).isEqualTo("Cotton Kurta, Size M");

        Upstreams.CATALOG.verify(getRequestedFor(urlEqualTo("/api/variants/KURTA-M"))
                .withHeader("Accept", equalTo("application/json")));
    }

    @Test
    void theCheckoutLooksSkusUpThroughFeignBecauseThePropertySaysSo() {
        assertThat(productLookup).isInstanceOf(FeignProductLookup.class);
    }

    @Test
    void theErrorDecoderMapsStatusesToTheErrorContractsExceptions() {
        Upstreams.CATALOG.stubFor(get(urlEqualTo("/api/variants/BROKEN")).willReturn(Upstreams.problem(500, "oops")));

        assertThatThrownBy(() -> catalog.variant("NO-SUCH-SKU")).isInstanceOf(NotFoundException.class)
                .hasMessage("It was not found");
        assertThatThrownBy(() -> catalog.variant("BROKEN")).isInstanceOfSatisfying(UpstreamException.class,
                failure -> assertThat(failure.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    /** Feign is not a RestClient; the starter has an interceptor of Feign's own kind for the request id. */
    @Test
    void theRequestIdTravelsWithFeignCallsToo() {
        MDC.put(RequestIdFilter.MDC_KEY, "trace-feign-1");

        catalog.variant("KURTA-M");

        Upstreams.CATALOG.verify(getRequestedFor(urlEqualTo("/api/variants/KURTA-M"))
                .withHeader("X-Request-Id", equalTo("trace-feign-1")));
    }
}
