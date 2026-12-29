package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.audit.Actor;
import com.openmetrics.identity.UserProfiles;
import java.sql.Array;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lets staff see and cancel account deletions during their grace period (docs/ARCHITECTURE.md section 9.2), from the
 * admin console. A deletion can be cancelled while its request is still {@code requested}: until the grace period
 * ({@code openmetrics.privacy.account-deletion-grace-period}) has passed and {@link DeletionScheduling} has requested
 * the deletion of the account's sites. Cancelling unblocks the account and records the change in the audit log with
 * the staff member as the actor, in one transaction.
 */
@Service
@OnlyInRoles(Role.APP)
public class AccountDeletionCancellations {

    /**
     * An account deletion that can still be cancelled.
     *
     * @param requestId the deletion request
     * @param userId the account
     * @param requestedAt when the user asked for it
     * @param cancellableUntil when its grace period ends
     */
    public record Pending(UUID requestId, UUID userId, Instant requestedAt, Instant cancellableUntil) {

        /** Checks that no value is null. */
        public Pending {
            Objects.requireNonNull(requestId, "requestId must not be null");
            Objects.requireNonNull(userId, "userId must not be null");
            Objects.requireNonNull(requestedAt, "requestedAt must not be null");
            Objects.requireNonNull(cancellableUntil, "cancellableUntil must not be null");
        }
    }

    /** What a cancellation did. */
    public enum Outcome {
        /** The deletion is cancelled and the account unblocked. */
        CANCELLED,
        /** There is no account deletion with this ID. */
        NOT_FOUND,
        /** The grace period has passed, or the deletion was already cancelled: nothing changed. */
        TOO_LATE
    }

    private final DeletionRequests requests;

    private final UserProfiles userProfiles;

    private final PrivacyProperties properties;

    private final JdbcTemplate jdbc;

    AccountDeletionCancellations(final DeletionRequests requests, final UserProfiles userProfiles,
            final PrivacyProperties properties, final JdbcTemplate jdbc) {
        this.requests = Objects.requireNonNull(requests, "requests must not be null");
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Returns the account deletions of some users that can still be cancelled.
     *
     * @param userIds the users
     * @return their pending deletions, by user; users without one are left out
     */
    public Map<UUID, Pending> pending(final Collection<UUID> userIds) {
        Objects.requireNonNull(userIds, "userIds must not be null");
        final Map<UUID, Pending> pending = new LinkedHashMap<>();
        if (userIds.isEmpty()) {
            return pending;
        }
        final UUID[] ids = userIds.toArray(UUID[]::new);
        jdbc.query(connection -> {
            final Array array = connection.createArrayOf("uuid", ids);
            final PreparedStatement statement = connection.prepareStatement("""
                    SELECT id, requested_by, requested_at FROM deletion_requests
                    WHERE scope = 'account' AND status = 'requested' AND requested_by = ANY (?)
                    ORDER BY requested_at
                    """);
            statement.setArray(1, array);
            return statement;
        }, row -> {
            final Instant requestedAt = row.getTimestamp("requested_at").toInstant();
            final UUID userId = row.getObject("requested_by", UUID.class);
            pending.put(userId, new Pending(row.getObject("id", UUID.class), userId, requestedAt,
                    requestedAt.plus(properties.accountDeletionGracePeriod())));
        });
        return pending;
    }

    /**
     * Cancels an account deletion and unblocks the account, if its grace period has not passed.
     *
     * @param requestId the deletion request
     * @param staffId the staff member who cancels it, the actor of the audit record
     * @return what happened
     */
    @Transactional
    public Outcome cancel(final UUID requestId, final UUID staffId) {
        Objects.requireNonNull(requestId, "requestId must not be null");
        Objects.requireNonNull(staffId, "staffId must not be null");
        final Optional<DeletionRequest> request = requests.find(requestId)
                .filter(found -> "account".equals(found.scope()));
        if (request.isEmpty()) {
            return Outcome.NOT_FOUND;
        }
        if (!requests.move(requestId, DeletionStatus.REQUESTED, DeletionStatus.CANCELLED, Actor.staff(staffId))) {
            return Outcome.TOO_LATE;
        }
        userProfiles.enable(request.get().requestedBy());
        return Outcome.CANCELLED;
    }
}
