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
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

/**
 * The {@link StoreLookup} port, answered by catalog-service through a {@code RestTemplate}.
 *
 * <p><strong>Kept on purpose.</strong> {@code RestTemplate} is what most Spring code written before 2023 uses,
 * and it is what you will read in existing systems. New code uses {@code RestClient} (the same machinery behind
 * a fluent API) or an {@code @HttpExchange} interface; compare this class with {@code RestClientPricing} and
 * {@code CatalogHttpApi}. {@code RestTemplate} was "in maintenance mode" for years, fixes and no features; from
 * Spring Framework 7.1 it is deprecated and marked for removal, which is why the compiler warns about this
 * class. The warning is the migration list of an existing system, and this is the one entry we keep.
 */
// TODO(lab-3.5) delete StandInStoreLookup, then make this class the StoreLookup bean: @Component
public class RestTemplateStoreLookup implements StoreLookup {

    private final RestTemplate catalog;

    public RestTemplateStoreLookup(RestTemplate catalogRestTemplate) {
        this.catalog = catalogRestTemplate;
    }

    @Override
    public StoreInfo find(String storeKey) {
        try {
            // TODO(lab-3.6) say what we can read: an Accept header needs exchange(), the long form
            return catalog.getForObject("/api/stores/{key}", StoreInfo.class, storeKey);
        } catch (ResourceAccessException e) {
            throw UpstreamErrors.ofFailure(CatalogClientConfiguration.SERVICE, e);
        }
    }
}
