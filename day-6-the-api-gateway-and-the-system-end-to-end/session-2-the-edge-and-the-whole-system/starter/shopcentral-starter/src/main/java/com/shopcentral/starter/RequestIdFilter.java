package com.shopcentral.starter;

import java.io.IOException;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gives every request an id: the caller's, if it sent a usable one, otherwise a new one. The id is answered in
 * the same header and put into the logging context as {@code requestId}, so every log line of the request can
 * show it.
 *
 * <p>It is {@link Ordered}, and early: every other filter of the application runs inside it, so their log lines
 * carry the id too. Without an order, Spring Boot is free to put a service's own filter in front of this one.
 */
public class RequestIdFilter extends OncePerRequestFilter implements Ordered {

    /** Early, with room in front for the few things that must come first. */
    public static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 10;

    /** The key in the logging context (MDC). */
    public static final String MDC_KEY = "requestId";

    private static final Pattern USABLE = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    /** One line per request, under a name of its own so that it can be switched off or sent elsewhere. */
    private static final Logger requests = LoggerFactory.getLogger("http.requests");

    private final String header;
    private final RequestIdGenerator generator;
    private final boolean logRequests;

    public RequestIdFilter(String header, RequestIdGenerator generator) {
        this(header, generator, false);
    }

    /**
     * @param logRequests whether to write one log line when a request has been answered: method, path, status
     *                    and time. With the request id in front, that line is the service's entry in the
     *                    trace of a request that crosses several services.
     */
    public RequestIdFilter(String header, RequestIdGenerator generator, boolean logRequests) {
        this.header = header;
        this.generator = generator;
        this.logRequests = logRequests;
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String given = request.getHeader(header);
        String requestId = given != null && USABLE.matcher(given).matches() ? given : generator.next();
        MDC.put(MDC_KEY, requestId);
        response.setHeader(header, requestId);
        long started = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            if (logRequests && !request.getRequestURI().startsWith("/actuator")) {
                requests.info("{} {} -> {} ({} ms)", request.getMethod(), request.getRequestURI(),
                        response.getStatus(), (System.nanoTime() - started) / 1_000_000);
            }
            MDC.remove(MDC_KEY);
        }
    }
}
