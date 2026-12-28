package com.openmetrics.mail;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Problems;
import com.openmetrics.Role;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps the Mail module's errors to problem details with reason codes (ADR 013). */
@RestControllerAdvice
@OnlyInRoles(Role.APP)
class MailExceptionHandler {

    @ExceptionHandler(EmailWebhookOffException.class)
    ResponseEntity<ProblemDetail> off(final EmailWebhookOffException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage()));
    }

    @ExceptionHandler(EmailWebhookTokenException.class)
    ResponseEntity<ProblemDetail> token(final EmailWebhookTokenException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.UNAUTHORIZED, "unauthenticated", "Authentication required",
                        exception.getMessage()));
    }
}
