package com.openelements.openmetrics.organizations;

import com.openelements.openmetrics.Problems;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps the Organizations module's errors to problem details with reason codes (ADR 013). */
@RestControllerAdvice
class OrganizationsExceptionHandler {

    @ExceptionHandler(OrganizationNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final OrganizationNotFoundException exception) {
        return problem(Problems.of(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage()));
    }

    @ExceptionHandler(PermissionDeniedException.class)
    ResponseEntity<ProblemDetail> forbidden(final PermissionDeniedException exception) {
        return problem(Problems.of(HttpStatus.FORBIDDEN, "forbidden", "Not allowed", exception.getMessage()));
    }

    @ExceptionHandler(InvalidCursorException.class)
    ResponseEntity<ProblemDetail> invalidCursor(final InvalidCursorException exception) {
        final ProblemDetail problem = Problems.of(HttpStatus.UNPROCESSABLE_CONTENT, "validation_failed",
                "Request has invalid fields", "1 field is invalid.");
        problem.setProperty("errors", List.of(Map.of(
                "pointer", "#/query/cursor",
                "code", "invalid_format",
                "detail", exception.getMessage())));
        return problem(problem);
    }

    private static ResponseEntity<ProblemDetail> problem(final ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
