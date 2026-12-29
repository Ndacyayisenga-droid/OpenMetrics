package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.identity.AccountDeletion;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.organizations.PaidSubscriptions;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Starts an account deletion ({@code DELETE /api/v1/me}, docs/ARCHITECTURE.md section 9.2): blocks the account and
 * records its deletion request in one transaction. The request waits for the grace period, then
 * {@link DeletionScheduling} requests the deletion of the sites of the organizations the user is the only member
 * of; once those are deleted, {@link DeletionExecution} deletes the account with those organizations.
 */
@Service
@OnlyInRoles(Role.APP)
class AccountDeletions implements AccountDeletion {

    private final DeletionRequests requests;

    private final UserProfiles userProfiles;

    private final PaidSubscriptions subscriptions;

    private final JdbcTemplate jdbc;

    AccountDeletions(final DeletionRequests requests, final UserProfiles userProfiles,
            final PaidSubscriptions subscriptions, final JdbcTemplate jdbc) {
        this.requests = Objects.requireNonNull(requests, "requests must not be null");
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.subscriptions = Objects.requireNonNull(subscriptions, "subscriptions must not be null");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * {@inheritDoc}
     *
     * @throws AccountDeletionConflictException if the user is the only owner of an organization with other members,
     *     or the account is already being deleted
     * @throws SubscriptionRenewsException if an organization deleted with the account still has a renewing
     *     subscription, which would go on charging the customer
     */
    @Override
    @Transactional
    public com.openmetrics.api.model.DeletionRequest request(final UUID userId) {
        Objects.requireNonNull(userId, "userId must not be null");
        if (onlyOwnerOfASharedOrganization(userId)) {
            throw new AccountDeletionConflictException("You are the only owner of an organization with other members. "
                    + "Make another member an owner or delete the organization first.");
        }
        if (ownOrganizations(userId).stream().anyMatch(subscriptions::renews)) {
            throw new SubscriptionRenewsException("An organization that would be deleted with your account still has "
                    + "a paid subscription. Cancel it under Billing & Usage first, then delete your account.");
        }
        // Locks the user's row, so of two concurrent requests the second finds the account blocked.
        if (!userProfiles.disable(userId)) {
            throw new AccountDeletionConflictException("This account is already being deleted.");
        }
        return requests.requestAccountDeletion(userId).toApi();
    }

    /** The organizations the user is the only member of, which are deleted with the account. */
    private List<UUID> ownOrganizations(final UUID userId) {
        return jdbc.queryForList("""
                SELECT m.organization_id FROM memberships m
                WHERE m.user_id = ?
                  AND NOT EXISTS (SELECT 1 FROM memberships o
                                  WHERE o.organization_id = m.organization_id AND o.user_id <> m.user_id)
                """, UUID.class, userId);
    }

    private boolean onlyOwnerOfASharedOrganization(final UUID userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM memberships m
                    WHERE m.user_id = ? AND m.role = 'owner'
                      AND EXISTS (SELECT 1 FROM memberships o
                                  WHERE o.organization_id = m.organization_id AND o.user_id <> m.user_id)
                      AND NOT EXISTS (SELECT 1 FROM memberships o
                                      WHERE o.organization_id = m.organization_id AND o.user_id <> m.user_id
                                        AND o.role = 'owner'))
                """, Boolean.class, userId));
    }
}
