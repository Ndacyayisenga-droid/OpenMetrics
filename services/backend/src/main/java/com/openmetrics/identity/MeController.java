package com.openmetrics.identity;

import com.openmetrics.api.MeApi;
import com.openmetrics.api.model.DeletionRequest;
import com.openmetrics.api.model.User;
import java.time.ZoneOffset;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Me endpoints of the contract ({@link MeApi}): the signed-in user's profile, and the deletion of their account
 * through {@link AccountDeletion}.
 */
@RestController
class MeController implements MeApi {

    private final UserProfiles userProfiles;

    private final IdentityProperties properties;

    private final AccountDeletion accountDeletion;

    MeController(final UserProfiles userProfiles, final IdentityProperties properties,
            final AccountDeletion accountDeletion) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.accountDeletion = Objects.requireNonNull(accountDeletion, "accountDeletion must not be null");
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
        final DeletionRequest request = accountDeletion.request(userProfiles.current().id());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(request);
    }
}
