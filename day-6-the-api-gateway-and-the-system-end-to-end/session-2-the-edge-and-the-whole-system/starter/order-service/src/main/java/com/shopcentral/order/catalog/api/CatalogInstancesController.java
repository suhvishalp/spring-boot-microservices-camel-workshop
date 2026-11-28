package com.shopcentral.order.catalog.api;

import java.util.ArrayList;
import java.util.List;

import com.shopcentral.order.catalog.infrastructure.CatalogFeignClient;
import com.shopcentral.order.catalog.infrastructure.CatalogHttpApi;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * A window onto the load balancer: calls catalog-service a number of times and says which instance answered
 * each call. Not part of the shop; it is here to make visible what is otherwise only a line in a log.
 */
@RestController
public class CatalogInstancesController {

    /**
     * @param servedBy per call, the instance that answered ({@code catalog-service:8081}), or why none did
     */
    public record Answer(String client, int calls, List<String> servedBy, long failed) {
    }

    private final CatalogHttpApi httpExchange;
    private final CatalogFeignClient feign;

    public CatalogInstancesController(CatalogHttpApi httpExchange, CatalogFeignClient feign) {
        this.httpExchange = httpExchange;
        this.feign = feign;
    }

    /**
     * @param client {@code http-exchange} (the {@code @LoadBalanced RestClient} behind the interface) or
     *               {@code feign}
     */
    @GetMapping("/api/diagnostics/catalog-instances")
    public Answer catalogInstances(@RequestParam(defaultValue = "6") @Min(1) @Max(100) int calls,
                                   @RequestParam(defaultValue = "http-exchange") String client) {
        List<String> servedBy = new ArrayList<>();
        for (int call = 0; call < calls; call++) {
            try {
                ResponseEntity<?> answer = client.equals("feign") ? feign.variantWithHeaders("KURTA-M")
                        : httpExchange.variantWithHeaders("KURTA-M");
                servedBy.add(String.valueOf(answer.getHeaders().getFirst("X-Served-By")));
            } catch (RuntimeException failure) {
                // The call went to an instance that is not there any more, or there is none at all.
                servedBy.add("FAILED: " + failure.getClass().getSimpleName());
            }
        }
        return new Answer(client, calls, servedBy, servedBy.stream().filter(by -> by.startsWith("FAILED")).count());
    }
}
