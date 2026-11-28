package com.shopcentral.order.catalog.infrastructure;

import java.io.IOException;
import java.io.InputStream;

import com.shopcentral.shared.domain.ConflictException;
import com.shopcentral.shared.domain.NotFoundException;
import com.shopcentral.shared.domain.UpstreamException;
import feign.codec.ErrorDecoder;
import org.springframework.context.annotation.Bean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What is special about the Feign client for the catalogue: its error mapping. Feign's default turns every
 * error status into a {@code FeignException}; an {@code ErrorDecoder} turns it into what the error contract
 * knows instead, the same table as {@code UpstreamErrors}.
 *
 * <p>Like a load-balancer rule, this is not a {@code @Configuration}: Feign loads it into the context of the
 * one client that names it.
 */
public class CatalogFeignConfiguration {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Bean
    ErrorDecoder catalogErrorDecoder() {
        return (methodKey, response) -> {
            String detail = null;
            if (response.body() != null) {
                try (InputStream body = response.body().asInputStream()) {
                    JsonNode problem = JSON.readTree(body);
                    detail = problem != null && problem.hasNonNull("detail") ? problem.get("detail").asString() : null;
                } catch (IOException | RuntimeException e) {
                    // not a problem document: the status has to do
                }
            }
            return switch (response.status()) {
                case 404 -> new NotFoundException(detail != null ? detail : "catalog-service did not find it");
                case 409 -> new ConflictException(detail != null ? detail : "catalog-service reported a conflict");
                // The load balancer answers 503 itself when the registry has no instance of the service.
                case 503 -> UpstreamException.unreachable(CatalogClientConfiguration.SERVICE, null);
                default -> UpstreamException.badAnswer(CatalogClientConfiguration.SERVICE, response.status());
            };
        };
    }
}
