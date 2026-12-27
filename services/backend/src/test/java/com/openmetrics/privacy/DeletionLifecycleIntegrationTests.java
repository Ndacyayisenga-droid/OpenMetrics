package com.openmetrics.privacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.Jobs;
import com.openmetrics.audit.Actor;
import com.openmetrics.usage.UsageMetering;
import java.sql.Date;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The deletion lifecycle in PostgreSQL (and ClickHouse for the usage ledger): a site deletion request with a task
 * per store, its moves through the states with an audit record each, and {@link DeletionScheduling}, which closes the
 * site's open usage days before scheduling it. Each test uses a new organization with its own sites, deleted
 * afterwards with its requests and audit records; ledger rows stay (they cannot be deleted).
 */
@SpringBootTest
class DeletionLifecycleIntegrationTests extends AbstractIntegrationTest {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    @Autowired
    private DeletionRequests requests;

    @Autowired
    private DeletionScheduling scheduling;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private Jobs jobs;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    private final UUID user = UUID.randomUUID();

    private UUID organization;

    @BeforeEach
    void createOrganization() {
        organization = jdbc.queryForObject("INSERT INTO organizations (name) VALUES ('Deletion tests') RETURNING id",
                UUID.class);
    }

    @AfterEach
    void deleteOrganization() {
        jdbc.update("DELETE FROM deletion_tasks WHERE request_id IN (SELECT id FROM deletion_requests WHERE organization_id = ?)",
                organization);
        jdbc.update("DELETE FROM deletion_requests WHERE organization_id = ?", organization);
        jdbc.update("DELETE FROM audit_log WHERE organization_id = ?", organization);
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
    }

    private UUID site() {
        return jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) VALUES (?, 'Shop', 'UTC') "
                + "RETURNING id", UUID.class, organization);
    }

    private DeletionRequest requested(final UUID site) {
        return transactions.execute(status -> requests.requestSiteDeletion(user, organization, site));
    }

    private boolean move(final DeletionRequest request, final DeletionStatus from, final DeletionStatus to) {
        return Boolean.TRUE.equals(transactions.execute(status -> requests.move(request.id(), from, to, Actor.system())));
    }

    private DeletionStatus status(final DeletionRequest request) {
        return requests.find(request.id()).orElseThrow().status();
    }

    /** The request's audit records: actor type, action, and the from and to states, oldest first. */
    private List<String> audit(final DeletionRequest request) {
        return jdbc.queryForList("""
                SELECT actor_type || ' ' || action || coalesce(' ' || (details ->> 'from') || '>' || (details ->> 'to'), '')
                FROM audit_log WHERE target_type = 'deletion_request' AND target_id = ? ORDER BY occurred_at, id
                """, String.class, request.id());
    }

    @Test
    void shouldRecordASiteDeletionWithAPendingTaskPerStore() {
        // WHEN
        final DeletionRequest request = requested(site());

        // THEN
        assertThat(request.status()).as("status").isEqualTo(DeletionStatus.REQUESTED);
        assertThat(request.organizationId()).as("organization").isEqualTo(organization);
        assertThat(jdbc.queryForObject("SELECT status FROM sites WHERE id = ?", String.class, request.siteId()))
                .as("site status").isEqualTo("deleting");
        assertThat(jdbc.queryForList("SELECT store || ' ' || status FROM deletion_tasks WHERE request_id = ? ORDER BY store",
                String.class, request.id())).as("tasks")
                .containsExactly("clickhouse pending", "object_storage pending", "postgresql pending",
                        "query_cache pending");
        assertThat(audit(request)).as("audit records").containsExactly("user deletion_request.created");
    }

    @Test
    void shouldMoveThroughTheLifecycleWithAnAuditRecordPerChange() {
        // GIVEN
        final DeletionRequest request = requested(site());

        // WHEN
        final List<Boolean> moved = List.of(
                move(request, DeletionStatus.REQUESTED, DeletionStatus.SCHEDULED),
                move(request, DeletionStatus.SCHEDULED, DeletionStatus.RUNNING),
                move(request, DeletionStatus.RUNNING, DeletionStatus.FAILED),
                move(request, DeletionStatus.FAILED, DeletionStatus.RUNNING),
                move(request, DeletionStatus.RUNNING, DeletionStatus.VERIFYING),
                move(request, DeletionStatus.VERIFYING, DeletionStatus.COMPLETED));

        // THEN
        assertThat(moved).as("moves").containsOnly(true);
        final DeletionRequest completed = requests.find(request.id()).orElseThrow();
        assertThat(completed.status()).as("status").isEqualTo(DeletionStatus.COMPLETED);
        assertThat(completed.completedAt()).as("completed at").isNotNull();
        assertThat(completed.cancelledAt()).as("cancelled at").isNull();
        assertThat(audit(request)).as("audit records").containsExactly(
                "user deletion_request.created",
                "system deletion_request.status_changed requested>scheduled",
                "system deletion_request.status_changed scheduled>running",
                "system deletion_request.status_changed running>failed",
                "system deletion_request.status_changed failed>running",
                "system deletion_request.status_changed running>verifying",
                "system deletion_request.status_changed verifying>completed");
    }

    @Test
    void shouldCancelARequestBeforeItRuns() {
        // GIVEN
        final DeletionRequest request = requested(site());
        move(request, DeletionStatus.REQUESTED, DeletionStatus.SCHEDULED);

        // WHEN
        final boolean cancelled = Boolean.TRUE.equals(transactions.execute(status -> requests.move(request.id(),
                DeletionStatus.SCHEDULED, DeletionStatus.CANCELLED, Actor.user(user))));

        // THEN
        assertThat(cancelled).as("cancelled").isTrue();
        final DeletionRequest found = requests.find(request.id()).orElseThrow();
        assertThat(found.status()).as("status").isEqualTo(DeletionStatus.CANCELLED);
        assertThat(found.cancelledAt()).as("cancelled at").isNotNull();
        assertThat(found.completedAt()).as("completed at").isNull();
        assertThat(audit(request)).as("audit records")
                .endsWith("user deletion_request.status_changed scheduled>cancelled");
    }

    @Test
    void shouldMoveARequestOnlyFromTheStateItIsIn() {
        // GIVEN
        final DeletionRequest request = requested(site());
        move(request, DeletionStatus.REQUESTED, DeletionStatus.SCHEDULED);

        // WHEN: a second caller moves it from the state it was in before
        final boolean again = move(request, DeletionStatus.REQUESTED, DeletionStatus.SCHEDULED);
        final boolean unknown = Boolean.TRUE.equals(transactions.execute(status -> requests.move(UUID.randomUUID(),
                DeletionStatus.REQUESTED, DeletionStatus.SCHEDULED, Actor.system())));

        // THEN
        assertThat(again).as("moved again").isFalse();
        assertThat(unknown).as("moved an unknown request").isFalse();
        assertThat(audit(request)).as("audit records").containsExactly("user deletion_request.created",
                "system deletion_request.status_changed requested>scheduled");
    }

    @Test
    void shouldRefuseAMoveTheLifecycleDoesNotAllow() {
        // GIVEN
        final DeletionRequest request = requested(site());

        // WHEN / THEN
        assertThatThrownBy(() -> move(request, DeletionStatus.REQUESTED, DeletionStatus.COMPLETED))
                .as("requested → completed").isInstanceOf(IllegalArgumentException.class);
        assertThat(status(request)).as("status").isEqualTo(DeletionStatus.REQUESTED);
    }

    @Test
    void shouldRefuseToMoveOutsideATransaction() {
        // GIVEN
        final DeletionRequest request = requested(site());

        // WHEN / THEN
        assertThatThrownBy(() -> requests.move(request.id(), DeletionStatus.REQUESTED, DeletionStatus.SCHEDULED,
                Actor.system())).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> requests.requestSiteDeletion(user, organization, site()))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(status(request)).as("status").isEqualTo(DeletionStatus.REQUESTED);
    }

    @Test
    void shouldCloseTheSitesOpenUsageDaysBeforeSchedulingIt() {
        // GIVEN: an event received today, so today is still open in the usage ledger
        final UUID site = site();
        final Instant now = Instant.now();
        new JdbcTemplate(clickHouse).update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, is_bot,
                    validation_status, ingest_version)
                VALUES (?, 'production', ?, ?, ?, ?, 'pageview', false, 'valid', 'test')
                """, site.toString(), now.atZone(ZoneOffset.UTC).toLocalDate().toString(), TIMESTAMP.format(now),
                TIMESTAMP.format(now), UUID.randomUUID().toString());
        final DeletionRequest request = requested(site);

        // WHEN
        scheduling.scheduleRequested();

        // THEN
        assertThat(jdbc.queryForObject("""
                SELECT billable_events FROM usage_daily WHERE site_id = ? AND day = ? AND kind = 'metered'
                """, Long.class, site, Date.valueOf(LocalDate.now(ZoneOffset.UTC)))).as("today's billable events")
                .isEqualTo(1L);
        assertThat(status(request)).as("status").isEqualTo(DeletionStatus.SCHEDULED);
        assertThat(audit(request)).as("audit records")
                .endsWith("system deletion_request.status_changed requested>scheduled");
    }

    @Test
    void shouldLeaveARequestRequestedWhenItsUsageCannotBeClosed() {
        // GIVEN: the ledger refuses one of two sites
        final UUID failing = site();
        final DeletionRequest stuck = requested(failing);
        final DeletionRequest other = requested(site());
        final UsageMetering usage = mock(UsageMetering.class);
        doThrow(new IllegalStateException("ClickHouse is unavailable")).when(usage).closeOpenDays(failing);

        // WHEN
        final int scheduled = new DeletionScheduling(requests, usage, transactionManager, jobs, jdbc,
                Clock.systemUTC(), new PrivacyProperties(Duration.ofHours(24))).scheduleRequested();

        // THEN: the other request is scheduled; the failing one is tried again at the next run
        assertThat(status(stuck)).as("status of the failing request").isEqualTo(DeletionStatus.REQUESTED);
        assertThat(status(other)).as("status of the other request").isEqualTo(DeletionStatus.SCHEDULED);
        assertThat(scheduled).as("scheduled requests").isGreaterThanOrEqualTo(1);
        assertThat(audit(stuck)).as("audit records of the failing request")
                .containsExactly("user deletion_request.created");
    }
}
