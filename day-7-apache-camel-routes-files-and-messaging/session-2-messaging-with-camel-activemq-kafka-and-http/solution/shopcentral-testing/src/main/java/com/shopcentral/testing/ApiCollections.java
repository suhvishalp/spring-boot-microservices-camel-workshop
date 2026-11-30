package com.shopcentral.testing;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.HandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The requests of a service's {@code .http} files and of its folder in the Postman collection, and the question
 * every service's {@code ApiCollectionsTest} asks about them: does the service have a handler for each?
 */
public final class ApiCollections {

    /** One request: where it was written down, and what it asks for. */
    public record Call(String source, String method, String path) {
    }

    /** The Postman collection of the whole system, seen from a module folder. */
    public static final Path COLLECTION = Path.of("../postman/ShopCentral.postman_collection.json");

    private static final Pattern REQUEST_LINE = Pattern.compile("^(GET|POST|PUT|DELETE) \\{\\{host}}(/[^\\s?]*)");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ApiCollections() {
    }

    /** Every request in the top-level folder of the collection that is named after the service. */
    public static List<Call> ofPostmanFolder(String service) {
        List<Call> calls = new ArrayList<>();
        for (JsonNode folder : JSON.readTree(COLLECTION.toFile()).get("item")) {
            if (folder.get("name").asString().equals(service)) {
                collect(folder.get("item"), service, calls);
            }
        }
        return calls;
    }

    /**
     * Every request line of the {@code .http} files in the module's {@code http/} folder that is sent to
     * {@code {{host}}}, the service itself; a file may also look at another service through another variable.
     */
    public static List<Call> ofHttpFiles() {
        List<Call> calls = new ArrayList<>();
        try (Stream<Path> files = Files.list(Path.of("http"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".http")).sorted().toList()) {
                for (String line : Files.readAllLines(file)) {
                    Matcher matcher = REQUEST_LINE.matcher(line);
                    if (matcher.find()) {
                        calls.add(new Call(file.getFileName().toString(), matcher.group(1), matcher.group(2)));
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return calls;
    }

    /** The calls no handler mapping has a handler method for: the controllers' mapping, or Actuator's. */
    public static List<Call> withoutAHandler(List<Call> calls, List<HandlerMapping> handlerMappings) {
        return calls.stream().filter(call -> handlerOf(call, handlerMappings) == null).toList();
    }

    private static void collect(JsonNode items, String folder, List<Call> calls) {
        for (JsonNode item : items) {
            if (item.has("item")) {
                collect(item.get("item"), folder + " / " + item.get("name").asString(), calls);
            } else {
                JsonNode request = item.get("request");
                String path = "/" + String.join("/", request.get("url").get("path").valueStream()
                        .map(JsonNode::asString).map(segment -> segment.replaceAll("\\{\\{\\w+}}", "x")).toList());
                calls.add(new Call(folder + " / " + item.get("name").asString(),
                        request.get("method").asString(), path));
            }
        }
    }

    private static HandlerMethod handlerOf(Call call, List<HandlerMapping> handlerMappings) {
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
