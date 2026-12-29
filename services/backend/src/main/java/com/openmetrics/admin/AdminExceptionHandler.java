package com.openmetrics.admin;

import com.openmetrics.Problems;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** The errors of the Admin API (contracts/admin-openapi.yaml) that only it has; only for {@link AdminController}. */
@RestControllerAdvice(assignableTypes = AdminController.class)
class AdminExceptionHandler {

    @ExceptionHandler(AdminNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final AdminNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage());
    }

    @ExceptionHandler(AdminConflictException.class)
    ResponseEntity<ProblemDetail> conflict(final AdminConflictException exception) {
        return problem(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                exception.getMessage());
    }

    @ExceptionHandler(StaffForbiddenException.class)
    ResponseEntity<ProblemDetail> forbidden(final StaffForbiddenException exception) {
        return problem(HttpStatus.FORBIDDEN, "forbidden", "Not allowed", exception.getMessage());
    }

    private static ResponseEntity<ProblemDetail> problem(final HttpStatus status, final String code,
            final String title, final String detail) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(status, code, title, detail));
    }
}
