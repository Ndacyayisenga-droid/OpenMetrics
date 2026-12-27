package com.openmetrics.stats;

import com.openmetrics.Problems;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * The errors of shared dashboard links (contracts/openapi.yaml, Sharing and Shared dashboards tags); only for
 * {@link SharingController} and {@link SharedDashboardsController}.
 */
@RestControllerAdvice(assignableTypes = {SharingController.class, SharedDashboardsController.class})
class SharingExceptionHandler {

    @ExceptionHandler(SharedLinkNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final SharedLinkNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage());
    }

    @ExceptionHandler(SharedLinkForbiddenException.class)
    ResponseEntity<ProblemDetail> forbidden(final SharedLinkForbiddenException exception) {
        return problem(HttpStatus.FORBIDDEN, "forbidden", "Not allowed", exception.getMessage());
    }

    @ExceptionHandler(SharedLinkLockedException.class)
    ResponseEntity<ProblemDetail> locked(final SharedLinkLockedException exception) {
        return problem(HttpStatus.FORBIDDEN, "forbidden", "Not allowed", exception.getMessage());
    }

    @ExceptionHandler(SharedLinkConflictException.class)
    ResponseEntity<ProblemDetail> conflict(final SharedLinkConflictException exception) {
        return problem(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                exception.getMessage());
    }

    @ExceptionHandler(SharedLinkRateLimitedException.class)
    ResponseEntity<ProblemDetail> rateLimited(final SharedLinkRateLimitedException exception) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(exception.retryAfterSeconds()))
                .body(Problems.of(HttpStatus.TOO_MANY_REQUESTS, "rate_limited", "Too many requests",
                        exception.getMessage()));
    }

    private static ResponseEntity<ProblemDetail> problem(final HttpStatus status, final String code,
            final String title, final String detail) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(status, code, title, detail));
    }
}
