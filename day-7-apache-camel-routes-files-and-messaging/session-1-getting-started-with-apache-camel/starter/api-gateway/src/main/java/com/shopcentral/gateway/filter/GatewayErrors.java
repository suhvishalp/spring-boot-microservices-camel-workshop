package com.shopcentral.gateway.filter;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;

import com.shopcentral.shared.api.ApiExceptionHandler;
import com.shopcentral.shared.domain.UpstreamException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.cloud.gateway.server.mvc.common.MvcUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.context.request.WebRequest;

/**
 * What the gateway answers when it could not forward. A service's own answer, whatever its status, is passed
 * on as it is; this is about the cases without an answer:
 *
 * <pre>
 * no instance of the service in the registry     503   lb:// had nobody to send it to
 * the connection was refused                     503
 * no answer within the gateway's read timeout    504
 * </pre>
 *
 * All three in the error contract of every service ({@code type …/problems/upstream-failure}, a
 * {@code service} member with the route's id), because the gateway has the same starter. Without this class
 * each of them would be a 500.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GatewayErrors {

    private final ApiExceptionHandler contract;

    public GatewayErrors(ApiExceptionHandler contract) {
        this.contract = contract;
    }

    /** Refused, or too slow. */
    @ExceptionHandler(ResourceAccessException.class)
    ResponseEntity<Object> noAnswer(ResourceAccessException failure, WebRequest request, HttpServletRequest http) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if ((cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException)
                    && !String.valueOf(cause.getMessage()).toLowerCase().contains("connect")) {
                return contract.upstream(UpstreamException.timeout(route(http), null), request);
            }
        }
        return contract.upstream(UpstreamException.unreachable(route(http), null), request);
    }

    /**
     * {@code lb://} found no instance: the load balancer filter says so with an exception that carries a 503
     * ("Unable to find instance for inventory-service"). Anything else of that type is not ours to explain.
     */
    @ExceptionHandler(HttpServerErrorException.class)
    ResponseEntity<Object> noInstance(HttpServerErrorException failure, WebRequest request, HttpServletRequest http)
            throws Exception {
        if (failure.getStatusCode().value() == HttpStatus.SERVICE_UNAVAILABLE.value()) {
            return contract.upstream(UpstreamException.unreachable(route(http), null), request);
        }
        throw failure;
    }

    /** The id of the route that took the request: the name by which the gateway knows the service. */
    private static String route(HttpServletRequest request) {
        Object route = request.getAttribute(MvcUtils.GATEWAY_ROUTE_ID_ATTR);
        return route != null ? route.toString() : "the service";
    }
}
