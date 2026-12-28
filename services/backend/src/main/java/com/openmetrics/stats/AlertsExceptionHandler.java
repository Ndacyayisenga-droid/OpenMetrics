package com.openmetrics.stats;

import com.openmetrics.Problems;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** The errors of the Alerts API (contracts/openapi.yaml, Alerts tag); only for {@link AlertsController}. */
@RestControllerAdvice(assignableTypes = AlertsController.class)
class AlertsExceptionHandler {

    @ExceptionHandler(AlertRuleNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final AlertRuleNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage());
    }

    @ExceptionHandler(AlertRuleForbiddenException.class)
    ResponseEntity<ProblemDetail> forbidden(final AlertRuleForbiddenException exception) {
        return problem(HttpStatus.FORBIDDEN, "forbidden", "Not allowed", exception.getMessage());
    }

    @ExceptionHandler(AlertRuleConflictException.class)
    ResponseEntity<ProblemDetail> conflict(final AlertRuleConflictException exception) {
        return problem(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                exception.getMessage());
    }

    private static ResponseEntity<ProblemDetail> problem(final HttpStatus status, final String code,
            final String title, final String detail) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(status, code, title, detail));
    }
}
