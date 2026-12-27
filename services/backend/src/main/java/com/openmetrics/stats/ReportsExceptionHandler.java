package com.openmetrics.stats;

import com.openmetrics.Problems;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * The errors of the Reports API (contracts/openapi.yaml, Reports tag) and of a report's numbers; only for
 * {@link ReportsController} and {@link StatsController}.
 */
@RestControllerAdvice(assignableTypes = {ReportsController.class, StatsController.class,
        ReportEmailsController.class})
class ReportsExceptionHandler {

    @ExceptionHandler(ReportNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final ReportNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage());
    }

    @ExceptionHandler(ReportForbiddenException.class)
    ResponseEntity<ProblemDetail> forbidden(final ReportForbiddenException exception) {
        return problem(HttpStatus.FORBIDDEN, "forbidden", "Not allowed", exception.getMessage());
    }

    @ExceptionHandler(ReportConflictException.class)
    ResponseEntity<ProblemDetail> conflict(final ReportConflictException exception) {
        return problem(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                exception.getMessage());
    }

    private static ResponseEntity<ProblemDetail> problem(final HttpStatus status, final String code,
            final String title, final String detail) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(status, code, title, detail));
    }
}
