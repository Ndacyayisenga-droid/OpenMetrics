package com.openmetrics.stats;

import com.openmetrics.Problems;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** The errors of the Annotations API (contracts/openapi.yaml, Annotations tag); only for {@link AnnotationsController}. */
@RestControllerAdvice(assignableTypes = AnnotationsController.class)
class AnnotationsExceptionHandler {

    @ExceptionHandler(AnnotationNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final AnnotationNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage());
    }

    @ExceptionHandler(AnnotationForbiddenException.class)
    ResponseEntity<ProblemDetail> forbidden(final AnnotationForbiddenException exception) {
        return problem(HttpStatus.FORBIDDEN, "forbidden", "Not allowed", exception.getMessage());
    }

    @ExceptionHandler(AnnotationConflictException.class)
    ResponseEntity<ProblemDetail> conflict(final AnnotationConflictException exception) {
        return problem(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                exception.getMessage());
    }

    private static ResponseEntity<ProblemDetail> problem(final HttpStatus status, final String code,
            final String title, final String detail) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(status, code, title, detail));
    }
}
