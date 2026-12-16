package com.openelements.openmetrics;

import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Maps request errors of the Management and Stats API to problem details with a reason code from
 * {@code contracts/reason-codes.yaml} (docs/ARCHITECTURE.md, section 10.3).
 *
 * <p>The generated API interfaces are {@code @Validated}, so constraint violations of parameters
 * arrive as {@link ConstraintViolationException}; without this handler they would be answered with
 * {@code 500}. Their {@code errors} array is not filled yet; rules checked by the modules
 * ({@link ValidationFailedException}) list each invalid field.
 *
 * <p>A path that no endpoint serves is answered with {@code unknown_endpoint} instead of Spring's default error
 * body. It differs from {@code not_found}, so clients can tell a missing endpoint from a missing resource.
 */
@RestControllerAdvice
class ApiExceptionHandler {

    @ExceptionHandler({
        ConstraintViolationException.class,
        HandlerMethodValidationException.class,
        MethodArgumentNotValidException.class
    })
    ResponseEntity<ProblemDetail> validationFailed(final Exception exception) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "validation_failed", "Request has invalid fields",
                "One or more fields of the request are invalid.");
    }

    @ExceptionHandler(ValidationFailedException.class)
    ResponseEntity<ProblemDetail> fieldsInvalid(final ValidationFailedException exception) {
        final ProblemDetail problem = Problems.of(HttpStatus.UNPROCESSABLE_CONTENT, "validation_failed",
                "Request has invalid fields", exception.getMessage());
        problem.setProperty("errors", exception.errors());
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> badRequest(final HttpMessageNotReadableException exception) {
        return problem(HttpStatus.BAD_REQUEST, "bad_request", "Request is malformed",
                "The request body could not be parsed.");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final NoResourceFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "unknown_endpoint", "Endpoint not found",
                "No endpoint serves this path.");
    }

    private static ResponseEntity<ProblemDetail> problem(
            final HttpStatus status, final String code, final String title, final String detail) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(status, code, title, detail));
    }
}
