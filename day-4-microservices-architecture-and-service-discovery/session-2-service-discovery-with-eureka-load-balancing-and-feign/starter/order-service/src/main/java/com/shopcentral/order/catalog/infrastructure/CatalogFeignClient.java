package com.shopcentral.order.catalog.infrastructure;

import com.shopcentral.order.catalog.domain.SkuInfo;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * The same call as {@link CatalogHttpApi#variant}, with OpenFeign. Compare the two:
 *
 * <pre>
 *                      {@literal @}HttpExchange (Spring Framework)        {@literal @}FeignClient (Spring Cloud OpenFeign)
 * annotations          {@literal @}GetExchange                            {@literal @}GetMapping, the controller's own
 * who makes the proxy  HttpServiceProxyFactory, in a {@literal @}Bean      {@literal @}EnableFeignClients finds the interface
 * where the service is the base URL of the RestClient behind it  name = "catalog-service", nothing else
 * load balancing       a {@literal @}LoadBalanced RestClient.Builder       built in
 * </pre>
 *
 * {@code name} is the service's name in the registry. There is no URL anywhere: Feign asks the load balancer
 * for an instance of that name for every call. That is "service discovery with Feign".
 */
// TODO(lab-4.2) @FeignClient with the service's name and CatalogFeignConfiguration, and a mapping on each method
public interface CatalogFeignClient {

    SkuInfo variant(String sku);

    ResponseEntity<SkuInfo> variantWithHeaders(String sku);
}
