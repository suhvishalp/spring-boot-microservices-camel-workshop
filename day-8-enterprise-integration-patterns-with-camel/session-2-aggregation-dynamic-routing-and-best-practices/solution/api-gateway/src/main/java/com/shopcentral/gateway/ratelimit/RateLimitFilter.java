package com.shopcentral.gateway.ratelimit;

import java.io.IOException;

import com.shopcentral.gateway.cors.EdgeCors;
import com.shopcentral.shared.domain.TooManyRequestsException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * D6-S2 Lab 2 · The rate limit in front of every route: one token per request to {@code /api/**} from the
 * client's bucket ({@link RedisRateLimiter}). An empty bucket is a {@code 429} with {@code Retry-After} in the
 * error contract, and the request reaches no service.
 *
 * <p><strong>Who is "the client".</strong> The address the connection comes from. In a classroom that is
 * {@code 127.0.0.1} for everybody on a machine, so a request may name itself with {@code X-Client-Id}, and
 * then has a bucket of its own. That header is a teaching aid: anybody can write any value into it, so as a
 * real limit it is worthless. A real key is something the client cannot choose: the authenticated user, an API
 * key that was checked, or the address as a trusted proxy reports it.
 *
 * <p>A servlet filter, after the CORS filter: a preflight was answered before it gets here and costs no token.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter implements Ordered {

    public static final String CLIENT_HEADER = "X-Client-Id";
    /** On every counted answer: the tokens left in the client's bucket. */
    public static final String REMAINING_HEADER = "X-RateLimit-Remaining";

    private final RedisRateLimiter limiter;
    private final HandlerExceptionResolver errors;

    public RateLimitFilter(RedisRateLimiter limiter,
                           @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors) {
        this.limiter = limiter;
        this.errors = errors;
    }

    @Override
    public int getOrder() {
        return EdgeCors.ORDER + 1;
    }

    /** Only the shop's API is limited; the gateway's own Actuator is not. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        RedisRateLimiter.Decision decision = limiter.tryTake(clientOf(request));
        if (decision.remaining() >= 0) {
            response.setHeader(REMAINING_HEADER, Long.toString(decision.remaining()));
        }
        if (decision.allowed()) {
            chain.doFilter(request, response);
            return;
        }
        // A filter is outside Spring MVC; handing the exception to MVC's resolver gives the same 429 problem
        // document, with Retry-After, as order-service's own rate limiter (D5-S1).
        errors.resolveException(request, response, null, new TooManyRequestsException(
                "Too many requests from this client; try again shortly", decision.retryAfter()));
    }

    static String clientOf(HttpServletRequest request) {
        String named = request.getHeader(CLIENT_HEADER);
        return named != null && named.matches("[A-Za-z0-9._-]{1,64}") ? "client:" + named
                : "address:" + request.getRemoteAddr();
    }
}
