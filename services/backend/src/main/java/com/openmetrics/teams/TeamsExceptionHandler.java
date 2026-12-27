package com.openmetrics.teams;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Problems;
import com.openmetrics.Role;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps the Teams module's errors to problem details with reason codes (ADR 013). */
@RestControllerAdvice
@OnlyInRoles(Role.APP)
class TeamsExceptionHandler {

    @ExceptionHandler({MemberNotFoundException.class, InvitationNotFoundException.class})
    ResponseEntity<ProblemDetail> notFound(final RuntimeException exception) {
        return problem(Problems.of(HttpStatus.NOT_FOUND, "not_found", "Resource not found", exception.getMessage()));
    }

    @ExceptionHandler(TeamForbiddenException.class)
    ResponseEntity<ProblemDetail> forbidden(final TeamForbiddenException exception) {
        return problem(Problems.of(HttpStatus.FORBIDDEN, "forbidden", "Not allowed", exception.getMessage()));
    }

    @ExceptionHandler(TeamConflictException.class)
    ResponseEntity<ProblemDetail> conflict(final TeamConflictException exception) {
        return problem(Problems.of(HttpStatus.CONFLICT, "conflict", "Request conflicts with the current state",
                exception.getMessage()));
    }

    private static ResponseEntity<ProblemDetail> problem(final ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
