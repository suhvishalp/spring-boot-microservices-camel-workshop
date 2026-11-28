package com.shopcentral.order.catalog.infrastructure;

import com.shopcentral.order.shared.infrastructure.ClientProperties;
import com.shopcentral.order.shared.infrastructure.UpstreamErrors;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.ResponseErrorHandler;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/** The two HTTP clients for catalog-service: the declarative one, and the {@code RestTemplate} kept from before. */
@Configuration
public class CatalogClientConfiguration {

    public static final String SERVICE = "catalog-service";

    /**
     * The proxy behind {@link CatalogHttpApi}. It needs something that can send requests: a {@code RestClient}
     * with the base URL, the timeouts and the error mapping. The interface itself stays free of all three.
     *
     * <p>From D4-S2 the builder that is injected is the {@code @LoadBalanced} one of
     * {@code LoadBalancingConfiguration}, and the base URL is {@code http://catalog-service}: a name.
     */
    @Bean
    public CatalogHttpApi catalogHttpApi(RestClient.Builder builder, ClientProperties clients) {
        RestClient restClient = builder
                .baseUrl(clients.catalog().baseUrl())
                // TODO(lab-2.2) ask for the timeouts of this service, not for the defaults
                .requestFactory(clients.requestFactory())
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
                    throw UpstreamErrors.ofResponse(SERVICE, response);
                })
                .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
                .createClient(CatalogHttpApi.class);
    }

    /**
     * A {@code RestTemplate}, as most existing code bases have them. {@code RestTemplateBuilder} is Boot's:
     * it applies the message converters and customizers of the application; a bare {@code new RestTemplate()}
     * gets none of them, and no timeouts at all.
     */
    @Bean
    @LoadBalanced        // from D4-S2: "catalog-service" in the root URI is a name, resolved for every request
    public RestTemplate catalogRestTemplate(RestTemplateBuilder builder, ClientProperties clients) {
        return builder
                .rootUri(clients.catalog().baseUrl())
                // TODO(lab-2.2) ask for the timeouts of this service, not for the defaults
                .requestFactory(clients::requestFactory)       // the timeouts are in there
                .errorHandler(new ResponseErrorHandler() {
                    @Override
                    public boolean hasError(ClientHttpResponse response) throws java.io.IOException {
                        return response.getStatusCode().isError();
                    }

                    @Override
                    public void handleError(java.net.URI url, org.springframework.http.HttpMethod method,
                                            ClientHttpResponse response) throws java.io.IOException {
                        throw UpstreamErrors.ofResponse(SERVICE, response);
                    }
                })
                .build();
    }
}
