package com.shopcentral.shared.http;

import java.util.Map;
import java.util.Optional;

import com.shopcentral.shared.domain.InvalidRequestException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** One HTTP request, as a handler sees it. */
public final class Request {

    private final String path;
    private final Map<String, String> pathParams;
    private final Map<String, String> queryParams;
    private final byte[] body;
    private final JsonMapper json;

    Request(String path, Map<String, String> pathParams, Map<String, String> queryParams, byte[] body,
            JsonMapper json) {
        this.path = path;
        this.pathParams = pathParams;
        this.queryParams = queryParams;
        this.body = body;
        this.json = json;
    }

    public String path() {
        return path;
    }

    public String pathParam(String name) {
        return pathParams.get(name);
    }

    public Optional<String> queryParam(String name) {
        return Optional.ofNullable(queryParams.get(name)).filter(value -> !value.isBlank());
    }

    /** The JSON body as {@code type}; a missing or malformed body is the caller's mistake. */
    public <T> T body(Class<T> type) {
        if (body.length == 0) {
            throw new InvalidRequestException("A JSON request body is required");
        }
        try {
            return json.readValue(body, type);
        } catch (JacksonException e) {
            throw new InvalidRequestException("The request body is not valid JSON for this route: "
                    + e.getOriginalMessage());
        }
    }
}
