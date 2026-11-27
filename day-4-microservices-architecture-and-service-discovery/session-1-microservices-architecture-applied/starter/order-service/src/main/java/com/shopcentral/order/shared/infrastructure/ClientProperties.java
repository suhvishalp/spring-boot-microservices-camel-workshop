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
 * @param connectTimeout how long to wait for a connection; a service that is down should be noticed fast
 * @param readTimeout    how long to wait for the answer once the request is sent
 */
@ConfigurationProperties("shopcentral.clients")
@Validated
public record ClientProperties(@NotNull @Valid Service catalog, @NotNull @Valid Service pricing,
                               @NotNull @Valid Service inventory,
                               @DefaultValue("1s") Duration connectTimeout,
                               @DefaultValue("2s") Duration readTimeout) {

    /** One service we call. */
    public record Service(@NotBlank String baseUrl) {
    }

    /**
     * What sends the requests of every client of this service: the JDK's {@code HttpClient} with both timeouts.
     *
     * <p>HTTP/1.1, said out loud. Left alone, the JDK's client asks every plain-HTTP server to upgrade to
     * HTTP/2 with its first request; a server that half-understands the question can lose the body of a POST.
     * Our services speak HTTP/1.1 to each other.
     */
    public ClientHttpRequestFactory requestFactory() {
        return ClientHttpRequestFactoryBuilder.jdk()
                .withHttpClientCustomizer(client -> client.version(HttpClient.Version.HTTP_1_1))
                .build(HttpClientSettings.defaults().withTimeouts(connectTimeout, readTimeout));
    }
}
