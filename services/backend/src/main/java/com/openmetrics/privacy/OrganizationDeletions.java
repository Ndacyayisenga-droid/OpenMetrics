package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.OrganizationDeletion;
import com.openmetrics.organizations.OrganizationRole;
import com.openmetrics.organizations.PaidSubscriptions;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Starts an organization deletion ({@code DELETE /api/v1/organizations/{id}}, docs/ARCHITECTURE.md section 9.2): in one
 * transaction it records the request, requests the deletion of each active site, withdraws the open invitations and
 * removes the members, so nobody reaches the organization from then on. {@link DeletionExecution} deletes the
 * organization once its sites are deleted. There is no grace period: the owner confirmed it, and the sites' data is
 * deleted on the same schedule as a site deleted on its own.
 */
@Service
@OnlyInRoles(Role.APP)
class OrganizationDeletions implements OrganizationDeletion {

    private final DeletionRequests requests;

    private final Authorization authorization;

    private final PaidSubscriptions subscriptions;

    private final JdbcTemplate jdbc;

    OrganizationDeletions(final DeletionRequests requests, final Authorization authorization,
            final PaidSubscriptions subscriptions, final JdbcTemplate jdbc) {
        this.requests = Objects.requireNonNull(requests, "requests must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.subscriptions = Objects.requireNonNull(subscriptions, "subscriptions must not be null");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * {@inheritDoc}
     *
     * @throws com.openmetrics.organizations.OrganizationNotFoundException if the user is not a member
     * @throws com.openmetrics.organizations.PermissionDeniedException if the user is not an owner
     * @throws OrganizationDeletionConflictException if it is the user's only organization
     * @throws SubscriptionRenewsException if the organization has a subscription that renews, which would go on
     *     charging the customer
     */
    @Override
    @Transactional
    public com.openmetrics.api.model.DeletionRequest request(final UUID userId, final UUID organizationId) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        // Locks the organization's row first, so of two concurrent requests the second finds no members left.
        jdbc.queryForList("SELECT id FROM organizations WHERE id = ? FOR UPDATE", UUID.class, organizationId);
        authorization.authorize(userId, organizationId, OrganizationRole::canManageOrganization);
        if (Boolean.FALSE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM memberships WHERE user_id = ? AND organization_id <> ?)
                """, Boolean.class, userId, organizationId))) {
            throw new OrganizationDeletionConflictException(
                    "This is your only organization. Delete your account instead.");
        }
        if (subscriptions.renews(organizationId)) {
            throw new SubscriptionRenewsException("This organization still has a paid subscription. Cancel it under "
                    + "Billing & Usage first, then delete the organization.");
        }
        final com.openmetrics.api.model.DeletionRequest request =
                requests.requestOrganizationDeletion(userId, organizationId).toApi();
        final List<UUID> sites = jdbc.queryForList(
                "SELECT id FROM sites WHERE organization_id = ? AND status = 'active' FOR UPDATE", UUID.class,
                organizationId);
        sites.forEach(site -> requests.requestSiteDeletion(userId, organizationId, site));
        jdbc.update("DELETE FROM invitations WHERE organization_id = ?", organizationId);
        jdbc.update("DELETE FROM memberships WHERE organization_id = ?", organizationId);
        return request;
    }
}
