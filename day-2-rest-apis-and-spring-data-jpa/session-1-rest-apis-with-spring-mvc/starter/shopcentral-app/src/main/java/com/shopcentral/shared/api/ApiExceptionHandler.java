package com.shopcentral.shared.api;

import java.net.URI;
import java.util.List;

import com.shopcentral.shared.domain.ConflictException;
import com.shopcentral.shared.domain.InvalidRequestException;
import com.shopcentral.shared.domain.NotFoundException;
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
 * Our exceptions as problem documents ({@code application/problem+json}, RFC 9457). As it stands this is the
 * handler of Day 1: it knows our own exceptions and nothing else, and Spring MVC's own errors (no such route,
 * wrong method, unreadable body) are answered by another handler, Spring Boot's, in a slightly different shape.
 *
 * <p>Lab 4 turns it into the one error contract of the API. Whatever goes wrong, the answer then has the same
 * members:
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
 * <p>The imports that are not used yet are the ones Lab 4 needs.
 */
@RestControllerAdvice
// TODO(lab-4.4): extend ResponseEntityExceptionHandler, the base class that knows Spring MVC's own exceptions.
public class ApiExceptionHandler {

    /** One rejected field or parameter. */
    public record FieldProblem(String field, String message) {
    }

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    private static final String TYPE_BASE = "https://api.shopcentral.example/problems/";

    @ExceptionHandler(NotFoundException.class)
    ResponseEntity<Object> notFound(NotFoundException exception, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, "not-found", exception.getMessage(), exception, request);
    }

    // TODO(lab-3.5): a ConflictException is answered with 409, type "conflict".

    @ExceptionHandler(InvalidRequestException.class)
    ResponseEntity<Object> invalid(InvalidRequestException exception, WebRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "invalid-request", exception.getMessage(), exception, request);
    }

    // TODO(lab-4.4): the one door. Override handleExceptionInternal: every problem document passes there, so
    //                that is where it gets its type (when it has none), its instance and its requestId.

    private ResponseEntity<Object> problem(HttpStatus status, String type, String detail, Exception exception,
                                           WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        // TODO(lab-4.4): set the type (TYPE_BASE + type) and leave through handleExceptionInternal instead of
        //                the two lines below.
        problem.setInstance(URI.create(((ServletWebRequest) request).getRequest().getRequestURI()));
        return ResponseEntity.status(status).body(problem);
    }

    // TODO(lab-4.5): override handleMethodArgumentNotValid (@Valid on a request body failed): one FieldProblem
    //                per field error, sorted by field, handed to validation(...).

    // TODO(lab-4.5): the helper validation(errors, exception, request): status 400, type "validation", title
    //                "Validation failed", the errors as the extension member "errors"; out through the one door.

    // TODO(lab-4.5): remove the two comment lines around this block. It is pre-built and compiles once the
    //                class extends ResponseEntityExceptionHandler and validation(...) exists.
    /*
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
    */

    // TODO(lab-4.6): everything nobody thought of: an @ExceptionHandler for Exception that logs the stack
    //                trace and answers 500, type "internal-error", without any of it.

    /** "Method Not Allowed" becomes "method-not-allowed". */
    private static String slug(String title) {
        return title == null ? "error" : title.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
    }
}
