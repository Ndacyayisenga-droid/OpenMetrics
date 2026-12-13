package com.openelements.openmetrics;

import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

/**
 * Maps request errors of the Management and Stats API to problem details with a reason code from
 * {@code contracts/reason-codes.yaml} (docs/ARCHITECTURE.md, section 10.3).
 *
 * <p>The generated API interfaces are {@code @Validated}, so constraint violations of parameters
 * arrive as {@link ConstraintViolationException}; without this handler they would be answered with
 * {@code 500}. The {@code errors} array with one entry per invalid field is not filled yet.
 */
@RestControllerAdvice
class ApiExceptionHandler {

    /** {@code type_base} of {@code contracts/reason-codes.yaml}. */
    static final String TYPE_BASE = "https://docs.open-metrics.com/problems/";

    @ExceptionHandler({
        ConstraintViolationException.class,
        HandlerMethodValidationException.class,
        MethodArgumentNotValidException.class
    })
    ResponseEntity<ProblemDetail> validationFailed(final Exception exception) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "validation_failed", "Request has invalid fields",
                "One or more fields of the request are invalid.");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> badRequest(final HttpMessageNotReadableException exception) {
        return problem(HttpStatus.BAD_REQUEST, "bad_request", "Request is malformed",
                "The request body could not be parsed.");
    }

    private static ResponseEntity<ProblemDetail> problem(
            final HttpStatus status, final String code, final String title, final String detail) {
        final ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(TYPE_BASE + code));
        problem.setTitle(title);
        problem.setProperty("code", code);
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }
}
