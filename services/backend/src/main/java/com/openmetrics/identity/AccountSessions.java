package com.openmetrics.identity;

import com.openmetrics.identity.IdentityProviderAdmin.IdentitySession;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/**
 * The signed-in user's sessions at the identity provider (C5): listing them and ending one or all. A session is ended
 * only if the provider lists it as the user's, so nobody can end someone else's. Ending sessions publishes
 * {@link SessionsEnded}. The user's ID at the provider is the subject of the current request's access token.
 */
@Service
class AccountSessions {

    private final IdentityProviderAdmin admin;

    private final ApplicationEventPublisher events;

    AccountSessions(final IdentityProviderAdmin admin, final ApplicationEventPublisher events) {
        this.admin = Objects.requireNonNull(admin, "admin must not be null");
        this.events = Objects.requireNonNull(events, "events must not be null");
    }

    /** The user's sessions, most recently used first. */
    List<IdentitySession> list(final UserProfile user) {
        return admin.sessions(subject());
    }

    /** Ends one of the user's sessions. */
    void end(final UserProfile user, final String sessionId) {
        Objects.requireNonNull(sessionId, "sessionId must not be null");
        if (list(user).stream().noneMatch(session -> session.id().equals(sessionId))) {
            throw new SessionNotFoundException();
        }
        admin.endSession(sessionId);
        events.publishEvent(new SessionsEnded(user.id(), 1));
    }

    /** Ends every session of the user except {@code keep}; returns how many were ended. */
    int endAll(final UserProfile user, final @Nullable String keep) {
        final List<IdentitySession> ended = list(user).stream()
                .filter(session -> !session.id().equals(keep))
                .toList();
        ended.forEach(session -> admin.endSession(session.id()));
        if (!ended.isEmpty()) {
            events.publishEvent(new SessionsEnded(user.id(), ended.size()));
        }
        return ended.size();
    }

    /** The subject of the current request's access token: the user's ID at the provider. */
    private static String subject() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof final Jwt token)
                || token.getSubject() == null) {
            throw new IllegalStateException("The current request is not authenticated with an access token");
        }
        return token.getSubject();
    }
}
