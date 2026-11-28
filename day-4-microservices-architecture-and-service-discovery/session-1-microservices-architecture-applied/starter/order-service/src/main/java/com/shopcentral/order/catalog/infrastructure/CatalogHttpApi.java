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
@HttpExchange(url = "/api", accept = "application/json")
public interface CatalogHttpApi {

    @GetExchange("/variants/{sku}")
    SkuInfo variant(@PathVariable String sku);
}
