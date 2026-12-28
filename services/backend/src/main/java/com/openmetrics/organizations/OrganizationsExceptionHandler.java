package com.openmetrics.organizations;

import com.openmetrics.Problems;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps the Organizations module's errors to problem details with reason codes (ADR 013). */
@RestControllerAdvice
class OrganizationsExceptionHandler {

    @ExceptionHandler(OrganizationNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(final OrganizationNotFoundException exception) {
        return problem(Problems.of(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage()));
    }

    @ExceptionHandler(PermissionDeniedException.class)
    ResponseEntity<ProblemDetail> forbidden(final PermissionDeniedException exception) {
        return problem(Problems.of(HttpStatus.FORBIDDEN, "forbidden", "Not allowed", exception.getMessage()));
    }

    @ExceptionHandler(MfaRequiredException.class)
    ResponseEntity<ProblemDetail> mfaRequired(final MfaRequiredException exception) {
        return problem(Problems.of(HttpStatus.FORBIDDEN, "mfa_required", "Two-factor authentication required",
                exception.getMessage()));
    }

    @ExceptionHandler(TermsNotAcceptedException.class)
    ResponseEntity<ProblemDetail> termsNotAccepted(final TermsNotAcceptedException exception) {
        return problem(Problems.of(HttpStatus.FORBIDDEN, "terms_not_accepted", "Terms not accepted",
                exception.getMessage()));
    }

    @ExceptionHandler(MfaRequirementConflictException.class)
    ResponseEntity<ProblemDetail> mfaRequirementConflict(final MfaRequirementConflictException exception) {
        return problem(Problems.of(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state", exception.getMessage()));
    }

    @ExceptionHandler(OrganizationLimitException.class)
    ResponseEntity<ProblemDetail> limit(final OrganizationLimitException exception) {
        return problem(Problems.of(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state", exception.getMessage()));
    }

    private static ResponseEntity<ProblemDetail> problem(final ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
