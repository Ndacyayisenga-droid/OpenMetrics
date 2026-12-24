package com.openmetrics.stats;

import com.openmetrics.Problems;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * The errors of the Funnels API (contracts/openapi.yaml, Funnels tag) and of a funnel's stats; only for
 * {@link FunnelsController} and {@link StatsController}.
 */
@RestControllerAdvice(assignableTypes = {FunnelsController.class, StatsController.class})
class FunnelsExceptionHandler {

    @ExceptionHandler(FunnelNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final FunnelNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage());
    }

    @ExceptionHandler(FunnelForbiddenException.class)
    ResponseEntity<ProblemDetail> forbidden(final FunnelForbiddenException exception) {
        return problem(HttpStatus.FORBIDDEN, "forbidden", "Not allowed", exception.getMessage());
    }

    @ExceptionHandler(FunnelConflictException.class)
    ResponseEntity<ProblemDetail> conflict(final FunnelConflictException exception) {
        return problem(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                exception.getMessage());
    }

    private static ResponseEntity<ProblemDetail> problem(final HttpStatus status, final String code,
            final String title, final String detail) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(status, code, title, detail));
    }
}
