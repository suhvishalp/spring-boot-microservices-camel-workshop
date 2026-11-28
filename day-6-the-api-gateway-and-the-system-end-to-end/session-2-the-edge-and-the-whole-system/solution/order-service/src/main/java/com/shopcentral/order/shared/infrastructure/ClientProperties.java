package com.shopcentral.order.shared.infrastructure;

import java.net.http.HttpClient;
import java.time.Duration;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.validation.annotation.Validated;

/**
 * {@code shopcentral.clients.*}: where the other services are, and how long this one waits for them.
 *
 * <p>Every client has both timeouts, and none of them is "for ever". The two at this level are the defaults;
 * a service can have its own, because "how long is too long" depends on what is asked: a lookup by key should
 * take milliseconds, a quote may take longer.
 *
 * @param connectTimeout how long to wait for a connection; a service that is down should be noticed fast
 * @param readTimeout    how long to wait for the answer once the request is sent
 */
@ConfigurationProperties("shopcentral.clients")
@Validated
public record ClientProperties(@NotNull @Valid Service catalog, @NotNull @Valid Service pricing,
                               @NotNull @Valid Service inventory, @NotNull @Valid Service notification,
                               @DefaultValue("1s") Duration connectTimeout,
                               @DefaultValue("2s") Duration readTimeout) {

    /**
     * One service we call.
     *
     * @param connectTimeout this service's own, or {@code null} for the default above
     * @param readTimeout    this service's own, or {@code null} for the default above
     */
    public record Service(@NotBlank String baseUrl, Duration connectTimeout, Duration readTimeout) {

        /** A service with the default timeouts. (A factory, not a second constructor: with two constructors
         *  Spring Boot no longer knows which one to bind the properties through.) */
        public static Service at(String baseUrl) {
            return new Service(baseUrl, null, null);
        }
    }

    public Duration connectTimeout(Service service) {
        return service.connectTimeout() != null ? service.connectTimeout() : connectTimeout;
    }

    public Duration readTimeout(Service service) {
        return service.readTimeout() != null ? service.readTimeout() : readTimeout;
    }

    /**
     * What sends the requests of every client of this service: the JDK's {@code HttpClient} with both timeouts.
     *
     * <p>HTTP/1.1, said out loud. Left alone, the JDK's client asks every plain-HTTP server to upgrade to
     * HTTP/2 with its first request; a server that half-understands the question can lose the body of a POST.
     * Our services speak HTTP/1.1 to each other.
     */
    public ClientHttpRequestFactory requestFactory(Service service) {
        return requestFactory(connectTimeout(service), readTimeout(service));
    }

    /** With the two default timeouts. */
    public ClientHttpRequestFactory requestFactory() {
        return requestFactory(connectTimeout, readTimeout);
    }

    private static ClientHttpRequestFactory requestFactory(Duration connectTimeout, Duration readTimeout) {
        return ClientHttpRequestFactoryBuilder.jdk()
                .withHttpClientCustomizer(client -> client.version(HttpClient.Version.HTTP_1_1))
                .build(HttpClientSettings.defaults().withTimeouts(connectTimeout, readTimeout));
    }
}
