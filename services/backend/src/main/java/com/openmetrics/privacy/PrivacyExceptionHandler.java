package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Problems;
import com.openmetrics.Role;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps the Privacy module's errors to problem details with reason codes (ADR 013). */
@RestControllerAdvice
@OnlyInRoles(Role.APP)
class PrivacyExceptionHandler {

    @ExceptionHandler(DeletionRequestNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final DeletionRequestNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage()));
    }

    @ExceptionHandler(SubscriptionRenewsException.class)
    ResponseEntity<ProblemDetail> subscriptionActive(final SubscriptionRenewsException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.CONFLICT, "subscription_active", "Subscription still active",
                        exception.getMessage()));
    }

    @ExceptionHandler({AccountDeletionConflictException.class, DataDeletionConflictException.class,
            OrganizationDeletionConflictException.class})
    ResponseEntity<ProblemDetail> conflict(final RuntimeException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                        exception.getMessage()));
    }
}
