package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.jobs.JobQueue;
import com.openmetrics.jobs.JobRequest;
import java.sql.Array;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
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
    static final List<String> SITE_STORES = List.of("postgresql", "clickhouse", "query_cache", "object_storage");

    /**
     * The stores that hold an account's own data: its profile and memberships, and the organizations it is the only
     * member of. Their sites are deleted through site deletion requests ({@link DeletionScheduling}).
     */
    static final List<String> ACCOUNT_STORES = List.of("postgresql");

    /**
     * The stores that hold an organization's own data once its sites are deleted: its settings, members, plan and
     * billing customer.
     */
    static final List<String> ORGANIZATION_STORES = List.of("postgresql");

    /**
     * The stores that hold the events a data deletion deletes: the events, rollups and diagnostics in ClickHouse,
     * and the cached results. PostgreSQL holds no events.
     */
    static final List<String> DATA_STORES = List.of("clickhouse", "query_cache");

    /** The job that hides a data deletion's events at once ({@link DataDeletionHiding}). */
    static final String HIDING_JOB = "data-deletion-hide";

    private static final String COLUMNS = "id, scope, requested_by, organization_id, site_id, status, requested_at, "
            + "delete_by, completed_at, cancelled_at, environment, from_date, to_date, event_name, property_path, "
            + "property_value, received_before, deletes_environment";

    private final JdbcTemplate jdbc;

    private final AuditLog auditLog;

    private final JobQueue jobQueue;

    private final Duration environmentCutoff;

    DeletionRequests(final JdbcTemplate jdbc, final AuditLog auditLog, final JobQueue jobQueue,
            final PrivacyProperties properties) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
        this.jobQueue = Objects.requireNonNull(jobQueue, "jobQueue must not be null");
        this.environmentCutoff = Objects.requireNonNull(properties, "properties must not be null")
                .environmentDeletionCutoff();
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

    /**
     * Records a request to delete part of a site's data, due within 7 days, with a task per store and its audit
     * record, in the caller's transaction, and enqueues the job that hides the matching events at once
     * ({@value #HIDING_JOB}). The audit record names the criteria but not the property value, which may be personal
     * data.
     *
     * @param requestedBy the user who asked
     * @param organizationId the site's organization
     * @param siteId the site
     * @param criteria what is deleted, with a property value if a property is given
     * @return the request
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public DeletionRequest requestDataDeletion(final UUID requestedBy, final UUID organizationId, final UUID siteId,
            final DataCriteria criteria) {
        return requestDataDeletion(requestedBy, organizationId, siteId, criteria, false);
    }

    /**
     * Records the deletion of an environment's events, as {@link #requestDataDeletion} does, when the caller has
     * deleted the environment and its tracking keys in the same transaction. Ingest may still accept a cached key
     * for a while, so the request deletes the events received up to {@code openmetrics.privacy.environment-deletion-cutoff}
     * after it, and its hiding job runs then.
     *
     * @param requestedBy the user who asked
     * @param organizationId the site's organization
     * @param siteId the site
     * @param environment the deleted environment's name
     * @return the request
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public DeletionRequest requestEnvironmentDeletion(final UUID requestedBy, final UUID organizationId,
            final UUID siteId, final String environment) {
        Objects.requireNonNull(environment, "environment must not be null");
        return requestDataDeletion(requestedBy, organizationId, siteId,
                new DataCriteria(environment, null, null, null, null, null), true);
    }

    /**
     * Returns whether a data deletion of an environment of the site has not hidden its events yet: until then an
     * environment with that name must not be created again, or its new events could be deleted too.
     *
     * @param siteId the site
     * @param environment the environment's name
     * @return whether such a deletion is pending
     */
    public boolean environmentBeingDeleted(final UUID siteId, final String environment) {
        Objects.requireNonNull(siteId, "siteId must not be null");
        Objects.requireNonNull(environment, "environment must not be null");
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM deletion_requests
                               WHERE scope = 'data' AND site_id = ? AND environment = ? AND hidden_at IS NULL
                                 AND status NOT IN ('completed', 'cancelled'))
                """, Boolean.class, siteId, environment));
    }

    private DeletionRequest requestDataDeletion(final UUID requestedBy, final UUID organizationId, final UUID siteId,
            final DataCriteria criteria, final boolean deletesEnvironment) {
        Objects.requireNonNull(requestedBy, "requestedBy must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(siteId, "siteId must not be null");
        Objects.requireNonNull(criteria, "criteria must not be null");
        if (criteria.propertyPath() != null && criteria.propertyValue() == null) {
            throw new IllegalArgumentException("A property criterion needs its value");
        }
        final DeletionRequest request = Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO deletion_requests (scope, requested_by, organization_id, site_id, environment, from_date,
                    to_date, event_name, property_path, property_value, deletes_environment, received_before)
                VALUES ('data', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                        CASE WHEN ? THEN now() + make_interval(secs => ?) END)
                RETURNING\s""" + COLUMNS, DeletionRequests::deletionRequest, requestedBy, organizationId, siteId,
                criteria.environment(), date(criteria.from()), date(criteria.to()), criteria.eventName(),
                criteria.propertyPath(), criteria.propertyValue(), deletesEnvironment, deletesEnvironment,
                (double) environmentCutoff.toMillis() / 1000));
        final Map<String, String> details = new LinkedHashMap<>();
        details.put("scope", request.scope());
        details.put("site_id", siteId.toString());
        details.put("delete_by", request.deleteBy().toString());
        putIfPresent(details, "environment", criteria.environment());
        putIfPresent(details, "from", criteria.from() == null ? null : criteria.from().toString());
        putIfPresent(details, "to", criteria.to() == null ? null : criteria.to().toString());
        putIfPresent(details, "event_name", criteria.eventName());
        putIfPresent(details, "property_path", criteria.propertyPath());
        if (deletesEnvironment) {
            details.put("received_before", request.dataCutoff().toString());
        }
        created(request, DATA_STORES, details);
        jobQueue.enqueue(JobRequest.of(HIDING_JOB, Map.of("request_id", request.id().toString()))
                .withKey(HIDING_JOB + ":" + request.id())
                .withRunAt(request.dataCutoff()));
        return request;
    }

    private static void putIfPresent(final Map<String, String> details, final String key,
            final @Nullable String value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    /**
     * Locks an active site for a new data deletion, so concurrent requests count each other's open requests.
     *
     * @param siteId the site
     * @return the site's organization, or empty if there is no active site with this ID
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UUID> lockActiveSite(final UUID siteId) {
        Objects.requireNonNull(siteId, "siteId must not be null");
        return jdbc.query("SELECT organization_id FROM sites WHERE id = ? AND status = 'active' FOR UPDATE",
                (row, rowNumber) -> row.getObject(1, UUID.class), siteId).stream().findFirst();
    }

    /**
     * Returns the organization of an active site.
     *
     * @param siteId the site
     * @return the site's organization, or empty if there is no active site with this ID
     */
    public Optional<UUID> activeSiteOrganization(final UUID siteId) {
        Objects.requireNonNull(siteId, "siteId must not be null");
        return jdbc.query("SELECT organization_id FROM sites WHERE id = ? AND status = 'active'",
                (row, rowNumber) -> row.getObject(1, UUID.class), siteId).stream().findFirst();
    }

    /**
     * Returns how many data deletions of a site are open (neither completed nor cancelled).
     *
     * @param siteId the site
     * @return the number of open data deletions
     */
    public int openDataDeletions(final UUID siteId) {
        Objects.requireNonNull(siteId, "siteId must not be null");
        return Objects.requireNonNull(jdbc.queryForObject("""
                SELECT count(*) FROM deletion_requests
                WHERE scope = 'data' AND site_id = ? AND status NOT IN ('completed', 'cancelled')
                """, Integer.class, siteId));
    }

    /**
     * Returns a page of a site's data deletions, newest first: the open ones and those that ended after
     * {@code endedAfter}.
     *
     * @param siteId the site
     * @param afterId the last request of the previous page, or {@code null} for the first page
     * @param endedAfter the earliest end (completion or cancellation) of a listed request
     * @param limit the most requests to return
     * @return the requests
     */
    public List<DeletionRequest> dataDeletions(final UUID siteId, final @Nullable UUID afterId,
            final Instant endedAfter, final int limit) {
        Objects.requireNonNull(siteId, "siteId must not be null");
        Objects.requireNonNull(endedAfter, "endedAfter must not be null");
        return jdbc.query("SELECT " + COLUMNS + """
                 FROM deletion_requests
                WHERE scope = 'data' AND site_id = ?
                  AND coalesce(completed_at, cancelled_at, 'infinity') > ?
                  AND (CAST(? AS uuid) IS NULL OR id < ?)
                ORDER BY id DESC LIMIT ?
                """, DeletionRequests::deletionRequest, siteId, Timestamp.from(endedAfter), afterId, afterId, limit);
    }

    /**
     * Returns the local dates recorded when a data deletion's events were hidden.
     *
     * @param id the request
     * @return the dates, or empty if none were recorded yet
     */
    Optional<List<LocalDate>> hiddenDays(final UUID id) {
        final List<List<LocalDate>> found = jdbc.query("SELECT hidden_days FROM deletion_requests WHERE id = ?",
                (row, rowNumber) -> days(row.getArray(1)), id);
        return found.stream().filter(Objects::nonNull).findFirst();
    }

    private static @Nullable List<LocalDate> days(final @Nullable Array array) throws SQLException {
        return array == null ? null : Arrays.stream((Object[]) array.getArray())
                .map(day -> ((Date) day).toLocalDate()).toList();
    }

    /**
     * Records the local dates that held a data deletion's events, once: a retried hiding job keeps the first ones,
     * found before any event was hidden.
     *
     * @param id the request
     * @param days the dates
     */
    void recordHiddenDays(final UUID id, final List<LocalDate> days) {
        jdbc.update(connection -> {
            final PreparedStatement statement = connection.prepareStatement(
                    "UPDATE deletion_requests SET hidden_days = ? WHERE id = ? AND hidden_days IS NULL");
            statement.setArray(1, connection.createArrayOf("date", days.stream().map(Date::valueOf).toArray()));
            statement.setObject(2, id);
            return statement;
        });
    }

    /**
     * Records that a data deletion's events are hidden from queries.
     *
     * @param id the request
     */
    void recordHidden(final UUID id) {
        jdbc.update("UPDATE deletion_requests SET hidden_at = coalesce(hidden_at, now()) WHERE id = ?", id);
    }

    /**
     * Returns whether a data deletion's events were hidden.
     *
     * @param id the request
     * @return whether the hiding job has finished
     */
    boolean hidden(final UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM deletion_requests WHERE id = ? AND hidden_at IS NOT NULL)",
                Boolean.class, id));
    }

    /**
     * Clears the property values of data deletions completed before a time: once no backup holds the deleted data,
     * the value (which may be personal data) is no longer needed to apply the deletion again.
     *
     * @param completedBefore the latest completion whose value is cleared
     * @return the number of requests changed
     */
    int clearPropertyValues(final Instant completedBefore) {
        return jdbc.update("""
                UPDATE deletion_requests SET property_value = NULL
                WHERE scope = 'data' AND property_value IS NOT NULL AND completed_at < ?
                """, Timestamp.from(completedBefore));
    }

    private void created(final DeletionRequest request, final List<String> stores, final Map<String, String> details) {
        for (final String store : stores) {
            jdbc.update("INSERT INTO deletion_tasks (request_id, store) VALUES (?, ?)", request.id(), store);
        }
        auditLog.record(Actor.user(request.requestedBy()), "deletion_request.created", target(request), details);
    }

    /**
     * Records a request to delete an organization, due within 7 days, with its task and audit record, in the caller's
     * transaction. The caller removes the members and requests the deletion of the sites in the same transaction.
     *
     * @param requestedBy the owner who asked
     * @param organizationId the organization
     * @return the request
     * @throws org.springframework.dao.DuplicateKeyException if the organization's deletion is already open
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public DeletionRequest requestOrganizationDeletion(final UUID requestedBy, final UUID organizationId) {
        Objects.requireNonNull(requestedBy, "requestedBy must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        final DeletionRequest request = Objects.requireNonNull(jdbc.queryForObject(
                "INSERT INTO deletion_requests (scope, requested_by, organization_id) VALUES ('organization', ?, ?) "
                        + "RETURNING " + COLUMNS,
                DeletionRequests::deletionRequest, requestedBy, organizationId));
        created(request, ORGANIZATION_STORES, Map.of("scope", request.scope(),
                "delete_by", request.deleteBy().toString()));
        return request;
    }

    /**
     * Returns whether a deletion of one of the organization's sites is still open (neither completed nor cancelled).
     *
     * @param organizationId the organization
     * @return whether one is open
     */
    public boolean hasOpenSiteDeletionsOf(final UUID organizationId) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM deletion_requests
                               WHERE scope = 'site' AND organization_id = ? AND status NOT IN ('completed', 'cancelled'))
                """, Boolean.class, organizationId));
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
                instant(row.getTimestamp("cancelled_at")),
                DeletionRequest.DATA.equals(row.getString("scope")) ? new DataCriteria(
                        row.getString("environment"),
                        row.getObject("from_date", LocalDate.class),
                        row.getObject("to_date", LocalDate.class),
                        row.getString("event_name"),
                        row.getString("property_path"),
                        row.getString("property_value")) : null,
                instant(row.getTimestamp("received_before")),
                row.getBoolean("deletes_environment"));
    }

    private static @Nullable Date date(final @Nullable LocalDate date) {
        return date == null ? null : Date.valueOf(date);
    }

    private static @Nullable Instant instant(final @Nullable Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
