package com.openmetrics.support;

import com.openmetrics.Problems;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Answers the Support module's exceptions with problem details from the catalogue. */
@RestControllerAdvice
class SupportExceptionHandler {

    @ExceptionHandler(SupportNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final SupportNotFoundException exception) {
        return problem(Problems.of(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage()));
    }

    @ExceptionHandler(SuspensionConflictException.class)
    ResponseEntity<ProblemDetail> conflict(final SuspensionConflictException exception) {
        return problem(Problems.of(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                exception.getMessage()));
    }

    @ExceptionHandler(SupportAccessRequiredException.class)
    ResponseEntity<ProblemDetail> accessRequired(final SupportAccessRequiredException exception) {
        return problem(Problems.of(HttpStatus.FORBIDDEN, "support_access_required", "Support access not granted",
                exception.getMessage()));
    }

    private static ResponseEntity<ProblemDetail> problem(final ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }
}
