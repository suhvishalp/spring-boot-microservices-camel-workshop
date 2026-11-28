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

    // TODO(lab-2.4): only the shop's API is limited, not the gateway's own Actuator: override
    //  shouldNotFilter so that a request whose path does not start with /api/ is left alone.

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // TODO(lab-2.5): take a token for clientOf(request). Put the tokens that are left on the answer
        //  (REMAINING_HEADER) when the request was counted. Allowed: on to the chain. Refused: hand a
        //  TooManyRequestsException to the resolver "errors", which writes the 429 problem document.
        chain.doFilter(request, response);
    }

    static String clientOf(HttpServletRequest request) {
        // TODO(lab-2.6): a request that names itself with X-Client-Id (letters, digits, dot, underscore and
        //  hyphen, at most 64) is "client:<name>"; every other request is "address:<its remote address>".
        return "address:" + request.getRemoteAddr();
    }
}
