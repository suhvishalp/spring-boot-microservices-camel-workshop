package com.shopcentral.starter;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.env.Environment;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Says in every answer which instance gave it: {@code X-Served-By: catalog-service:8081}. With one instance per
 * service nobody needs it. With two behind a load balancer it is the only way a caller can tell them apart.
 */
public class ServedByFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Served-By";

    private final Environment environment;

    public ServedByFilter(Environment environment) {
        this.environment = environment;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // local.server.port is the port the server really listens on; it is only known once it has started.
        String port = environment.getProperty("local.server.port", environment.getProperty("server.port", "?"));
        response.setHeader(HEADER, environment.getProperty("spring.application.name", "application") + ":" + port);
        chain.doFilter(request, response);
    }
}
