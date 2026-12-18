package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Starts the deletion lifecycle (docs/ARCHITECTURE.md section 9.2, ADR 015): records deletion requests in
 * PostgreSQL ({@code deletion_requests}). The deletion job processes them later; the caller hides the data and
 * disables its keys in the same transaction, and each request is recorded in the audit log (section 9.2).
 *
 * <p>Loaded where requests are made or processed (app and worker roles), not in ingest.
 */
@Service
@OnlyInRoles({Role.APP, Role.WORKER})
public class DeletionRequests {

    private final JdbcTemplate jdbc;

    private final AuditLog auditLog;

    DeletionRequests(final JdbcTemplate jdbc, final AuditLog auditLog) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
    }

    /**
     * Records a request to delete a site and its data, due within 7 days, with its audit record, in the caller's
     * transaction.
     *
     * @param requestedBy the user who asked
     * @param organizationId the site's organization
     * @param siteId the site
     * @return the request
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public DeletionRequest requestSiteDeletion(final UUID requestedBy, final UUID organizationId, final UUID siteId) {
        Objects.requireNonNull(requestedBy, "requestedBy must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(siteId, "siteId must not be null");
        final DeletionRequest request = Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO deletion_requests (scope, requested_by, organization_id, site_id)
                VALUES ('site', ?, ?, ?)
                RETURNING id, scope, site_id, status, requested_at, delete_by, completed_at
                """, DeletionRequests::deletionRequest, requestedBy, organizationId, siteId));
        auditLog.record(Actor.user(requestedBy), "deletion_request.created",
                Target.of(organizationId, "deletion_request", request.id()),
                Map.of("scope", request.scope(), "site_id", siteId.toString(),
                        "delete_by", request.deleteBy().toString()));
        return request;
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
