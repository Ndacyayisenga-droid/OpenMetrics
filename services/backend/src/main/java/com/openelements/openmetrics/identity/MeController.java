package com.openelements.openmetrics.identity;

import com.openelements.openmetrics.api.MeApi;
import com.openelements.openmetrics.api.model.DeletionRequest;
import com.openelements.openmetrics.api.model.User;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Me endpoints of the contract ({@link MeApi}). A stub: both operations return
 * {@code 501 Not Implemented} as problem details until the identity module implements them.
 */
@RestController
class MeController implements MeApi {

    @Override
    public ResponseEntity<User> getMe() {
        return notImplemented("GET /api/v1/me");
    }

    @Override
    public ResponseEntity<DeletionRequest> deleteMe(final @Nullable String idempotencyKey) {
        return notImplemented("DELETE /api/v1/me");
    }

    private static <T> ResponseEntity<T> notImplemented(final String operation) {
        final ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(HttpStatus.NOT_IMPLEMENTED, operation + " is not implemented yet.");
        // Set explicitly: the operation also produces application/json, which content negotiation prefers.
        return ResponseEntity.of(problem)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PROBLEM_JSON_VALUE)
                .build();
    }
}
