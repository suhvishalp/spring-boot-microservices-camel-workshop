package com.shopcentral.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.shopcentral.testing.ShopCentralTest;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.HandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * D2-S1 Lab 5 · testing with Postman and {@code .http} files. The collection and the request files are part of
 * the code base: this test fails when one of them names a route the application does not have.
 */
@ShopCentralTest
class ApiCollectionsTest {

    static final Path COLLECTION = Path.of("../postman/ShopCentral.postman_collection.json");
    static final Path HTTP_FILES = Path.of("../http");
    static final Pattern REQUEST_LINE = Pattern.compile("^(GET|POST|PUT|DELETE) \\{\\{host}}(/[^\\s?]*)");

    record Call(String source, String method, String path) {
    }

    /** Every handler mapping: the controllers' and, from D3-S1, the Actuator endpoints' own. */
    @Autowired
    List<HandlerMapping> handlerMappings;
    @Autowired
    JsonMapper json;

    @Disabled("enable in Lab 4")
    @Test
    void everyRequestOfThePostmanCollectionHasAControllerMethod() throws Exception {
        List<Call> calls = new ArrayList<>();
        collect(json.readTree(COLLECTION.toFile()).get("item"), "", calls);

        calls.removeIf(call -> call.path().equals("/actuator/env"));      // there to show a 404
        assertThat(calls).hasSizeGreaterThanOrEqualTo(20);
        assertThat(calls).allSatisfy(call -> assertThat(handlerOf(call)).as(call.toString()).isNotNull());
    }

    @Test
    void theCollectionHasAFolderPerPartOfTheSystemAndChecksItsAnswers() throws Exception {
        JsonNode collection = json.readTree(COLLECTION.toFile());

        assertThat(collection.get("item").findValuesAsString("name"))
                .contains("Catalog", "Products", "Supplier feed", "Pricing", "Orders", "System");
        assertThat(collection.get("variable").findValuesAsString("key")).contains("baseUrl");
        assertThat(Files.readString(COLLECTION)).contains("pm.response.to.have.status(201)",
                "pm.response.to.have.status(204)", "pm.response.to.have.status(409)");
    }

    @Disabled("enable in Lab 4")
    @Test
    void everyRequestOfTheHttpFilesHasAControllerMethod() throws Exception {
        List<Call> calls = new ArrayList<>();
        try (Stream<Path> files = Files.list(HTTP_FILES)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".http")).sorted().toList()) {
                for (String line : Files.readAllLines(file)) {
                    Matcher matcher = REQUEST_LINE.matcher(line);
                    if (matcher.find()) {
                        calls.add(new Call(file.getFileName().toString(), matcher.group(1), matcher.group(2)));
                    }
                }
            }
        }
        // Two requests are there to show a 404 for a route that does not exist.
        calls.removeIf(call -> call.path().equals("/api/nothing-here") || call.path().equals("/actuator/env"));

        assertThat(calls).extracting(Call::source).contains("catalog.http", "products.http", "supplier-feed.http",
                "pricing.http", "orders.http", "system.http");
        assertThat(calls).allSatisfy(call -> assertThat(handlerOf(call)).as(call.toString()).isNotNull());
    }

    private void collect(JsonNode items, String folder, List<Call> calls) {
        for (JsonNode item : items) {
            if (item.has("item")) {
                collect(item.get("item"), item.get("name").asString(), calls);
            } else {
                JsonNode request = item.get("request");
                String path = "/" + String.join("/", request.get("url").get("path").valueStream()
                        .map(JsonNode::asString).map(segment -> segment.replaceAll("\\{\\{\\w+}}", "x")).toList());
                calls.add(new Call(folder + " / " + item.get("name").asString(),
                        request.get("method").asString(), path));
            }
        }
    }

    /** The controller method Spring MVC would call, or {@code null} when no mapping matches. */
    private HandlerMethod handlerOf(Call call) throws IOException {
        for (HandlerMapping mapping : handlerMappings) {
            try {
                MockHttpServletRequest request = new MockHttpServletRequest(call.method(), call.path());
                if (call.method().equals("POST") || call.method().equals("PUT")) {
                    request.setContentType("application/json");
                }
                HandlerExecutionChain chain = mapping.getHandler(request);
                if (chain != null && chain.getHandler() instanceof HandlerMethod method) {
                    return method;
                }
            } catch (Exception e) {
                // not this mapping
            }
        }
        return null;
    }
}
