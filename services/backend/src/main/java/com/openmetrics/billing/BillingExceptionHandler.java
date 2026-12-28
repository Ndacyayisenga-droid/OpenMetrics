package com.openmetrics.billing;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Problems;
import com.openmetrics.Role;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps the Billing module's errors to problem details with reason codes (ADR 013). */
@RestControllerAdvice
@OnlyInRoles(Role.APP)
class BillingExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(BillingExceptionHandler.class);

    @ExceptionHandler(BillingConflictException.class)
    ResponseEntity<ProblemDetail> conflict(final BillingConflictException exception) {
        return problem(Problems.of(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                exception.getMessage()), null);
    }

    @ExceptionHandler(InvalidSignatureException.class)
    ResponseEntity<ProblemDetail> invalidSignature(final InvalidSignatureException exception) {
        LOG.warn("Refused a Stripe webhook request: {}", exception.getMessage());
        return problem(Problems.of(HttpStatus.BAD_REQUEST, "bad_request", "Bad request", exception.getMessage()),
                null);
    }

    @ExceptionHandler(BillingUnavailableException.class)
    ResponseEntity<ProblemDetail> unavailable(final BillingUnavailableException exception) {
        LOG.warn("Billing is unavailable: {}", exception.getMessage(), exception.getCause());
        return problem(Problems.of(HttpStatus.SERVICE_UNAVAILABLE, "service_unavailable",
                "Service temporarily unavailable", exception.getMessage()), "30");
    }

    private static ResponseEntity<ProblemDetail> problem(final ProblemDetail problem, final @Nullable String retryAfter) {
        final ResponseEntity.BodyBuilder builder = ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (retryAfter != null) {
            builder.header(HttpHeaders.RETRY_AFTER, retryAfter);
        }
        return builder.body(problem);
    }
}
