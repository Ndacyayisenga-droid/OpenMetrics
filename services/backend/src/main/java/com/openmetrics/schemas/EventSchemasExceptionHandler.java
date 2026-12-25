package com.openmetrics.schemas;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Problems;
import com.openmetrics.Role;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * The errors of the Event schemas and Observed events APIs (contracts/openapi.yaml); only for
 * {@link EventSchemasController} and {@link ObservedEventsController}.
 */
@RestControllerAdvice(assignableTypes = {EventSchemasController.class, ObservedEventsController.class})
@OnlyInRoles(Role.APP)
class EventSchemasExceptionHandler {

    @ExceptionHandler(EventSchemaNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final EventSchemaNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage());
    }

    @ExceptionHandler(EventSchemaForbiddenException.class)
    ResponseEntity<ProblemDetail> forbidden(final EventSchemaForbiddenException exception) {
        return problem(HttpStatus.FORBIDDEN, "forbidden", "Not allowed", exception.getMessage());
    }

    @ExceptionHandler(EventSchemaConflictException.class)
    ResponseEntity<ProblemDetail> conflict(final EventSchemaConflictException exception) {
        return problem(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                exception.getMessage());
    }

    private static ResponseEntity<ProblemDetail> problem(final HttpStatus status, final String code,
            final String title, final String detail) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(status, code, title, detail));
    }
}
