package com.shopcentral.order.catalog.infrastructure;

import com.shopcentral.order.catalog.domain.SkuInfo;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * catalog-service's API, the part order-service uses, as a Java interface. Nobody implements it: Spring makes a
 * proxy that turns each method call into an HTTP request ({@code HttpServiceProxyFactory}). The annotations
 * mirror the ones on a controller: {@code @GetExchange} here, {@code @GetMapping} over there.
 */
// TODO(lab-4.2) every request of this interface starts with /api and accepts JSON: @HttpExchange
public interface CatalogHttpApi {

    // TODO(lab-4.2) GET /variants/{sku}, the argument in the path: @GetExchange and @PathVariable
    SkuInfo variant(String sku);
}
