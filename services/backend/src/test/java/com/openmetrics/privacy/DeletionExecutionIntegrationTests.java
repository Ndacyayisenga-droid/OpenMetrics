package com.openmetrics.privacy;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.storage.ObjectStorage;
import com.openmetrics.storage.TestObjectStorage;
import com.openmetrics.ClickHouse;
import com.openmetrics.Jobs;
import com.openmetrics.audit.Actor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Site deletion from start to end ({@link DeletionExecution}): the site's data in every store, deleted and verified,
 * while another site's data stays; and failures, retries and escalation with stores that fail on purpose. Each test
 * uses a new organization, deleted afterwards with its requests and audit records; ledger rows stay.
 */
@SpringBootTest
class DeletionExecutionIntegrationTests extends AbstractIntegrationTest {

    @DynamicPropertySource
    static void objectStorage(final DynamicPropertyRegistry registry) {
        TestObjectStorage.register(registry);
    }

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    /** After the longest cache lifetime, so the query cache task verifies at once. */
    private static final Clock LATER = Clock.offset(Clock.systemUTC(), Duration.ofMinutes(2));

    @Autowired
    private DeletionRequests requests;

    @Autowired
    private DeletionTasks tasks;

    @Autowired
    private PostgresSiteData postgres;

    @Autowired
    private ClickHouseSiteData clickHouseData;

    @Autowired
    private ObjectStorageSiteData objectStorageData;

    @Autowired
    private ObjectStorage storage;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private Jobs jobs;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouseSource;

    private JdbcTemplate clickHouse;

    private final UUID user = UUID.randomUUID();

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private UUID organization;

    @BeforeEach
    void createOrganization() {
        clickHouse = new JdbcTemplate(clickHouseSource);
        DeletionQueue.clear(jdbc);
        organization = jdbc.queryForObject("INSERT INTO organizations (name) VALUES ('Deletion tests') RETURNING id",
                UUID.class);
    }

    @AfterEach
    void deleteOrganization() {
        jdbc.update("""
                DELETE FROM deletion_tasks WHERE request_id IN (SELECT id FROM deletion_requests WHERE organization_id = ?)
                """, organization);
        jdbc.update("DELETE FROM deletion_requests WHERE organization_id = ?", organization);
        jdbc.update("DELETE FROM audit_log WHERE organization_id = ?", organization);
        jdbc.update("DELETE FROM ingest_daily_counts WHERE organization_id = ?", organization);
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
    }

    /** A site with data in every store: PostgreSQL rows of each kind, events, rollups and sessions in ClickHouse. */
    private UUID siteWithData(final String hostname) {
        final UUID site = jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) VALUES (?, 'Shop', 'UTC') "
                + "RETURNING id", UUID.class, organization);
        final UUID environment = jdbc.queryForObject(
                "INSERT INTO environments (site_id, name) VALUES (?, 'production') RETURNING id", UUID.class, site);
        jdbc.update("INSERT INTO tracking_keys (environment_id, key) VALUES (?, ?)", environment,
                "om_pk_" + UUID.randomUUID().toString().replace("-", ""));
        jdbc.update("INSERT INTO site_hostnames (site_id, organization_id, hostname) VALUES (?, ?, ?)", site,
                organization, hostname);
        jdbc.update("INSERT INTO daily_salts (site_id, local_date, salt) VALUES (?, current_date, ?)", site, new byte[32]);
        jdbc.update("INSERT INTO observed_event_names (environment_id, event_name) VALUES (?, 'signup')", environment);
        jdbc.update("INSERT INTO observed_properties (environment_id, event_name, path, type) VALUES (?, 'signup', 'plan', 'string')",
                environment);
        jdbc.update("INSERT INTO saved_segments (site_id, name, filters) VALUES (?, 'Germany', ARRAY['country:is:DE'])",
                site);
        jdbc.update("INSERT INTO goals (site_id, name, type, event_name) VALUES (?, 'Signup', 'event', 'signup')", site);
        jdbc.update("INSERT INTO annotations (site_id, date, text) VALUES (?, current_date, 'Release')", site);
        final UUID funnel = jdbc.queryForObject("INSERT INTO funnels (site_id, name) VALUES (?, 'Signup') RETURNING id",
                UUID.class, site);
        jdbc.update("INSERT INTO funnel_steps (funnel_id, position, type, path) VALUES (?, 1, 'pageview', '/')", funnel);
        jdbc.update("""
                INSERT INTO ingest_daily_counts (site_id, environment, day, organization_id, stored_events)
                VALUES (?, 'production', current_date, ?, 1)
                """, site, organization);
        jdbc.update("""
                INSERT INTO usage_daily (organization_id, site_id, environment, day, kind, billable_events,
                    duplicate_events, rejected_events, reason)
                VALUES (?, ?, 'production', current_date, 'adjustment', 1, 0, 0, 'Deletion test')
                """, organization, site);
        final UUID export = jdbc.queryForObject("""
                INSERT INTO export_jobs (organization_id, site_id, dataset, format, from_date, to_date, status, rows,
                    size_bytes, finished_at, expires_at)
                VALUES (?, ?, 'events', 'csv', current_date, current_date, 'succeeded', 1, 2, now(), now() + interval '7 days')
                RETURNING id""", UUID.class, organization, site);
        final ObjectStorage.Target file = storage.clickHouseTarget(ObjectStorage.sitePrefix(site) + "exports/" + export
                + ".csv");
        clickHouse.execute("INSERT INTO FUNCTION s3('" + file.url() + "', '" + file.accessKeyId() + "', '"
                + file.secretAccessKey() + "', 'CSV') SELECT 1 SETTINGS s3_truncate_on_insert = 1");
        final Instant now = Instant.now();
        clickHouse.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, is_bot,
                    validation_status, ingest_version)
                VALUES (?, 'production', ?, ?, ?, ?, 'pageview', false, 'valid', 'test')
                """, site.toString(), LocalDate.now(ZoneOffset.UTC).toString(), TIMESTAMP.format(now), TIMESTAMP.format(now),
                UUID.randomUUID().toString());
        final UUID importJob = jdbc.queryForObject("""
                INSERT INTO import_jobs (organization_id, site_id, source, environment, file_name, size_bytes, status,
                    upload_expires_at)
                VALUES (?, ?, 'csv', 'production', 'history.csv', 10, 'running', now()) RETURNING id""", UUID.class,
                organization, site);
        clickHouse.update("""
                INSERT INTO import_staging (site_id, environment, local_date, timestamp, received_at, event_id, name,
                    is_bot, validation_status, ingest_version, import_id)
                VALUES (?, 'production', ?, ?, ?, ?, 'pageview', false, 'valid', 'import-csv', ?)
                """, site.toString(), LocalDate.now(ZoneOffset.UTC).toString(), TIMESTAMP.format(now), TIMESTAMP.format(now),
                UUID.randomUUID().toString(), importJob.toString());
        for (final String table : List.of("events_daily", "events_daily_staging")) {
            clickHouse.update("INSERT INTO " + table
                    + " SELECT today(), toUUID(?), 'production', 'pageview', 1, uniqExactState(toUInt64(1))", site.toString());
        }
        for (final String table : List.of("sessions", "sessions_staging")) {
            clickHouse.update("INSERT INTO " + table + " (local_date, site_id, environment, visitor_id, started_at, ended_at,"
                    + " events, pageviews) VALUES (today(), toUUID(?), 'production', 1, now64(3), now64(3), 1, 1)",
                    site.toString());
        }
        for (final String table : List.of("breakdowns_daily", "breakdowns_daily_staging")) {
            clickHouse.update("INSERT INTO " + table + " (local_date, site_id, environment, dimension, value, visitors,"
                    + " pageviews) VALUES (today(), toUUID(?), 'production', 'page', '/', 1, 1)", site.toString());
        }
        for (final String table : List.of("pages_daily", "pages_daily_staging")) {
            clickHouse.update("INSERT INTO " + table + " (local_date, site_id, environment, page, entries, pageviews)"
                    + " VALUES (today(), toUUID(?), 'production', '/', 1, 1)", site.toString());
        }
        clickHouse.update("INSERT INTO ingest_diagnostics (id, site_id, environment, received_at, outcome, code,"
                + " event_index, payload) VALUES (generateUUIDv4(), toUUID(?), 'production', now64(3), 'rejected',"
                + " 'schema_violation', 0, '{}')", site.toString());
        return site;
    }

    /** Requests the site's deletion as the API does (site marked deleting) and schedules it. */
    private DeletionRequest scheduled(final UUID site) {
        final TransactionTemplate transactions = new TransactionTemplate(transactionManager);
        return transactions.execute(status -> {
            final DeletionRequest request = requests.requestSiteDeletion(user, organization, site);
            requests.move(request.id(), DeletionStatus.REQUESTED, DeletionStatus.SCHEDULED, Actor.system());
            return request;
        });
    }

    /** The execution with these stores; without an object storage store, one that holds no files. */
    private DeletionExecution execution(final SiteDataStore... stores) {
        final List<SiteDataStore> all = new ArrayList<>(List.of(stores));
        if (all.stream().noneMatch(store -> "object_storage".equals(store.name()))) {
            all.add(new FakeStore("object_storage"));
        }
        return new DeletionExecution(requests, tasks, all, transactionManager, jobs, meters);
    }

    private DeletionStatus status(final DeletionRequest request) {
        return requests.find(request.id()).orElseThrow().status();
    }

    /** Store, status and attempts of each task, sorted by store. */
    private List<String> taskStates(final DeletionRequest request) {
        return jdbc.queryForList("""
                SELECT store || ' ' || status || ' ' || attempts || coalesce(' ' || last_error, '')
                FROM deletion_tasks WHERE request_id = ? ORDER BY store
                """, String.class, request.id());
    }

    /** Rows of the site in each table, by table, in PostgreSQL and ClickHouse. */
    private Map<String, Long> rows(final UUID site) {
        final Map<String, Long> rows = new java.util.TreeMap<>(jdbc.queryForMap("""
                SELECT (SELECT count(*) FROM sites WHERE id = ?) AS sites,
                       (SELECT count(*) FROM environments WHERE site_id = ?) AS environments,
                       (SELECT count(*) FROM tracking_keys k JOIN environments e ON e.id = k.environment_id
                        WHERE e.site_id = ?) AS tracking_keys,
                       (SELECT count(*) FROM site_hostnames WHERE site_id = ?) AS site_hostnames,
                       (SELECT count(*) FROM daily_salts WHERE site_id = ?) AS daily_salts,
                       (SELECT count(*) FROM observed_event_names n JOIN environments e ON e.id = n.environment_id
                        WHERE e.site_id = ?) AS observed_event_names,
                       (SELECT count(*) FROM observed_properties p JOIN environments e ON e.id = p.environment_id
                        WHERE e.site_id = ?) AS observed_properties,
                       (SELECT count(*) FROM saved_segments WHERE site_id = ?) AS saved_segments,
                       (SELECT count(*) FROM goals WHERE site_id = ?) AS goals,
                       (SELECT count(*) FROM annotations WHERE site_id = ?) AS annotations,
                       (SELECT count(*) FROM funnels WHERE site_id = ?) AS funnels,
                       (SELECT count(*) FROM funnel_steps s JOIN funnels f ON f.id = s.funnel_id
                        WHERE f.site_id = ?) AS funnel_steps,
                       (SELECT count(*) FROM ingest_daily_counts WHERE site_id = ?) AS ingest_daily_counts,
                       (SELECT count(*) FROM usage_daily WHERE site_id = ?) AS usage_daily,
                       (SELECT count(*) FROM export_jobs WHERE site_id = ?) AS export_jobs,
                       (SELECT count(*) FROM import_jobs WHERE site_id = ?) AS import_jobs
                """, site, site, site, site, site, site, site, site, site, site, site, site, site, site, site, site)
                .entrySet()
                .stream()
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, e -> ((Number) e.getValue()).longValue())));
        for (final String table : ClickHouseSiteData.TABLES) {
            rows.put(table, clickHouse.queryForObject("SELECT count() FROM " + table + " WHERE site_id = toUUID(?)",
                    Long.class, site.toString()));
        }
        rows.put("object storage files", (long) storage.list(ObjectStorage.sitePrefix(site)).size());
        return rows;
    }

    @Test
    void shouldDeleteFromEveryClickHouseTableWithSiteData() {
        // GIVEN: the tables the migrations created with a site_id column
        final List<String> tables = clickHouse.queryForList(
                "SELECT table FROM system.columns WHERE database = currentDatabase() AND name = 'site_id'", String.class);

        // WHEN / THEN: a new table must be added to the deletion (ADR 015), or its site rows would stay
        assertThat(ClickHouseSiteData.TABLES).containsExactlyInAnyOrderElementsOf(tables);
    }

    @Test
    void shouldDeleteEverySiteRowAndCompleteTheRequest() throws InterruptedException {
        // GIVEN: two sites with data; one is deleted
        final UUID deleted = siteWithData("deleted.example.com");
        final UUID kept = siteWithData("kept.example.com");
        final Map<String, Long> keptBefore = rows(kept);
        final DeletionRequest request = scheduled(deleted);
        final DeletionExecution execution = execution(postgres, clickHouseData, new QueryCacheSiteData(LATER),
                objectStorageData);
        assertThat(postgres.holdsData(request)).as("PostgreSQL verification before the deletion").isTrue();
        assertThat(clickHouseData.holdsData(request)).as("ClickHouse verification before the deletion").isTrue();
        assertThat(objectStorageData.holdsData(request)).as("object storage verification before the deletion")
                .isTrue();

        // WHEN
        final int started = execution.execute();
        for (int i = 0; i < 60 && status(request) == DeletionStatus.VERIFYING; i++) {
            if (execution.verify() == 0) {
                Thread.sleep(500); // the ClickHouse mutations are still running
            }
        }

        // THEN
        assertThat(started).as("started requests").isEqualTo(1);
        final DeletionRequest completed = requests.find(request.id()).orElseThrow();
        assertThat(completed.status()).as("status").isEqualTo(DeletionStatus.COMPLETED);
        assertThat(completed.completedAt()).as("completed at").isNotNull();
        assertThat(taskStates(request)).as("tasks")
                .containsExactly("clickhouse completed 1", "object_storage completed 1", "postgresql completed 1",
                        "query_cache completed 1");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM deletion_tasks WHERE request_id = ? AND verified_at IS NULL",
                Integer.class, request.id())).as("unverified tasks").isZero();
        final Map<String, Long> left = rows(deleted);
        assertThat(left).as("rows of the deleted site, the usage ledger kept").containsEntry("usage_daily", 1L);
        left.remove("usage_daily");
        assertThat(left.values()).as("rows of the deleted site in " + left.keySet()).containsOnly(0L);
        assertThat(rows(kept)).as("rows of the other site").isEqualTo(keptBefore);
        assertThat(keptBefore.values()).as("the other site has data everywhere").doesNotContain(0L);
        assertThat(jdbc.queryForList("""
                SELECT details ->> 'from' || '>' || (details ->> 'to') FROM audit_log
                WHERE target_id = ? AND action = 'deletion_request.status_changed' AND actor_type = 'system'
                ORDER BY occurred_at, id
                """, String.class, request.id())).as("state changes")
                .containsExactly("requested>scheduled", "scheduled>running", "running>verifying", "verifying>completed");
    }

    @Test
    void shouldRetryAFailedStoreAndLeaveItToTheOperatorAfterTheLastAttempt() {
        // GIVEN: ClickHouse refuses every deletion
        final DeletionRequest request = scheduled(siteWithData("shop.example.com"));
        final DeletionExecution execution = execution(postgres, new FakeStore("clickhouse").failingDeletes(),
                new QueryCacheSiteData(LATER));

        // WHEN / THEN: three daily runs fail, the fourth does not try again
        for (int attempt = 1; attempt <= DeletionExecution.MAX_ATTEMPTS; attempt++) {
            assertThat(execution.execute()).as("requests started in run %d", attempt).isEqualTo(1);
            assertThat(status(request)).as("status after run %d", attempt).isEqualTo(DeletionStatus.FAILED);
            assertThat(taskStates(request)).as("tasks after run %d", attempt).containsExactly(
                    "clickhouse failed " + attempt + " IllegalStateException: ClickHouse is unavailable",
                    "object_storage verifying " + attempt, "postgresql verifying " + attempt, "query_cache verifying " + attempt);
        }
        assertThat(meters.counter(DeletionExecution.ESCALATED_METRIC).count()).as("escalated").isEqualTo(1.0);
        assertThat(execution.execute()).as("requests started after the last attempt").isZero();
        assertThat(status(request)).as("status").isEqualTo(DeletionStatus.FAILED);
    }

    @Test
    void shouldFailTheVerificationWhenDataRemains() {
        // GIVEN: a store that deletes nothing
        final DeletionRequest request = scheduled(siteWithData("shop.example.com"));
        final DeletionExecution execution = execution(postgres, new FakeStore("clickhouse").keepingData(),
                new QueryCacheSiteData(LATER));
        execution.execute();

        // WHEN
        final int completed = execution.verify();

        // THEN: the request is retried at the next run
        assertThat(completed).as("completed requests").isZero();
        assertThat(status(request)).as("status").isEqualTo(DeletionStatus.FAILED);
        assertThat(taskStates(request)).as("tasks").containsExactly(
                "clickhouse failed 1 Data remains after the deletion", "object_storage completed 1",
                "postgresql completed 1", "query_cache completed 1");
        assertThat(execution.execute()).as("retried").isEqualTo(1);
        assertThat(taskStates(request)).as("tasks after the retry")
                .containsExactly("clickhouse verifying 2", "object_storage completed 1", "postgresql completed 1",
                        "query_cache completed 1");
    }

    @Test
    void shouldWaitForBusyStoresAndRecentCaches() {
        // GIVEN: deleted, but the mutations are still running and the caches may still hold the site
        final DeletionRequest request = scheduled(siteWithData("shop.example.com"));
        final FakeStore busy = new FakeStore("clickhouse").stillDeleting();
        execution(postgres, busy, new QueryCacheSiteData(Clock.systemUTC())).execute();

        // WHEN / THEN
        assertThat(execution(postgres, busy, new QueryCacheSiteData(Clock.systemUTC())).verify())
                .as("completed while busy").isZero();
        assertThat(status(request)).as("status while busy").isEqualTo(DeletionStatus.VERIFYING);
        assertThat(new QueryCacheSiteData(Clock.systemUTC()).holdsData(request)).as("cache within its lifetime").isTrue();
        assertThat(execution(postgres, new FakeStore("clickhouse"), new QueryCacheSiteData(Clock.systemUTC()))
                .verify()).as("completed while the caches may hold the site").isZero();
        assertThat(status(request)).as("status while the caches may hold the site")
                .isEqualTo(DeletionStatus.VERIFYING);
        assertThat(taskStates(request)).as("tasks while the caches may hold the site")
                .noneMatch(task -> task.contains("failed"));
        assertThat(execution(postgres, new FakeStore("clickhouse"), new QueryCacheSiteData(LATER)).verify())
                .as("completed once done").isEqualTo(1);
    }

    @Test
    void shouldFailATaskOfAStoreWithoutDeletion() {
        // GIVEN: an object storage task, and an execution without the object storage store
        final DeletionRequest request = scheduled(siteWithData("shop.example.com"));

        // WHEN
        new DeletionExecution(requests, tasks, List.of(postgres, clickHouseData, new QueryCacheSiteData(LATER)),
                transactionManager, jobs, meters).execute();

        // THEN
        assertThat(status(request)).as("status").isEqualTo(DeletionStatus.FAILED);
        assertThat(taskStates(request)).as("tasks")
                .contains("object_storage failed 1 No deletion exists for the store object_storage");
    }

    @Test
    void shouldNeverDeleteAnActiveSite() {
        // GIVEN: a request for a site that was not marked deleting (a mistake elsewhere)
        final UUID site = siteWithData("shop.example.com");
        final DeletionRequest request = scheduled(site);
        jdbc.update("UPDATE sites SET status = 'active' WHERE id = ?", site);
        final DeletionExecution execution = execution(postgres, new FakeStore("clickhouse"), new QueryCacheSiteData(LATER));

        // WHEN
        execution.execute();
        execution.verify();

        // THEN: the site stays, and the verification reports it
        assertThat(rows(site)).as("rows of the site").containsEntry("sites", 1L).containsEntry("environments", 1L);
        assertThat(status(request)).as("status").isEqualTo(DeletionStatus.FAILED);
        assertThat(taskStates(request)).as("tasks").contains("postgresql failed 1 Data remains after the deletion");
    }

    /** A store whose deletion fails, deletes nothing, or is still running, as a test needs. */
    private static final class FakeStore implements SiteDataStore {

        private final String name;

        private boolean failingDeletes;

        private boolean keepingData;

        private boolean busy;

        FakeStore(final String name) {
            this.name = name;
        }

        FakeStore failingDeletes() {
            failingDeletes = true;
            return this;
        }

        FakeStore keepingData() {
            keepingData = true;
            return this;
        }

        FakeStore stillDeleting() {
            busy = true;
            return this;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void delete(final List<DeletionRequest> deleted) {
            if (failingDeletes) {
                throw new IllegalStateException("ClickHouse is unavailable");
            }
        }

        @Override
        public boolean busy() {
            return busy;
        }

        @Override
        public boolean holdsData(final DeletionRequest request) {
            return keepingData;
        }
    }
}
