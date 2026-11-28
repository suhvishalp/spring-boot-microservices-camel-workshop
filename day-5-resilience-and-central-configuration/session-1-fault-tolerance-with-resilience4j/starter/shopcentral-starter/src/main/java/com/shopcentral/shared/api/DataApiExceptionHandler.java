package com.shopcentral.shared.api;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

/**
 * The error contract of a service that has a database: the same as {@link ApiExceptionHandler}, plus the two
 * failures of concurrent writing. Both are the caller's cue to read again and retry, so both are 409, not 500.
 */
@RestControllerAdvice
public class DataApiExceptionHandler extends ApiExceptionHandler {

    /** Somebody else changed the row since it was read ({@code @Version}). */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<Object> staleVersion(OptimisticLockingFailureException exception, WebRequest request) {
        return problem(HttpStatus.CONFLICT, "concurrent-update",
                "It was changed by someone else in the meantime. Read it again and repeat the change.",
                exception, request);
    }

    /** A unique key or a foreign key said no: two requests created the same thing at the same moment. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Object> constraint(DataIntegrityViolationException exception, WebRequest request) {
        return problem(HttpStatus.CONFLICT, "conflict", "The change conflicts with what is already stored",
                exception, request);
    }
}
