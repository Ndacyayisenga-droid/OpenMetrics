package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * A site's or an account's rows in PostgreSQL. Deleting the site (marked {@code deleting} when it was requested)
 * removes its environments, tracking keys, hostnames, salts, saved segments, exports, export schedules, imports,
 * custom reports, report schedules with their recipients, shared links and observed event names and properties with it
 * ({@code ON DELETE CASCADE}); the ingest counters have no foreign key and are deleted on their own.
 * Deleting an organization removes it, without members since its deletion was requested, once its sites are deleted,
 * with its settings, invitations, plan and billing customer ({@code ON DELETE CASCADE}).
 * Deleting an account removes the organizations the user is the only member of, once their sites are deleted, and
 * then the user with their memberships, idempotency keys and places as a member recipient of report schedules. The usage ledger ({@code usage_daily}) is kept
 * (ADR 016), and so are the deletion requests and the audit records.
 */
@Component
@OnlyInRoles(Role.WORKER)
class PostgresSiteData implements SiteDataStore {

    private final JdbcTemplate jdbc;

    PostgresSiteData(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    @Override
    public String name() {
        return "postgresql";
    }

    @Override
    public void delete(final List<DeletionRequest> requests) {
        for (final DeletionRequest request : requests) {
            if (request.isOrganization()) {
                deleteOrganization(Objects.requireNonNull(request.organizationId()));
                continue;
            }
            if (request.siteId() == null) {
                deleteAccount(request.requestedBy());
                continue;
            }
            final UUID site = request.siteId();
            jdbc.update("DELETE FROM ingest_daily_counts WHERE site_id = ?", site);
            // Only a site whose deletion was requested: a mistake elsewhere must not delete an active site.
            jdbc.update("DELETE FROM sites WHERE id = ? AND status = 'deleting'", site);
        }
    }

    /** Deletes an organization whose members were removed when its deletion was requested, once its sites are gone. */
    private void deleteOrganization(final UUID organization) {
        // Only an organization without members: a mistake elsewhere must not delete one in use.
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM memberships WHERE organization_id = ?)", Boolean.class, organization))) {
            throw new IllegalStateException("The organization " + organization + " still has members");
        }
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM sites WHERE organization_id = ?)",
                Boolean.class, organization))) {
            throw new IllegalStateException("The organization " + organization + " still has sites");
        }
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
    }

    /** Deletes the user's own organizations first, so a retry still finds them through the user's memberships. */
    private void deleteAccount(final UUID user) {
        // Only a blocked user: a mistake elsewhere must not delete an active account. None: deleted by an earlier try.
        if (!Boolean.TRUE.equals(jdbc.queryForList("SELECT disabled_at IS NOT NULL FROM users WHERE id = ?",
                Boolean.class, user).stream().findFirst().orElse(false))) {
            return;
        }
        final List<UUID> organizations = jdbc.queryForList("""
                SELECT m.organization_id FROM memberships m
                WHERE m.user_id = ?
                  AND NOT EXISTS (SELECT 1 FROM memberships o
                                  WHERE o.organization_id = m.organization_id AND o.user_id <> m.user_id)
                """, UUID.class, user);
        for (final UUID organization : organizations) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM sites WHERE organization_id = ?)",
                    Boolean.class, organization))) {
                throw new IllegalStateException("The organization " + organization + " still has sites");
            }
            jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
        }
        jdbc.update("DELETE FROM users WHERE id = ?", user);
    }

    @Override
    public boolean holdsData(final DeletionRequest request) {
        if (request.isOrganization()) {
            return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM organizations WHERE id = ?)",
                    Boolean.class, request.organizationId()));
        }
        if (request.siteId() == null) {
            // The user's organizations are deleted before the user, so none are left once the user is gone.
            return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM users WHERE id = ?)",
                    Boolean.class, request.requestedBy()));
        }
        // Tracking keys and observed names and properties belong to environments, so none remain without them.
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM sites WHERE id = ?)
                    OR EXISTS (SELECT 1 FROM environments WHERE site_id = ?)
                    OR EXISTS (SELECT 1 FROM site_hostnames WHERE site_id = ?)
                    OR EXISTS (SELECT 1 FROM daily_salts WHERE site_id = ?)
                    OR EXISTS (SELECT 1 FROM ingest_daily_counts WHERE site_id = ?)
                    OR EXISTS (SELECT 1 FROM export_jobs WHERE site_id = ?)
                    OR EXISTS (SELECT 1 FROM export_schedules WHERE site_id = ?)
                    OR EXISTS (SELECT 1 FROM import_jobs WHERE site_id = ?)
                    OR EXISTS (SELECT 1 FROM report_definitions WHERE site_id = ?)
                    OR EXISTS (SELECT 1 FROM report_schedules WHERE site_id = ?)
                    OR EXISTS (SELECT 1 FROM shared_links WHERE site_id = ?)
                """, Boolean.class, Collections.nCopies(11, request.siteId()).toArray()));
    }
}
