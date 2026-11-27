package com.shopcentral.shared.http;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whole HTTP layer, on the JDK's own {@link HttpServer}: a table of routes, path templates such as
 * {@code /api/products/{key}}, JSON in and out, and errors as problem documents.
 */
public final class HttpApi {

    private static final Logger log = LoggerFactory.getLogger(HttpApi.class);
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^/}]+)}");

    private record Route(String method, String template, Pattern pattern, List<String> names, Handler handler) {
    }

    private final int configuredPort;
    private final JsonMapper json;
    private final List<Route> routes = new ArrayList<>();
    private HttpServer server;
    private ExecutorService workers;

    public HttpApi(int port, JsonMapper json) {
        this.configuredPort = port;
        this.json = json;
    }

    public void get(String template, Handler handler) {
        add("GET", template, handler);
    }

    public void post(String template, Handler handler) {
        add("POST", template, handler);
    }

    public void put(String template, Handler handler) {
        add("PUT", template, handler);
    }

    public void delete(String template, Handler handler) {
        add("DELETE", template, handler);
    }

    private void add(String method, String template, Handler handler) {
        List<String> names = new ArrayList<>();
        Matcher placeholders = PLACEHOLDER.matcher(template);
        while (placeholders.find()) {
            names.add(placeholders.group(1));
        }
        Pattern pattern = Pattern.compile(placeholders.replaceAll("([^/]+)"));
        routes.add(new Route(method, template, pattern, names, handler));
    }

    /** The routes as {@code "GET /api/stores"} lines, in the order they were registered. */
    public List<String> routes() {
        return routes.stream().map(route -> route.method() + " " + route.template()).toList();
    }

    public void start() {
        try {
            server = HttpServer.create(new InetSocketAddress(configuredPort), 0);
        } catch (IOException e) {
            throw new UncheckedIOException("Port " + configuredPort + " cannot be opened", e);
        }
        workers = Executors.newFixedThreadPool(8);
        server.setExecutor(workers);
        server.createContext("/", this::dispatch);
        server.start();
        log.info("ShopCentral is listening on port {} with {} routes", port(), routes.size());
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            workers.shutdown();
            log.info("ShopCentral stopped listening on port {}", port());
            server = null;
        }
    }

    public boolean isRunning() {
        return server != null;
    }

    /** The port the server is bound to; with a configured port of 0 the operating system picks a free one. */
    public int port() {
        return server == null ? configuredPort : server.getAddress().getPort();
    }

    private void dispatch(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        Response response;
        try {
            response = handle(exchange, path);
        } catch (Exception e) {
            response = ProblemTranslator.translate(e, path);
        }
        write(exchange, response);
    }

    private Response handle(HttpExchange exchange, String path) throws Exception {
        boolean pathKnown = false;
        for (Route route : routes) {
            Matcher matcher = route.pattern().matcher(path);
            if (!matcher.matches()) {
                continue;
            }
            pathKnown = true;
            if (!route.method().equals(exchange.getRequestMethod())) {
                continue;
            }
            Map<String, String> pathParams = new HashMap<>();
            for (int i = 0; i < route.names().size(); i++) {
                pathParams.put(route.names().get(i), decode(matcher.group(i + 1)));
            }
            byte[] body = exchange.getRequestBody().readAllBytes();
            return route.handler().handle(new Request(path, pathParams, query(exchange), body, json));
        }
        return pathKnown
                ? ProblemTranslator.problem(405, "Method Not Allowed",
                        exchange.getRequestMethod() + " is not supported here", path)
                : ProblemTranslator.problem(404, "Not Found", "No route for " + path, path);
    }

    private static Map<String, String> query(HttpExchange exchange) {
        Map<String, String> params = new HashMap<>();
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw != null) {
            for (String pair : raw.split("&")) {
                int equals = pair.indexOf('=');
                if (equals > 0) {
                    params.put(decode(pair.substring(0, equals)), decode(pair.substring(equals + 1)));
                }
            }
        }
        return params;
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private void write(HttpExchange exchange, Response response) throws IOException {
        response.headers().forEach(exchange.getResponseHeaders()::set);
        if (response.body() == null) {
            exchange.sendResponseHeaders(response.status(), -1);
            exchange.close();
            return;
        }
        byte[] bytes = json.writeValueAsBytes(response.body());
        if (!response.headers().containsKey("Content-Type")) {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
        }
        exchange.sendResponseHeaders(response.status(), bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
