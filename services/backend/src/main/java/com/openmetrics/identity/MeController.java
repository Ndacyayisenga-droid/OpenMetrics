package com.openmetrics.identity;

import com.openmetrics.api.MeApi;
import com.openmetrics.api.model.DeletionRequest;
import com.openmetrics.api.model.Session;
import com.openmetrics.api.model.SessionList;
import com.openmetrics.api.model.TermsAcceptance;
import com.openmetrics.api.model.TermsStatus;
import com.openmetrics.api.model.User;
import com.openmetrics.api.model.UserUpdate;
import java.time.ZoneOffset;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Me endpoints of the contract ({@link MeApi}): the signed-in user's profile and settings (the language), the
 * acceptance of the terms of service through {@link Terms}, the deletion of their account
 * through {@link AccountDeletion}, and their sessions at the identity provider through {@link AccountSessions}.
 */
@RestController
class MeController implements MeApi {

    private final UserProfiles userProfiles;

    private final IdentityProperties properties;

    private final AccountDeletion accountDeletion;

    private final AccountSessions sessions;

    private final Terms terms;

    MeController(final UserProfiles userProfiles, final IdentityProperties properties,
            final AccountDeletion accountDeletion, final AccountSessions sessions, final Terms terms) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.accountDeletion = Objects.requireNonNull(accountDeletion, "accountDeletion must not be null");
        this.sessions = Objects.requireNonNull(sessions, "sessions must not be null");
        this.terms = Objects.requireNonNull(terms, "terms must not be null");
    }

    @Override
    public ResponseEntity<User> getMe() {
        return ResponseEntity.ok(user(userProfiles.current()));
    }

    @Override
    public ResponseEntity<User> updateMe(final UserUpdate userUpdate) {
        UserProfile profile = userProfiles.current();
        if (userUpdate.locale() != null) {
            profile = userProfiles.updateLocale(profile.id(), userUpdate.locale().getValue());
        }
        return ResponseEntity.ok(user(profile));
    }

    @Override
    public ResponseEntity<User> acceptTerms(final TermsAcceptance termsAcceptance) {
        final UserProfile profile = userProfiles.current();
        terms.accept(profile.id(), termsAcceptance.version());
        return ResponseEntity.ok(user(profile));
    }

    private User user(final UserProfile profile) {
        return new User(
                profile.id(),
                profile.email(),
                profile.displayName(),
                profile.locale(),
                properties.accountManagementUrl(),
                terms.currentVersion()
                        .map(version -> new TermsStatus(version, terms.acceptedAt(profile.id())
                                .map(acceptedAt -> acceptedAt.atOffset(ZoneOffset.UTC)).orElse(null)))
                        .orElse(null),
                profile.createdAt().atOffset(ZoneOffset.UTC));
    }

    @Override
    public ResponseEntity<DeletionRequest> deleteMe(final @Nullable String idempotencyKey) {
        final DeletionRequest request = accountDeletion.request(userProfiles.current().id());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(request);
    }

    @Override
    public ResponseEntity<SessionList> listSessions() {
        return ResponseEntity.ok(new SessionList(sessions.list(userProfiles.current()).stream()
                .map(session -> new Session(session.id(), session.device(),
                        session.createdAt().atOffset(ZoneOffset.UTC), session.lastUsedAt().atOffset(ZoneOffset.UTC)))
                .toList()));
    }

    @Override
    public ResponseEntity<Void> endSession(final String sessionId, final @Nullable String idempotencyKey) {
        sessions.end(userProfiles.current(), sessionId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<Void> endSessions(final @Nullable String idempotencyKey, final @Nullable String except) {
        sessions.endAll(userProfiles.current(), except);
        return ResponseEntity.noContent().build();
    }
}
