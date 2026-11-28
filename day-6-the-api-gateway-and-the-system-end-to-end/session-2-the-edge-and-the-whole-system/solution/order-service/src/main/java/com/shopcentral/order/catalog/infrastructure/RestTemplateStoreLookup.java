package com.shopcentral.order.catalog.infrastructure;

import java.util.List;

import com.shopcentral.order.catalog.domain.StoreInfo;
import com.shopcentral.order.catalog.domain.StoreLookup;
import com.shopcentral.order.shared.infrastructure.UpstreamErrors;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

/**
 * The {@link StoreLookup} port, answered by catalog-service through a {@code RestTemplate}.
 *
 * <p><strong>Kept on purpose.</strong> {@code RestTemplate} is what most Spring code written before 2023 uses,
 * and it is what you will read in existing systems. New code uses {@code RestClient} (the same machinery behind
 * a fluent API) or an {@code @HttpExchange} interface; compare this class with {@code RestClientPricing} and
 * {@code CatalogHttpApi}. {@code RestTemplate} is deprecated for removal
 * ({@code @Deprecated(since = "7.1", forRemoval = true)} in this Spring version): the compiler warns here.
 */
@Component
public class RestTemplateStoreLookup implements StoreLookup {

    private final RestTemplate catalog;

    public RestTemplateStoreLookup(RestTemplate catalogRestTemplate) {
        this.catalog = catalogRestTemplate;
    }

    @Override
    @Retry(name = "catalog")     // a GET: asking twice is as good as asking once (D5-S1 Lab 3)
    public StoreInfo find(String storeKey) {
        // The short form is getForObject(url, type, uriVariables). exchange() is the long form, needed as soon
        // as a request has headers: here Accept, which tells the service what we can read.
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        try {
            ResponseEntity<StoreInfo> response = catalog.exchange("/api/stores/{key}", HttpMethod.GET,
                    new HttpEntity<>(headers), StoreInfo.class, storeKey);
            return response.getBody();
        } catch (ResourceAccessException e) {
            throw UpstreamErrors.ofFailure(CatalogClientConfiguration.SERVICE, e);
        }
    }
}
