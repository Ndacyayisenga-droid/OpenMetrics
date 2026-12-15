package com.openelements.openmetrics.sites;

import com.openelements.openmetrics.Problems;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps the Sites module's errors to problem details with reason codes (ADR 013). */
@RestControllerAdvice
class SitesExceptionHandler {

    @ExceptionHandler(SiteNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final SiteNotFoundException exception) {
        return problem(Problems.of(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage()));
    }

    @ExceptionHandler(SiteConflictException.class)
    ResponseEntity<ProblemDetail> conflict(final SiteConflictException exception) {
        return problem(Problems.of(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                exception.getMessage()));
    }

    private static ResponseEntity<ProblemDetail> problem(final ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
