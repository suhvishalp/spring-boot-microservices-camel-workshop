package com.shopcentral.catalog.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.util.List;

import com.shopcentral.catalog.testing.CatalogServiceTest;
import com.shopcentral.testing.ApiCollections;
import com.shopcentral.testing.ApiCollections.Call;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.servlet.HandlerMapping;

/**
 * D2-S1 Lab 5 · testing with Postman and {@code .http} files. The collection and the request files are part of
 * the code base: this test fails when one of them names a route the service does not have. From D3-S2 every
 * service has its own {@code http/} folder and its own folder in the one Postman collection.
 */
@CatalogServiceTest
class ApiCollectionsTest {

    /** Every handler mapping: the controllers' and the Actuator endpoints' own. */
    @Autowired
    List<HandlerMapping> handlerMappings;

    @Test
    void everyRequestOfThePostmanFolderHasAControllerMethod() {
        List<Call> calls = ApiCollections.ofPostmanFolder("catalog-service");
        calls.removeIf(call -> call.path().equals("/actuator/env"));      // there to show a 404

        assertThat(calls).hasSizeGreaterThanOrEqualTo(20);
        assertThat(ApiCollections.withoutAHandler(calls, handlerMappings)).isEmpty();
    }

    @Test
    void theCollectionChecksItsAnswers() throws Exception {
        assertThat(calls("catalog-service")).anyMatch(source -> source.contains("/ Products /"))
                .anyMatch(source -> source.contains("/ Supplier feed /"))
                .anyMatch(source -> source.contains("/ System /"));
        assertThat(Files.readString(ApiCollections.COLLECTION)).contains("{{catalogUrl}}",
                "pm.response.to.have.status(201)", "pm.response.to.have.status(204)",
                "pm.response.to.have.status(409)");
    }

    @Test
    void everyRequestOfTheHttpFilesHasAControllerMethod() {
        List<Call> calls = ApiCollections.ofHttpFiles();
        // Two requests are there to show a 404 for a route that does not exist.
        calls.removeIf(call -> call.path().equals("/api/nothing-here") || call.path().equals("/actuator/env"));

        assertThat(calls).extracting(Call::source)
                .contains("catalog.http", "products.http", "supplier-feed.http", "system.http");
        assertThat(ApiCollections.withoutAHandler(calls, handlerMappings)).isEmpty();
    }

    private static List<String> calls(String service) {
        return ApiCollections.ofPostmanFolder(service).stream().map(Call::source).toList();
    }
}
