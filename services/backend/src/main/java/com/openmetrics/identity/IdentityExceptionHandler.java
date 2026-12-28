package com.openmetrics.identity;

import com.openmetrics.Problems;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps the identity module's errors to problem details with reason codes (ADR 013). */
@RestControllerAdvice
class IdentityExceptionHandler {

    /** Seconds a client should wait before retrying after the identity provider was unreachable. */
    private static final String RETRY_AFTER_SECONDS = "5";

    @ExceptionHandler(EmailNotVerifiedException.class)
    ResponseEntity<ProblemDetail> emailNotVerified(final EmailNotVerifiedException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.FORBIDDEN, "forbidden", "Not allowed",
                        "Verify the email address of your account before using Open Metrics."));
    }

    @ExceptionHandler(AccountDisabledException.class)
    ResponseEntity<ProblemDetail> accountDisabled(final AccountDisabledException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.FORBIDDEN, "account_disabled", "Account is being deleted",
                        "This account is being deleted. To keep it, contact support at once: the deletion can "
                                + "only be cancelled during its first day."));
    }

    @ExceptionHandler(TermsOutdatedException.class)
    ResponseEntity<ProblemDetail> termsOutdated(final TermsOutdatedException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                        exception.getMessage()));
    }

    @ExceptionHandler(SessionNotFoundException.class)
    ResponseEntity<ProblemDetail> sessionNotFound(final SessionNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage()));
    }

    @ExceptionHandler(IdentityProviderUnavailableException.class)
    ResponseEntity<ProblemDetail> identityProviderUnavailable(final IdentityProviderUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.SERVICE_UNAVAILABLE, "service_unavailable", "Service temporarily unavailable",
                        "The identity provider is unavailable. Try again shortly."));
    }
}
