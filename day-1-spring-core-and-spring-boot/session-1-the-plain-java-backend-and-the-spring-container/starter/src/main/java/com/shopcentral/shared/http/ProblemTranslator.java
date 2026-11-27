package com.shopcentral.shared.http;

import java.util.LinkedHashMap;
import java.util.Map;

import com.shopcentral.shared.domain.InvalidRequestException;
import com.shopcentral.shared.domain.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Turns an exception into an {@code application/problem+json} answer (RFC 9457), by hand. */
final class ProblemTranslator {

    private static final Logger log = LoggerFactory.getLogger(ProblemTranslator.class);

    private ProblemTranslator() {
    }

    static Response translate(Exception exception, String path) {
        if (exception instanceof NotFoundException) {
            return problem(404, "Not Found", exception.getMessage(), path);
        }
        if (exception instanceof InvalidRequestException) {
            return problem(400, "Bad Request", exception.getMessage(), path);
        }
        log.error("Unexpected failure on {}", path, exception);
        return problem(500, "Internal Server Error", "Something went wrong on our side", path);
    }

    static Response problem(int status, String title, String detail, String path) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", title);
        body.put("status", status);
        body.put("detail", detail);
        body.put("instance", path);
        return new Response(status, body, Map.of("Content-Type", "application/problem+json"));
    }
}
