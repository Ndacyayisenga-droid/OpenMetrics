package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The deletion lifecycle's requests (docs/ARCHITECTURE.md section 9.2, ADR 015) in PostgreSQL
 * ({@code deletion_requests}, {@code deletion_tasks}): records them with one task per store, reads them, and moves
 * them through their states ({@link DeletionStatus}). A site deletion hides the site and disables its tracking keys
 * in the same transaction as the request. Each request and each change of its state is recorded in the audit log.
 *
 * <p>Loaded where requests are made or processed (app and worker roles), not in ingest.
 */
@Service
@OnlyInRoles({Role.APP, Role.WORKER})
public class DeletionRequests {

    /**
     * The stores that hold a site's data in Phase 1, one task each. Object storage gets a task once it holds site
     * data (exports, Phase 4); the usage ledger is kept (ADR 016) and backups are not edited (ADR 015).
     */
    static final List<String> SITE_STORES = List.of("postgresql", "clickhouse", "query_cache");

    /**
     * The stores that hold an account's own data: its profile and memberships, and the organizations it is the only
     * member of. Their sites are deleted through site deletion requests ({@link DeletionScheduling}).
     */
    static final List<String> ACCOUNT_STORES = List.of("postgresql");

    private static final String COLUMNS =
            "id, scope, requested_by, organization_id, site_id, status, requested_at, delete_by, completed_at, cancelled_at";

    private final JdbcTemplate jdbc;

    private final AuditLog auditLog;

    DeletionRequests(final JdbcTemplate jdbc, final AuditLog auditLog) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
    }

    /**
     * Records a request to delete a site and its data, due within 7 days, with a task per store and its audit
     * record, in the caller's transaction. The site is hidden at once: its status becomes {@code deleting}, its
     * hostnames are freed for other sites and its tracking keys expire.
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
        jdbc.update("UPDATE sites SET status = 'deleting' WHERE id = ?", siteId);
        jdbc.update("DELETE FROM site_hostnames WHERE site_id = ?", siteId);
        jdbc.update("""
                UPDATE tracking_keys SET expires_at = now()
                WHERE environment_id IN (SELECT id FROM environments WHERE site_id = ?)
                  AND (expires_at IS NULL OR expires_at > now())
                """, siteId);
        final DeletionRequest request = Objects.requireNonNull(jdbc.queryForObject(
                "INSERT INTO deletion_requests (scope, requested_by, organization_id, site_id) VALUES ('site', ?, ?, ?) "
                        + "RETURNING " + COLUMNS,
                DeletionRequests::deletionRequest, requestedBy, organizationId, siteId));
        created(request, SITE_STORES, Map.of("scope", request.scope(), "site_id", siteId.toString(),
                "delete_by", request.deleteBy().toString()));
        return request;
    }

    /**
     * Records a request to delete the user's account, due within 7 days, with its task and audit record, in the
     * caller's transaction. The caller blocks the account in the same transaction.
     *
     * @param userId the user, who deletes their own account
     * @return the request
     * @throws org.springframework.dao.DuplicateKeyException if the account's deletion is already open
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public DeletionRequest requestAccountDeletion(final UUID userId) {
        Objects.requireNonNull(userId, "userId must not be null");
        final DeletionRequest request = Objects.requireNonNull(jdbc.queryForObject(
                "INSERT INTO deletion_requests (scope, requested_by) VALUES ('account', ?) RETURNING " + COLUMNS,
                DeletionRequests::deletionRequest, userId));
        created(request, ACCOUNT_STORES, Map.of("scope", request.scope(), "delete_by", request.deleteBy().toString()));
        return request;
    }

    private void created(final DeletionRequest request, final List<String> stores, final Map<String, String> details) {
        for (final String store : stores) {
            jdbc.update("INSERT INTO deletion_tasks (request_id, store) VALUES (?, ?)", request.id(), store);
        }
        auditLog.record(Actor.user(request.requestedBy()), "deletion_request.created", target(request), details);
    }

    /**
     * Returns whether a site deletion the user asked for is still open (neither completed nor cancelled).
     *
     * @param userId the user
     * @return whether one is open
     */
    public boolean hasOpenSiteDeletions(final UUID userId) {
        Objects.requireNonNull(userId, "userId must not be null");
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM deletion_requests
                               WHERE scope = 'site' AND requested_by = ? AND status NOT IN ('completed', 'cancelled'))
                """, Boolean.class, userId));
    }

    /**
     * Returns a request.
     *
     * @param id the request
     * @return the request, or empty if there is none with this ID
     */
    public Optional<DeletionRequest> find(final UUID id) {
        Objects.requireNonNull(id, "id must not be null");
        return jdbc.query("SELECT " + COLUMNS + " FROM deletion_requests WHERE id = ?",
                DeletionRequests::deletionRequest, id).stream().findFirst();
    }

    /**
     * Returns the requests in a state, oldest first.
     *
     * @param status the state
     * @param limit the most requests to return
     * @return the requests
     */
    public List<DeletionRequest> inStatus(final DeletionStatus status, final int limit) {
        Objects.requireNonNull(status, "status must not be null");
        return jdbc.query("SELECT " + COLUMNS + " FROM deletion_requests WHERE status = ? ORDER BY requested_at LIMIT ?",
                DeletionRequests::deletionRequest, status.stored(), limit);
    }

    /**
     * Moves a request from one state to the next, with its audit record, in the caller's transaction. The move
     * happens only if the request is still in {@code from}: of two callers moving the same request, one wins.
     *
     * @param id the request
     * @param from the state the request must be in
     * @param to the next state
     * @param actor who moves it, for example {@link Actor#system()} for the deletion job
     * @return whether the request was moved; {@code false} if it does not exist or is no longer in {@code from}
     * @throws IllegalArgumentException if the lifecycle does not allow moving from {@code from} to {@code to}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean move(final UUID id, final DeletionStatus from, final DeletionStatus to, final Actor actor) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(from, "from must not be null");
        Objects.requireNonNull(to, "to must not be null");
        Objects.requireNonNull(actor, "actor must not be null");
        if (!from.canMoveTo(to)) {
            throw new IllegalArgumentException("A deletion request cannot move from " + from.stored() + " to "
                    + to.stored() + ".");
        }
        final List<DeletionRequest> moved = jdbc.query("""
                UPDATE deletion_requests
                SET status = ?,
                    completed_at = CASE WHEN ? = 'completed' THEN now() END,
                    cancelled_at = CASE WHEN ? = 'cancelled' THEN now() END
                WHERE id = ? AND status = ?
                RETURNING\s""" + COLUMNS, DeletionRequests::deletionRequest,
                to.stored(), to.stored(), to.stored(), id, from.stored());
        if (moved.isEmpty()) {
            return false;
        }
        auditLog.record(actor, "deletion_request.status_changed", target(moved.getFirst()),
                Map.of("from", from.stored(), "to", to.stored()));
        return true;
    }

    private static Target target(final DeletionRequest request) {
        return new Target(request.organizationId(), "deletion_request", request.id());
    }

    private static DeletionRequest deletionRequest(final ResultSet row, final int rowNumber) throws SQLException {
        return new DeletionRequest(
                row.getObject("id", UUID.class),
                row.getString("scope"),
                row.getObject("requested_by", UUID.class),
                row.getObject("organization_id", UUID.class),
                row.getObject("site_id", UUID.class),
                DeletionStatus.of(row.getString("status")),
                row.getTimestamp("requested_at").toInstant(),
                row.getTimestamp("delete_by").toInstant(),
                instant(row.getTimestamp("completed_at")),
                instant(row.getTimestamp("cancelled_at")));
    }

    private static @Nullable Instant instant(final @Nullable Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
