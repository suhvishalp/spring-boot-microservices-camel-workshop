package com.shopcentral.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A small HTTP client for the tests of this module, and what they read from the server's answers. */
final class Json {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    private Json() {
    }

    static JsonNode get(int port, String path) {
        return MAPPER.readTree(text(port, path).body());
    }

    static HttpResponse<String> text(int port, String path) {
        return send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build());
    }

    /** {@code POST /encrypt} and {@code /decrypt} take the value as the body, as text. */
    static HttpResponse<String> post(int port, String path, String body) {
        return send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "text/plain").POST(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    /** The names of the property sources of an answer of {@code GET /{application}/{profile}}, file names only. */
    static List<String> files(JsonNode environment) {
        List<String> names = new ArrayList<>();
        for (JsonNode source : environment.get("propertySources")) {
            String name = source.get("name").asString();
            names.add(name.substring(name.lastIndexOf('/') + 1));
        }
        return names;
    }

    /** The value of a property in the first (most specific) source that has it, or {@code null}. */
    static String property(JsonNode environment, String key) {
        for (JsonNode source : environment.get("propertySources")) {
            JsonNode value = source.get("source").get(key);
            if (value != null) {
                return value.asString();
            }
        }
        return null;
    }

    private static HttpResponse<String> send(HttpRequest request) {
        try {
            return CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
