package com.shopcentral.gateway.filter;

import java.net.http.HttpClient;

import com.shopcentral.gateway.GatewayProperties;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;

/**
 * What the gateway forwards with. The gateway's {@code RestClient} uses a {@code ClientHttpRequestFactory} bean
 * when there is one; this one is the JDK's {@code HttpClient} with both timeouts set (D5-S1: no client without
 * them) and HTTP/1.1 said out loud, as in order-service's clients.
 *
 * <p>No redirects are followed: a {@code 302} from a service is the client's to follow, not the gateway's.
 */
@Configuration(proxyBeanMethods = false)
public class GatewayHttpClient {

    @Bean
    ClientHttpRequestFactory gatewayRequestFactory(GatewayProperties properties) {
        return ClientHttpRequestFactoryBuilder.jdk()
                .withHttpClientCustomizer(client -> client.version(HttpClient.Version.HTTP_1_1)
                        .followRedirects(HttpClient.Redirect.NEVER))
                .build(HttpClientSettings.defaults()
                        .withTimeouts(properties.connectTimeout(), properties.readTimeout()));
    }
}
