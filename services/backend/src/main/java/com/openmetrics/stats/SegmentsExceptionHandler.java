package com.openmetrics.stats;

import com.openmetrics.Problems;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** The errors of the Segments API (contracts/openapi.yaml, Segments tag); only for {@link SegmentsController}. */
@RestControllerAdvice(assignableTypes = SegmentsController.class)
class SegmentsExceptionHandler {

    @ExceptionHandler(SegmentNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final SegmentNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage());
    }

    @ExceptionHandler(SegmentNotDeletableException.class)
    ResponseEntity<ProblemDetail> forbidden(final SegmentNotDeletableException exception) {
        return problem(HttpStatus.FORBIDDEN, "forbidden", "Not allowed", exception.getMessage());
    }

    @ExceptionHandler(SegmentConflictException.class)
    ResponseEntity<ProblemDetail> conflict(final SegmentConflictException exception) {
        return problem(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                exception.getMessage());
    }

    private static ResponseEntity<ProblemDetail> problem(final HttpStatus status, final String code,
            final String title, final String detail) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(status, code, title, detail));
    }
}
