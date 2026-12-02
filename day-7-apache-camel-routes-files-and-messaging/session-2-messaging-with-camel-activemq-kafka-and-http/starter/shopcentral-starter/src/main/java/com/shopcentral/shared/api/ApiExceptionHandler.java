package com.shopcentral.shared.api;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import com.shopcentral.shared.domain.ConflictException;
import com.shopcentral.shared.domain.InvalidRequestException;
import com.shopcentral.shared.domain.NotFoundException;
import com.shopcentral.shared.domain.TooManyRequestsException;
import com.shopcentral.shared.domain.UpstreamException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * The one error contract of the API. Whatever goes wrong, the answer is {@code application/problem+json}
 * (RFC 9457) with the same members:
 *
 * <pre>
 * type       a URI that names the kind of problem; clients switch on this, never on the text
 * title      the kind of problem in words
 * status     the HTTP status again
 * detail     what went wrong this time
 * instance   the path that was asked for
 * requestId  the X-Request-Id of the request, to find it in the logs
 * errors     only for "validation": one entry per rejected field
 * </pre>
 *
 * <p>The base class turns Spring MVC's own exceptions (no such route, wrong method, unreadable body, ...) into
 * problem documents; {@link #handleExceptionInternal} is the one door they all leave through, so that is where
 * the contract is completed. Our own exceptions are handled below and leave through the same door.
 *
 * <p>It lives in {@code shopcentral-starter}: every service answers errors the same way by having the starter on
 * its classpath. {@code ShopCentralAutoConfiguration} registers it; it is not found by scanning.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    /** One rejected field or parameter. */
    public record FieldProblem(String field, String message) {
    }

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    private static final String TYPE_BASE = "https://api.shopcentral.example/problems/";

    @ExceptionHandler(NotFoundException.class)
    ResponseEntity<Object> notFound(NotFoundException exception, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, "not-found", exception.getMessage(), exception, request);
    }

    @ExceptionHandler(ConflictException.class)
    ResponseEntity<Object> conflict(ConflictException exception, WebRequest request) {
        return problem(HttpStatus.CONFLICT, "conflict", exception.getMessage(), exception, request);
    }

    @ExceptionHandler(InvalidRequestException.class)
    ResponseEntity<Object> invalid(InvalidRequestException exception, WebRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "invalid-request", exception.getMessage(), exception, request);
    }

    /**
     * Another service did not answer, or answered with something we cannot use: 502, 503 or 504, never 500.
     * The caller learns which service it was, not what its answer looked like, and, when we know it, how long
     * to wait before trying again ({@code Retry-After}, in seconds).
     */
    @ExceptionHandler(UpstreamException.class)
    public ResponseEntity<Object> upstream(UpstreamException exception, WebRequest request) {
        log.warn("{} failed: {}", exception.service(), exception.getMessage());
        ResponseEntity<Object> response = problem(exception.status(), "upstream-failure", exception.getMessage(),
                exception, request, retryAfter(exception.retryAfter()));
        if (response != null && response.getBody() instanceof ProblemDetail problem) {
            problem.setProperty("service", exception.service());
        }
        return response;
    }

    /** The caller asks too often: 429, and when to come back. */
    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<Object> tooManyRequests(TooManyRequestsException exception, WebRequest request) {
        return problem(HttpStatus.TOO_MANY_REQUESTS, "too-many-requests", exception.getMessage(), exception,
                request, retryAfter(exception.retryAfter()));
    }

    /** Everything nobody thought of: logged with its stack trace, answered without any of it. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpected(Exception exception, WebRequest request) {
        log.error("Unexpected failure", exception);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "Something went wrong on our side",
                exception, request);
    }

    /** {@code @Valid} on a request body failed. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldProblem> errors = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldProblem(error.getField(), error.getDefaultMessage()))
                .sorted(java.util.Comparator.comparing(FieldProblem::field))
                .toList();
        return validation(errors, exception, request);
    }

    // A constraint on a request parameter failed (size=0).
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException exception, HttpHeaders headers, HttpStatusCode status,
            WebRequest request) {
        List<FieldProblem> errors = exception.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> new FieldProblem(result.getMethodParameter().getParameterName(),
                                error.getDefaultMessage())))
                .toList();
        return validation(errors, exception, request);
    }

    // The body is missing or cannot be parsed. The parser's own words stay in the log.
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "malformed-body",
                "The request body is missing or is not valid JSON for this route", exception, request);
    }

    /** The one door: every problem document passes here and is completed to the contract. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(exception, body, headers, status, request);
        if (response != null && response.getBody() instanceof ProblemDetail problem) {
            if (problem.getType() == null || "about:blank".equals(problem.getType().toString())) {
                problem.setType(URI.create(TYPE_BASE + slug(problem.getTitle())));
            }
            if (request instanceof ServletWebRequest servlet) {
                HttpServletRequest http = servlet.getRequest();
                problem.setInstance(URI.create(http.getRequestURI()));
            }
            problem.setProperty("requestId", MDC.get("requestId"));
        }
        return response;
    }

    private ResponseEntity<Object> validation(List<FieldProblem> errors, Exception exception, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                errors.size() == 1 ? "1 field is not valid" : errors.size() + " fields are not valid");
        problem.setType(URI.create(TYPE_BASE + "validation"));
        problem.setTitle("Validation failed");
        problem.setProperty("errors", errors);
        return handleExceptionInternal(exception, problem, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
    }

    protected ResponseEntity<Object> problem(HttpStatus status, String type, String detail, Exception exception,
                                           WebRequest request) {
        return problem(status, type, detail, exception, request, new HttpHeaders());
    }

    protected ResponseEntity<Object> problem(HttpStatus status, String type, String detail, Exception exception,
                                           WebRequest request, HttpHeaders headers) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(TYPE_BASE + type));
        return handleExceptionInternal(exception, problem, headers, status, request);
    }

    /** {@code Retry-After} in whole seconds, at least one; no header when there is nothing to say. */
    private static HttpHeaders retryAfter(Duration wait) {
        HttpHeaders headers = new HttpHeaders();
        if (wait != null) {
            headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, (wait.toMillis() + 999) / 1000)));
        }
        return headers;
    }

    /** "Method Not Allowed" becomes "method-not-allowed". */
    private static String slug(String title) {
        return title == null ? "error" : title.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
    }
}
