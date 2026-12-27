package com.openmetrics.exports;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Problems;
import com.openmetrics.Role;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps the Exports module's exceptions to problem details. */
@RestControllerAdvice
@OnlyInRoles(Role.APP)
class ExportsExceptionHandler {

    @ExceptionHandler(ExportNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final ExportNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage()));
    }

    @ExceptionHandler(ExportConflictException.class)
    ResponseEntity<ProblemDetail> conflict(final ExportConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                        exception.getMessage()));
    }
}
