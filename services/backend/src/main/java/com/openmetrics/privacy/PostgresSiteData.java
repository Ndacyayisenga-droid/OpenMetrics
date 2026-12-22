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
 * A site's rows in PostgreSQL. Deleting the site (marked {@code deleting} when it was requested) removes its
 * environments, tracking keys, hostnames, salts and observed event names and properties with it
 * ({@code ON DELETE CASCADE}); the ingest counters have no foreign key and are deleted on their own. The usage
 * ledger ({@code usage_daily}) is kept (ADR 016), and so are the deletion request and the audit records.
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
            final UUID site = Objects.requireNonNull(request.siteId(), "a site deletion request has a site");
            jdbc.update("DELETE FROM ingest_daily_counts WHERE site_id = ?", site);
            // Only a site whose deletion was requested: a mistake elsewhere must not delete an active site.
            jdbc.update("DELETE FROM sites WHERE id = ? AND status = 'deleting'", site);
        }
    }

    @Override
    public boolean holdsData(final DeletionRequest request) {
        // Tracking keys and observed names and properties belong to environments, so none remain without them.
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM sites WHERE id = ?)
                    OR EXISTS (SELECT 1 FROM environments WHERE site_id = ?)
                    OR EXISTS (SELECT 1 FROM site_hostnames WHERE site_id = ?)
                    OR EXISTS (SELECT 1 FROM daily_salts WHERE site_id = ?)
                    OR EXISTS (SELECT 1 FROM ingest_daily_counts WHERE site_id = ?)
                """, Boolean.class, Collections.nCopies(5, request.siteId()).toArray()));
    }
}
