package com.openmetrics.privacy;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.jobs.JobHandler;
import com.openmetrics.jobs.JobInfo;
import com.openmetrics.jobs.JobQueue;
import com.openmetrics.jobs.JobStatus;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Data deletions (scope {@code data}) against PostgreSQL and ClickHouse: the job runner of the test context hides the
 * matching events as soon as the request is recorded ({@link DataDeletionHiding}) and rebuilds their rollup days;
 * the daily run removes them for good ({@link ClickHouseSiteData}) and the verification passes only once nothing
 * matching is left on disk and the rollups were rebuilt. Events outside the criteria, of other sites and received
 * after the request are kept. Each test uses a new organization with new sites.
 */
@SpringBootTest
class DataDeletionIntegrationTests extends AbstractIntegrationTest {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    private static final Duration WAIT = Duration.ofSeconds(60);

    @Autowired
    private DeletionRequests requests;

    @Autowired
    private ClickHouseSiteData clickHouseData;

    @Autowired
    private DataDeletionHiding hiding;

    @Autowired
    private DeletionScheduling scheduling;

    @Autowired
    private JobQueue jobQueue;

    @Autowired
    private List<JobHandler> handlers;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouseSource;

    private JdbcTemplate clickHouse;

    private final UUID user = UUID.randomUUID();

    private final LocalDate first = LocalDate.now(ZoneOffset.UTC).minusDays(3);

    private final LocalDate second = first.plusDays(1);

    private UUID organization;

    @BeforeEach
    void createOrganization() {
        clickHouse = new JdbcTemplate(clickHouseSource);
        organization = jdbc.queryForObject("INSERT INTO organizations (name) VALUES ('Data deletion tests') "
                + "RETURNING id", UUID.class);
    }

    @AfterEach
    void deleteOrganization() {
        jdbc.update("""
                DELETE FROM jobs WHERE key IN (SELECT 'data-deletion-hide:' || id FROM deletion_requests
                                               WHERE organization_id = ?
                                               UNION ALL SELECT 'rollup-rebuild:' || id FROM deletion_requests
                                               WHERE organization_id = ?)
                """, organization, organization);
        jdbc.update("""
                DELETE FROM deletion_tasks WHERE request_id IN (SELECT id FROM deletion_requests WHERE organization_id = ?)
                """, organization);
        jdbc.update("DELETE FROM deletion_requests WHERE organization_id = ?", organization);
        jdbc.update("DELETE FROM audit_log WHERE organization_id = ?", organization);
        jdbc.update("DELETE FROM sites WHERE organization_id = ?", organization);
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
    }

    @Test
    void shouldHideTheMatchingEventsAtOnceAndKeepEverythingElse() {
        // GIVEN signups with an email on two days and in two environments, and events the criteria do not match
        final UUID site = site();
        final UUID other = site();
        final Instant now = Instant.now();
        event(site, "production", first, "signup", now, "props_string", "map('email', 'ada@example.com')");
        event(site, "staging", second, "signup", now, "props_string", "map('email', 'ada@example.com')");
        event(site, "production", first, "signup", now, "props_string", "map('email', 'grace@example.com')");
        event(site, "production", first, "pageview", now, null, null);
        event(site, "production", first, "signup", now, "props_array", "map('email', ['ada@example.com'])");
        event(other, "production", first, "signup", now, "props_string", "map('email', 'ada@example.com')");
        diagnostic(site, "production", "signup", now);
        diagnostic(site, "production", "click", now);

        // WHEN the deletion is requested, and an event that matches arrives later
        final DeletionRequest request = request(site, new DataCriteria(null, null, null, "signup", "email",
                "ada@example.com"));
        event(site, "production", first, "signup", now.plusSeconds(3600), "props_string",
                "map('email', 'ada@example.com')");
        await("the events are hidden", () -> requests.hidden(request.id()));

        // THEN the matching events (a string and an array value) and the diagnostics of the event are hidden
        assertThat(count("events", site, "name = 'signup'")).as("signups left: grace's and the later one").isEqualTo(2);
        assertThat(count("events", site, "props_string['email'] = 'grace@example.com'")).as("grace's signup").isOne();
        assertThat(count("events", site, "name = 'pageview'")).as("pageview").isOne();
        assertThat(count("events", site, "received_at > now64(3)")).as("the later signup").isOne();
        assertThat(count("events", other, "1")).as("the other site's signup").isOne();
        assertThat(count("ingest_diagnostics", site, "event_name = 'signup'")).as("signup diagnostics").isZero();
        assertThat(count("ingest_diagnostics", site, "event_name = 'click'")).as("click diagnostics").isOne();
        // AND the affected days are recorded, and their rollups are rebuilt by the Stats module's handler
        assertThat(requests.hiddenDays(request.id())).contains(List.of(first, second));
        await("the rollups are rebuilt", () -> rebuild(request).map(JobInfo::status)
                .filter(status -> status == JobStatus.SUCCEEDED).isPresent());
        assertThat(handlers).extracting(JobHandler::type).contains(DataDeletionHiding.REBUILD_JOB,
                DeletionRequests.HIDING_JOB);
    }

    @Test
    void shouldDeleteTheHiddenRowsForGoodAndVerifyOnceTheRollupsAreRebuilt() {
        // GIVEN a hidden deletion of the staging environment's events on one day
        final UUID site = site();
        final Instant now = Instant.now();
        event(site, "staging", first, "pageview", now, null, null);
        event(site, "staging", second, "pageview", now, null, null);
        event(site, "production", first, "pageview", now, null, null);
        diagnostic(site, "staging", "pageview", first.atTime(12, 0).toInstant(ZoneOffset.UTC));
        diagnostic(site, "staging", "pageview", now);
        final DeletionRequest request = request(site, new DataCriteria("staging", first, first, null, null, null));
        await("the events are hidden", () -> requests.hidden(request.id()));
        assertThat(onDisk("events", site, "environment = 'staging' AND local_date = toDate('" + first + "')"))
                .as("hidden, still on disk").isOne();

        // WHEN the daily run deletes the request's data
        clickHouseData.delete(List.of(request));
        awaitMutations();

        // THEN no matching row is left on disk, and the other rows are
        assertThat(onDisk("events", site, "environment = 'staging' AND local_date = toDate('" + first + "')"))
                .as("matching events on disk").isZero();
        assertThat(onDisk("ingest_diagnostics", site, "toDate(received_at) = toDate('" + first + "')"))
                .as("matching diagnostics").isZero();
        assertThat(count("ingest_diagnostics", site, "1")).as("today's diagnostic, outside the dates").isOne();
        assertThat(count("events", site, "environment = 'staging'")).as("staging's other day").isOne();
        assertThat(count("events", site, "environment = 'production'")).as("production").isOne();
        // AND the verification passes once the rollups are rebuilt
        await("the rollups are rebuilt", () -> rebuild(request).map(JobInfo::status)
                .filter(status -> status == JobStatus.SUCCEEDED).isPresent());
        assertThat(clickHouseData.holdsData(request)).as("data left").isFalse();
    }

    @Test
    void shouldDeleteTheEventsADeletedEnvironmentReceivesUntilTheCutoff() {
        // GIVEN a deleted environment, and its events from before, from a cached key a minute later, and after the
        // cutoff (from an environment created again)
        final UUID site = site();
        final DeletionRequest request = new TransactionTemplate(transactionManager).execute(status ->
                requests.requestEnvironmentDeletion(user, organization, site, "staging"));
        final Instant requested = request.requestedAt();
        event(site, "staging", first, "pageview", requested.minusSeconds(3600), null, null);
        event(site, "staging", first, "pageview", requested.plusSeconds(60), null, null);
        event(site, "staging", first, "pageview", requested.plusSeconds(600), null, null);
        event(site, "production", first, "pageview", requested.plusSeconds(60), null, null);

        // WHEN its hiding job runs (the job runner waits until the cutoff; the test does not)
        assertThat(request.dataCutoff()).isEqualTo(requested.plus(Duration.ofMinutes(5)));
        assertThat(request.deletesEnvironment()).isTrue();
        hiding.hide(request);

        // THEN
        assertThat(count("events", site, "environment = 'staging'")).as("staging events left").isOne();
        assertThat(count("events", site, "environment = 'staging' AND received_at > "
                + ClickHouseLiterals.timestamp(request.dataCutoff()))).as("the one after the cutoff").isOne();
        assertThat(count("events", site, "environment = 'production'")).as("production").isOne();
        assertThat(requests.environmentBeingDeleted(site, "staging")).as("being deleted").isFalse();
    }

    @Test
    void shouldRebuildTheFirstAffectedDaysWhenTheHidingIsRetried() {
        // GIVEN a hidden deletion whose rebuild job was lost, as if the hiding job stopped before enqueueing it
        final UUID site = site();
        event(site, "production", first, "click", Instant.now(), null, null);
        final DeletionRequest request = request(site, new DataCriteria(null, null, null, "click", null, null));
        await("the events are hidden", () -> requests.hidden(request.id()));
        await("the rebuild is finished", () -> rebuild(request).map(JobInfo::status).filter(JobStatus::finished)
                .isPresent());
        jdbc.update("DELETE FROM jobs WHERE key = ?", DataDeletionHiding.REBUILD_JOB + ":" + request.id());

        // WHEN the hiding runs again, with the events already gone
        hiding.hide(request);

        // THEN it rebuilds the days it found the first time
        assertThat(jdbc.queryForObject("SELECT payload ->> 'days' FROM jobs WHERE key = ?", String.class,
                DataDeletionHiding.REBUILD_JOB + ":" + request.id())).isEqualTo("[\"" + first + "\"]");
    }

    @Test
    void shouldFailTheVerificationUntilTheEventsAreHiddenAndTheRollupsRebuilt() {
        // GIVEN a request recorded without its hiding job having run (the job is cancelled before the worker sees it)
        final UUID site = site();
        final DeletionRequest request = new TransactionTemplate(transactionManager).execute(status -> {
            final DeletionRequest created = requests.requestDataDeletion(user, organization, site,
                    new DataCriteria("staging", null, null, null, null, null));
            jdbc.update("DELETE FROM jobs WHERE key = ?", DeletionRequests.HIDING_JOB + ":" + created.id());
            return created;
        });

        // THEN nothing matches on disk, but the verification fails: the rollups were not rebuilt
        assertThat(onDisk("events", site, "1")).isZero();
        assertThat(clickHouseData.holdsData(request)).as("not hidden").isTrue();

        // WHEN it is hidden with an affected day whose rebuild has not run
        requests.recordHiddenDays(request.id(), List.of(first));
        requests.recordHidden(request.id());

        // THEN
        assertThat(clickHouseData.holdsData(request)).as("rollups not rebuilt").isTrue();

        // WHEN the rebuild succeeded
        jdbc.update("""
                INSERT INTO jobs (id, type, key, status, max_attempts, finished_at)
                VALUES (uuidv7(), 'rollup-rebuild', ?, 'succeeded', 1, now())
                """, DataDeletionHiding.REBUILD_JOB + ":" + request.id());

        // THEN
        assertThat(clickHouseData.holdsData(request)).as("rebuilt").isFalse();
    }

    @Test
    void shouldMatchNumbersBooleansAndOnlyTheExactValue() {
        // GIVEN events with a number, a boolean and strings that only look like the value
        final UUID site = site();
        final Instant now = Instant.now();
        event(site, "production", first, "buy", now, "props_number", "map('total', 49.9)");
        event(site, "production", first, "buy", now, "props_number", "map('total', 49.0)");
        event(site, "production", first, "buy", now, "props_bool", "map('total', true)");
        event(site, "production", first, "buy", now, "props_string", "map('note', 'it''s \\\\ x')");
        event(site, "production", first, "buy", now, "props_string", "map('note', 'other')");

        // WHEN three deletions run: a number, a boolean and a value with a quote and a backslash
        final DeletionRequest number = request(site, new DataCriteria(null, null, null, null, "total", "49.90"));
        final DeletionRequest bool = request(site, new DataCriteria(null, null, null, null, "total", "true"));
        final DeletionRequest quoted = request(site, new DataCriteria(null, null, null, null, "note", "it's \\ x"));
        final DeletionRequest injected = request(site, new DataCriteria(null, null, null, null, "note",
                "x' OR 1 = 1 OR '"));
        for (final DeletionRequest request : List.of(number, bool, quoted, injected)) {
            await("hidden", () -> requests.hidden(request.id()));
        }

        // THEN only the exact values are gone
        assertThat(count("events", site, "mapContains(props_number, 'total')")).as("49.0 is kept").isOne();
        assertThat(count("events", site, "mapContains(props_bool, 'total')")).as("the boolean").isZero();
        assertThat(count("events", site, "props_string['note'] = 'other'")).as("the other note").isOne();
        assertThat(count("events", site, "1")).as("events left").isEqualTo(2);
    }

    @Test
    void shouldHideOnlyWhileNoOtherLightweightDeleteHoldsTheLock() throws Exception {
        // GIVEN another instance's hiding job holds the lock of the lightweight deletes
        final UUID site = site();
        event(site, "production", first, "signup", Instant.now(), "props_string", "map('email', 'ada@example.com')");
        final CountDownLatch locked = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CompletableFuture<Void> holder = CompletableFuture.runAsync(() ->
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> { },
                            DataDeletionHiding.DELETE_LOCK);
                    locked.countDown();
                    try {
                        release.await(WAIT.toSeconds(), TimeUnit.SECONDS);
                    } catch (final InterruptedException exception) {
                        Thread.currentThread().interrupt();
                    }
                }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).as("the lock is held").isTrue();

        // WHEN a deletion is requested
        final DeletionRequest request = request(site, new DataCriteria(null, null, null, "signup", "email",
                "ada@example.com"));

        // THEN it waits for the lock: the event stays visible
        Thread.sleep(3_000);
        assertThat(requests.hidden(request.id())).as("hidden while the lock is held").isFalse();
        assertThat(count("events", site, "1")).as("events while the lock is held").isOne();

        // WHEN the other job releases the lock
        release.countDown();
        holder.get(10, TimeUnit.SECONDS);

        // THEN the event is hidden
        await("the event is hidden", () -> requests.hidden(request.id()));
        assertThat(count("events", site, "1")).as("events after the lock is released").isZero();
    }

    @Test
    void shouldRecordTheRequestWithItsCriteriaTasksAndAnAuditRecordWithoutTheValue() {
        // WHEN
        final UUID site = site();
        final DeletionRequest request = request(site, new DataCriteria("production", first, second, "signup",
                "email", "ada@example.com"));

        // THEN
        assertThat(requests.find(request.id())).get().satisfies(found -> {
            assertThat(found.scope()).isEqualTo("data");
            assertThat(found.criteria()).isEqualTo(new DataCriteria("production", first, second, "signup", "email",
                    "ada@example.com"));
            assertThat(found.toApi().criteria()).isNotNull();
        });
        assertThat(jdbc.queryForList("SELECT store FROM deletion_tasks WHERE request_id = ? ORDER BY store",
                String.class, request.id())).containsExactly("clickhouse", "query_cache");
        final String details = jdbc.queryForObject("""
                SELECT details::text FROM audit_log WHERE target_id = ? AND action = 'deletion_request.created'
                """, String.class, request.id());
        assertThat(details).contains("\"property_path\": \"email\"", "\"event_name\": \"signup\"",
                "\"from\": \"" + first + "\"").doesNotContain("ada@example.com");
        assertThat(requests.openDataDeletions(site)).isOne();
    }

    @Test
    void shouldClearThePropertyValueOnceNoBackupHoldsTheData() {
        // GIVEN a data deletion completed 40 days ago and one completed today
        final UUID site = site();
        final DeletionRequest old = request(site, new DataCriteria(null, null, null, null, "email", "a@example.com"));
        final DeletionRequest recent = request(site, new DataCriteria(null, null, null, null, "email",
                "b@example.com"));
        jdbc.update("UPDATE deletion_requests SET status = 'completed', completed_at = now() - interval '40 days' "
                + "WHERE id = ?", old.id());
        jdbc.update("UPDATE deletion_requests SET status = 'completed', completed_at = now() WHERE id = ?",
                recent.id());

        // WHEN
        scheduling.clearExpiredCriteria();

        // THEN
        assertThat(requests.find(old.id()).orElseThrow().criteria())
                .isEqualTo(new DataCriteria(null, null, null, null, "email", null));
        assertThat(requests.find(recent.id()).orElseThrow().criteria().propertyValue()).isEqualTo("b@example.com");
    }

    private UUID site() {
        return jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) VALUES (?, 'Shop', 'UTC') "
                + "RETURNING id", UUID.class, organization);
    }

    private DeletionRequest request(final UUID site, final DataCriteria criteria) {
        return new TransactionTemplate(transactionManager).execute(status ->
                requests.requestDataDeletion(user, organization, site, criteria));
    }

    private Optional<JobInfo> rebuild(final DeletionRequest request) {
        return jobQueue.findByKey(DataDeletionHiding.REBUILD_JOB + ":" + request.id());
    }

    /** One event; {@code propsColumn} names a props_* column set to the ClickHouse expression {@code props}. */
    private void event(final UUID site, final String environment, final LocalDate day, final String name,
            final Instant receivedAt, final @Nullable String propsColumn, final @Nullable String props) {
        final List<Object> values = new ArrayList<>(List.of(site.toString(), environment, day.toString(),
                TIMESTAMP.format(receivedAt), TIMESTAMP.format(receivedAt), UUID.randomUUID().toString(), name));
        clickHouse.update("INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,"
                + " is_bot, validation_status, ingest_version" + (propsColumn == null ? "" : ", " + propsColumn)
                + ") SELECT toUUID(?), ?, toDate(?), toDateTime64(?, 3, 'UTC'), toDateTime64(?, 3, 'UTC'), toUUID(?),"
                + " ?, false, 'valid', 'test'" + (props == null ? "" : ", " + props), values.toArray());
    }

    private void diagnostic(final UUID site, final String environment, final String eventName,
            final Instant receivedAt) {
        clickHouse.update("""
                INSERT INTO ingest_diagnostics (id, site_id, environment, received_at, outcome, code, event_index,
                    event_name, payload)
                SELECT generateUUIDv4(), toUUID(?), ?, toDateTime64(?, 3, 'UTC'), 'rejected', 'schema_violation', 0, ?,
                    '{}'
                """, site.toString(), environment, TIMESTAMP.format(receivedAt), eventName);
    }

    /** Rows that queries see. */
    private long count(final String table, final UUID site, final String condition) {
        final Long count = clickHouse.queryForObject("SELECT count() FROM " + table
                + " WHERE site_id = toUUID(?) AND " + condition, Long.class, site.toString());
        return count == null ? 0 : count;
    }

    /** Rows on disk, hidden or not. */
    private long onDisk(final String table, final UUID site, final String condition) {
        final Long count = clickHouse.queryForObject("SELECT count() FROM " + table
                + " WHERE site_id = toUUID(?) AND " + condition + " SETTINGS apply_deleted_mask = 0", Long.class,
                site.toString());
        return count == null ? 0 : count;
    }

    private static void await(final String what, final BooleanSupplier condition) {
        final long deadline = System.nanoTime() + WAIT.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Timed out waiting until " + what);
            }
            sleep();
        }
    }

    private void awaitMutations() {
        await("ClickHouse mutations finished", () -> Boolean.FALSE.equals(clickHouse.queryForObject("""
                SELECT count() > 0 FROM system.mutations
                WHERE database = currentDatabase() AND NOT is_done AND latest_fail_reason = ''""", Boolean.class)));
    }

    private static void sleep() {
        try {
            Thread.sleep(100);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }
}
