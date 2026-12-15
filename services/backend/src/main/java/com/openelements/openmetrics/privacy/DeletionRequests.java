package com.openelements.openmetrics.privacy;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Starts the deletion lifecycle (docs/ARCHITECTURE.md section 9.2, ADR 015): records deletion requests in
 * PostgreSQL ({@code deletion_requests}). The deletion job processes them later; the caller hides the data and
 * disables its keys in the same transaction.
 */
@Service
public class DeletionRequests {

    private final JdbcTemplate jdbc;

    DeletionRequests(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Records a request to delete a site and its data, due within 7 days.
     *
     * @param requestedBy the user who asked
     * @param organizationId the site's organization
     * @param siteId the site
     * @return the request
     */
    public DeletionRequest requestSiteDeletion(final UUID requestedBy, final UUID organizationId, final UUID siteId) {
        Objects.requireNonNull(requestedBy, "requestedBy must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(siteId, "siteId must not be null");
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO deletion_requests (scope, requested_by, organization_id, site_id)
                VALUES ('site', ?, ?, ?)
                RETURNING id, scope, site_id, status, requested_at, delete_by, completed_at
                """, DeletionRequests::deletionRequest, requestedBy, organizationId, siteId));
    }

    private static DeletionRequest deletionRequest(final ResultSet row, final int rowNumber) throws SQLException {
        return new DeletionRequest(
                row.getObject("id", UUID.class),
                row.getString("scope"),
                row.getObject("site_id", UUID.class),
                row.getString("status"),
                row.getTimestamp("requested_at").toInstant(),
                row.getTimestamp("delete_by").toInstant(),
                row.getTimestamp("completed_at") == null ? null : row.getTimestamp("completed_at").toInstant());
    }
}
