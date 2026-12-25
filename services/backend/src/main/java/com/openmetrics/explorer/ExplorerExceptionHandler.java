package com.openmetrics.explorer;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Problems;
import com.openmetrics.Role;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Answers the Explorer's own refusals as problem details. */
@RestControllerAdvice(assignableTypes = {ExplorerController.class, EventFeedController.class})
@OnlyInRoles(Role.APP)
class ExplorerExceptionHandler {

    /** Seconds a client should wait before opening a stream again when the server has none left. */
    private static final String RETRY_AFTER_SECONDS = "30";

    @ExceptionHandler(ExplorerSites.EnvironmentNotFoundException.class)
    ResponseEntity<ProblemDetail> environmentNotFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.NOT_FOUND, "not_found", "Resource not found",
                        "The site has no environment with this name."));
    }

    @ExceptionHandler(EventFeed.TooManyStreamsException.class)
    ResponseEntity<ProblemDetail> tooManyStreams(final EventFeed.TooManyStreamsException exception) {
        if (exception.perUser()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
                    .body(Problems.of(HttpStatus.TOO_MANY_REQUESTS, "rate_limited", "Too many requests",
                            "You have the most live Explorer streams open at a time. Close one, then try again."));
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
                .body(Problems.of(HttpStatus.SERVICE_UNAVAILABLE, "service_unavailable",
                        "Service temporarily unavailable",
                        "The live Explorer is at capacity. Retry after the Retry-After header."));
    }
}
