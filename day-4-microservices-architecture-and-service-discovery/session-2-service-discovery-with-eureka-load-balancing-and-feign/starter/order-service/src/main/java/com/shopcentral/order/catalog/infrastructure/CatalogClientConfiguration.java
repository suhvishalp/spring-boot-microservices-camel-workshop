package com.shopcentral.order.catalog.infrastructure;

import com.shopcentral.order.shared.infrastructure.ClientProperties;
import com.shopcentral.order.shared.infrastructure.UpstreamErrors;
import org.springframework.boot.restclient.RestTemplateBuilder;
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
     * <p>The builder that is injected is Spring Boot's until {@code LoadBalancingConfiguration} declares a
     * {@code @LoadBalanced} one; from then on the base URL can be {@code http://catalog-service}: a name.
     */
    @Bean
    public CatalogHttpApi catalogHttpApi(RestClient.Builder builder, ClientProperties clients) {
        RestClient restClient = builder
                .baseUrl(clients.catalog().baseUrl())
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
    // TODO(lab-3.2) @LoadBalanced, and its import: the root URI becomes a name, resolved for every request
    public RestTemplate catalogRestTemplate(RestTemplateBuilder builder, ClientProperties clients) {
        return builder
                .rootUri(clients.catalog().baseUrl())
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
