package com.openelements.openmetrics.identity;

import com.openelements.openmetrics.RequestIds;
import com.openelements.openmetrics.api.MeApi;
import com.openelements.openmetrics.api.model.DeletionRequest;
import com.openelements.openmetrics.api.model.User;
import java.time.ZoneOffset;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Me endpoints of the contract ({@link MeApi}): the signed-in user's profile. {@code DELETE /api/v1/me}
 * returns {@code 501} until the deletion lifecycle is implemented.
 */
@RestController
class MeController implements MeApi {

    private final UserProfiles userProfiles;

    private final IdentityProperties properties;

    MeController(final UserProfiles userProfiles, final IdentityProperties properties) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    @Override
    public ResponseEntity<User> getMe() {
        final UserProfile profile = userProfiles.current();
        return ResponseEntity.ok(new User(
                profile.id(),
                profile.email(),
                profile.displayName(),
                profile.locale(),
                properties.accountManagementUrl(),
                profile.createdAt().atOffset(ZoneOffset.UTC)));
    }

    @Override
    public ResponseEntity<DeletionRequest> deleteMe(final @Nullable String idempotencyKey) {
        // No reason code: the catalogue has none for 501, and the operation is implemented with #71.
        final ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_IMPLEMENTED,
                "DELETE /api/v1/me is not implemented yet.");
        RequestIds.current().ifPresent(id -> problem.setProperty("request_id", id));
        // Set explicitly: the operation also produces application/json, which content negotiation prefers.
        return ResponseEntity.of(problem)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PROBLEM_JSON_VALUE)
                .build();
    }
}
