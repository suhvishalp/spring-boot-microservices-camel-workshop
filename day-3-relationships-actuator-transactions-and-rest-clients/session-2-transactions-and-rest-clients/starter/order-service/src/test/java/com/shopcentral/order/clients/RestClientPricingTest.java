package com.shopcentral.order.clients;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.shopcentral.order.pricing.domain.PriceQuote;
import com.shopcentral.order.pricing.domain.Pricing;
import com.shopcentral.order.pricing.infrastructure.RestClientPricing;
import com.shopcentral.order.shared.infrastructure.ClientProperties;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.shared.domain.Money;
import com.shopcentral.shared.domain.NotFoundException;
import com.shopcentral.shared.domain.UpstreamException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

/**
 * D3-S2 Lab 3 · {@code RestClient}: content-type and accept headers, timeouts, error mapping. No Spring
 * context: the client and a WireMock server that plays pricing-service, over real HTTP.
 */
@Disabled("enable in Lab 3")
class RestClientPricingTest {

    static final WireMockServer PRICING = new WireMockServer(options().dynamicPort());
    static final List<Pricing.Item> ONE_BOOK = List.of(new Pricing.Item("BOOK-JAVA-PB", 1));

    static {
        PRICING.start();
    }

    Pricing pricing;

    @BeforeEach
    void client() {
        PRICING.resetAll();
        pricing = clientFor(PRICING.baseUrl());
    }

    @AfterAll
    static void stop() {
        PRICING.stop();
    }

    /** Timeouts of 300 ms, so that the test of a slow service is a fast test. */
    static Pricing clientFor(String baseUrl) {
        ClientProperties.Service service = new ClientProperties.Service(baseUrl);
        return new RestClientPricing(RestClient.builder(),
                new ClientProperties(service, service, Duration.ofMillis(300), Duration.ofMillis(300)));
    }

    @Test
    void theRequestSaysWhatItSendsAndWhatItCanRead() {
        PRICING.stubFor(post(urlEqualTo("/api/pricing/quotes")).willReturn(Upstreams.json(
                Upstreams.quoteJson("GBP", 0, new Upstreams.Line("BOOK-JAVA-PB", 1, 999)))));

        pricing.quote("GBP", ONE_BOOK);

        PRICING.verify(postRequestedFor(urlEqualTo("/api/pricing/quotes"))
                .withHeader("Content-Type", equalTo("application/json"))
                .withHeader("Accept", equalTo("application/json"))
                .withRequestBody(equalToJson("""
                        {"currencyCode": "GBP", "lines": [{"sku": "BOOK-JAVA-PB", "quantity": 1}]}""")));
    }

    @Test
    void theAnswerIsReadIntoOurOwnRecordAndWhatWeDoNotNeedIsIgnored() {
        PRICING.stubFor(post(urlEqualTo("/api/pricing/quotes")).willReturn(Upstreams.json(
                Upstreams.quoteJson("GBP", 100, new Upstreams.Line("BOOK-JAVA-PB", 2, 999)))));

        PriceQuote quote = pricing.quote("GBP", List.of(new Pricing.Item("BOOK-JAVA-PB", 2)));

        // The JSON also has "discounts"; PriceQuote has no such component and does not mind.
        assertThat(quote.lines()).containsExactly(new PriceQuote.Line("BOOK-JAVA-PB", 2, Money.of("GBP", 999),
                Money.of("GBP", 1998)));
        assertThat(quote.total()).isEqualTo(Money.of("GBP", 1898));
    }

    @Test
    void a404OfTheOtherServiceIsOurNotFoundWithItsWords() {
        PRICING.stubFor(post(urlEqualTo("/api/pricing/quotes"))
                .willReturn(Upstreams.problem(404, "Price in GBP for SKU 'NO-SUCH-SKU' was not found")));

        assertThatThrownBy(() -> pricing.quote("GBP", ONE_BOOK)).isInstanceOf(NotFoundException.class)
                .hasMessage("Price in GBP for SKU 'NO-SUCH-SKU' was not found");
    }

    @Test
    void anyOtherErrorStatusIsABadGatewayNotOurCallersFault() {
        PRICING.stubFor(post(urlEqualTo("/api/pricing/quotes")).willReturn(Upstreams.problem(400, "no lines")));
        assertThatThrownBy(() -> pricing.quote("GBP", ONE_BOOK)).isInstanceOfSatisfying(UpstreamException.class,
                failure -> {
                    assertThat(failure.status()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(failure.service()).isEqualTo("pricing-service");
                    assertThat(failure).hasMessage("pricing-service answered with status 400");
                });

        PRICING.stubFor(post(urlEqualTo("/api/pricing/quotes")).willReturn(aResponse().withStatus(500)));
        assertThatThrownBy(() -> pricing.quote("GBP", ONE_BOOK)).isInstanceOfSatisfying(UpstreamException.class,
                failure -> assertThat(failure.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    @Test
    void aServiceThatAnswersTooSlowlyIsCutOffAtTheReadTimeout() {
        PRICING.stubFor(post(urlEqualTo("/api/pricing/quotes")).willReturn(Upstreams.json(
                Upstreams.quoteJson("GBP", 0, new Upstreams.Line("BOOK-JAVA-PB", 1, 999))).withFixedDelay(2_000)));

        long started = System.nanoTime();
        assertThatThrownBy(() -> pricing.quote("GBP", ONE_BOOK)).isInstanceOfSatisfying(UpstreamException.class,
                failure -> {
                    assertThat(failure.status()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
                    assertThat(failure).hasMessage("pricing-service did not answer in time");
                });

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(1_500));
    }

    @Test
    void aServiceThatIsNotThereIsUnavailable() {
        Pricing nobodyHome = clientFor("http://localhost:" + freePort());

        assertThatThrownBy(() -> nobodyHome.quote("GBP", ONE_BOOK)).isInstanceOfSatisfying(UpstreamException.class,
                failure -> {
                    assertThat(failure.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure).hasMessage("pricing-service could not be reached");
                });
    }

    private static int freePort() {
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
