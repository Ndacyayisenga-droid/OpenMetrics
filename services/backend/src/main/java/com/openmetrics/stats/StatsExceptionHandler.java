package com.openmetrics.stats;

import com.openmetrics.Problems;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** The errors of the Stats API (contracts/openapi.yaml, Stats tag); only for {@link StatsController}. */
@RestControllerAdvice(assignableTypes = StatsController.class)
class StatsExceptionHandler {

    /** Seconds a client should wait before retrying while a database is unavailable. */
    static final String RETRY_AFTER_SECONDS = "5";

    private static final Logger LOG = LoggerFactory.getLogger(StatsExceptionHandler.class);

    @ExceptionHandler(EnvironmentNotFoundException.class)
    ResponseEntity<ProblemDetail> environmentNotFound(final EnvironmentNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage());
    }

    @ExceptionHandler(QueryTooExpensiveException.class)
    ResponseEntity<ProblemDetail> tooExpensive(final QueryTooExpensiveException exception) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "query_too_expensive", "Query exceeds the cost limit",
                exception.getMessage());
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ProblemDetail> unavailable(final DataAccessException exception) {
        LOG.warn("Stats query failed", exception);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.SERVICE_UNAVAILABLE, "service_unavailable", "Service temporarily unavailable",
                        "The statistics cannot be read right now. Try again shortly."));
    }

    private static ResponseEntity<ProblemDetail> problem(final HttpStatus status, final String code,
            final String title, final String detail) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(status, code, title, detail));
    }
}
