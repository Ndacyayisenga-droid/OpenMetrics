package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Inserts and reads every table of the supporting schema ({@code db/postgres/V4} to {@code V8}:
 * salts, usage ledger, deletion lifecycle, audit log, observed properties; {@code V17}: saved
 * segments; {@code V21}: annotations) and checks the constraints the application relies on.
 *
 * <p>Every test runs in a transaction that is rolled back. PostgreSQL aborts a transaction after a
 * failed statement, so a statement expected to fail is always the last one of its test.
 */
@SpringBootTest
@Transactional
class SupportingSchemaIntegrationTests extends AbstractIntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

    @Autowired
    private JdbcTemplate jdbc;

    @Nested
    class DailySalts {

        @Test
        void shouldStoreOneSaltPerSiteAndLocalDate() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());
            final byte[] salt = salt((byte) 1);

            // WHEN
            insertSalt(site, TODAY, salt);

            // THEN
            assertThat(jdbc.queryForObject(
                    "SELECT salt FROM daily_salts WHERE site_id = ? AND local_date = ?", byte[].class, site, TODAY))
                    .as("stored salt").isEqualTo(salt);
        }

        @Test
        void shouldRejectASecondSaltForTheSameDay() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());
            insertSalt(site, TODAY, salt((byte) 1));

            // WHEN / THEN
            assertThatThrownBy(() -> insertSalt(site, TODAY, salt((byte) 2)))
                    .as("one salt per site and local date")
                    .isInstanceOf(DuplicateKeyException.class);
        }

        @Test
        void shouldRejectASaltThatIsNot32BytesLong() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());

            // WHEN / THEN
            assertThatThrownBy(() -> insertSalt(site, TODAY, new byte[16]))
                    .as("16-byte salt")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("daily_salts_salt_length_check");
        }

        @Test
        void shouldKeepOnlyTheCurrentAndPreviousDayAfterCleanup() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());
            insertSalt(site, TODAY.minusDays(2), salt((byte) 1));
            insertSalt(site, TODAY.minusDays(1), salt((byte) 2));
            insertSalt(site, TODAY, salt((byte) 3));

            // WHEN: the cleanup task's statement
            jdbc.update("DELETE FROM daily_salts WHERE local_date < ?", TODAY.minusDays(1));

            // THEN
            assertThat(jdbc.queryForList(
                    "SELECT local_date FROM daily_salts WHERE site_id = ? ORDER BY local_date", LocalDate.class, site))
                    .as("remaining salts").containsExactly(TODAY.minusDays(1), TODAY);
        }

        @Test
        void shouldDeleteSaltsWithTheSite() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());
            insertSalt(site, TODAY, salt((byte) 1));

            // WHEN
            jdbc.update("DELETE FROM sites WHERE id = ?", site);

            // THEN
            assertThat(count("daily_salts")).as("salts after deleting the site").isZero();
        }
    }

    @Nested
    class UsageLedger {

        @Test
        void shouldSumMeteredAndAdjustmentRowsOfADay() {
            // GIVEN
            final UUID organization = UUID.randomUUID();
            final UUID site = UUID.randomUUID();
            insertMetered(organization, site, TODAY, 1_000);

            // WHEN
            jdbc.update("""
                    INSERT INTO usage_daily (organization_id, site_id, environment, day, kind,
                        billable_events, duplicate_events, rejected_events, reason)
                    VALUES (?, ?, 'production', ?, 'adjustment', -40, 0, 0, ?)
                    """, organization, site, TODAY, "Bot traffic identified after metering");

            // THEN
            assertThat(jdbc.queryForObject(
                    "SELECT sum(billable_events) FROM usage_daily WHERE site_id = ? AND day = ?", Long.class, site, TODAY))
                    .as("billable events of the day").isEqualTo(960L);
        }

        @Test
        void shouldRejectASecondMeteredRowForTheSameDay() {
            // GIVEN
            final UUID organization = UUID.randomUUID();
            final UUID site = UUID.randomUUID();
            insertMetered(organization, site, TODAY, 1_000);

            // WHEN / THEN
            assertThatThrownBy(() -> insertMetered(organization, site, TODAY, 1_000))
                    .as("metering the same day twice")
                    .isInstanceOf(DuplicateKeyException.class)
                    .hasMessageContaining("usage_daily_one_metered_row_idx");
        }

        @Test
        void shouldRejectAnAdjustmentWithoutReason() {
            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO usage_daily (organization_id, site_id, environment, day, kind,
                        billable_events, duplicate_events, rejected_events)
                    VALUES (?, ?, 'production', ?, 'adjustment', 5, 0, 0)
                    """, UUID.randomUUID(), UUID.randomUUID(), TODAY))
                    .as("adjustment without reason")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("usage_daily_adjustment_check");
        }

        @Test
        void shouldRejectNegativeMeteredCounts() {
            // WHEN / THEN
            assertThatThrownBy(() -> insertMetered(UUID.randomUUID(), UUID.randomUUID(), TODAY, -1))
                    .as("negative metered count")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("usage_daily_metered_check");
        }

        @Test
        void shouldRejectUpdates() {
            // GIVEN
            final UUID site = UUID.randomUUID();
            insertMetered(UUID.randomUUID(), site, TODAY, 1_000);

            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update("UPDATE usage_daily SET billable_events = 1 WHERE site_id = ?", site))
                    .as("changing a ledger row")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("immutable");
        }

        @Test
        void shouldRejectDeletes() {
            // GIVEN
            final UUID site = UUID.randomUUID();
            insertMetered(UUID.randomUUID(), site, TODAY, 1_000);

            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update("DELETE FROM usage_daily WHERE site_id = ?", site))
                    .as("deleting a ledger row")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("immutable");
        }

        @Test
        void shouldKeepTheLedgerWhenTheSiteIsDeleted() {
            // GIVEN
            final UUID organization = insertOrganization();
            final UUID site = insertSite(organization);
            insertMetered(organization, site, TODAY, 1_000);

            // WHEN
            jdbc.update("DELETE FROM organizations WHERE id = ?", organization);

            // THEN
            // Other tests' ledger rows stay (they cannot be deleted), so count this site's only.
            assertThat(jdbc.queryForObject("SELECT count(*) FROM sites WHERE id = ?", Integer.class, site)).as("sites")
                    .isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM usage_daily WHERE site_id = ?", Integer.class, site))
                    .as("ledger rows").isEqualTo(1);
        }
    }

    @Nested
    class DeletionLifecycle {

        @Test
        void shouldStoreASiteDeletionWithOneTaskPerStore() {
            // GIVEN
            final UUID request = insertSiteDeletion();

            // WHEN
            for (final String store : new String[] {"postgresql", "clickhouse", "query_cache", "object_storage"}) {
                jdbc.update("INSERT INTO deletion_tasks (request_id, store) VALUES (?, ?)", request, store);
            }

            // THEN
            final Map<String, Object> row = jdbc.queryForMap(
                    "SELECT status, requested_at, delete_by, completed_at FROM deletion_requests WHERE id = ?", request);
            assertThat(row).as("new request")
                    .containsEntry("status", "requested")
                    .containsEntry("completed_at", null);
            assertThat(Duration.between(
                    ((Timestamp) row.get("requested_at")).toInstant(), ((Timestamp) row.get("delete_by")).toInstant()))
                    .as("deadline for deletion from live systems").isEqualTo(Duration.ofDays(7));
            assertThat(jdbc.queryForList(
                    "SELECT status FROM deletion_tasks WHERE request_id = ?", String.class, request))
                    .as("task statuses").hasSize(4).containsOnly("pending");
        }

        @Test
        void shouldCompleteARequestAfterItsTasksAreVerified() {
            // GIVEN
            final UUID request = insertSiteDeletion();
            jdbc.update("INSERT INTO deletion_tasks (request_id, store) VALUES (?, 'postgresql')", request);

            // WHEN
            jdbc.update("""
                    UPDATE deletion_tasks SET status = 'completed', attempts = 1, started_at = now(),
                        verified_at = now(), completed_at = now()
                    WHERE request_id = ?
                    """, request);
            jdbc.update("UPDATE deletion_requests SET status = 'completed', completed_at = now() WHERE id = ?", request);

            // THEN
            assertThat(jdbc.queryForObject("SELECT status FROM deletion_requests WHERE id = ?", String.class, request))
                    .as("request status").isEqualTo("completed");
            assertThat(jdbc.queryForList("""
                    SELECT id FROM deletion_requests
                    WHERE status IN ('requested', 'scheduled', 'running', 'verifying', 'failed')
                    """, UUID.class))
                    .as("open requests").doesNotContain(request);
        }

        @Test
        void shouldRejectACompletedRequestWithoutCompletionTime() {
            // GIVEN
            final UUID request = insertSiteDeletion();

            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update("UPDATE deletion_requests SET status = 'completed' WHERE id = ?", request))
                    .as("completed without completed_at")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("deletion_requests_completed_check");
        }

        @Test
        void shouldRejectACompletedTaskWithoutVerification() {
            // GIVEN
            final UUID request = insertSiteDeletion();
            jdbc.update("INSERT INTO deletion_tasks (request_id, store) VALUES (?, 'clickhouse')", request);

            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update(
                    "UPDATE deletion_tasks SET status = 'completed', completed_at = now() WHERE request_id = ?", request))
                    .as("completed without verified_at")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("deletion_tasks_completed_check");
        }

        @Test
        void shouldRejectASiteDeletionWithoutSite() {
            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO deletion_requests (scope, requested_by) VALUES ('site', ?)", UUID.randomUUID()))
                    .as("site scope without site_id")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("deletion_requests_scope_target_check");
        }

        @Test
        void shouldStoreAnAccountDeletion() {
            // GIVEN
            final UUID user = UUID.randomUUID();

            // WHEN
            jdbc.update("INSERT INTO deletion_requests (scope, requested_by) VALUES ('account', ?)", user);

            // THEN
            assertThat(jdbc.queryForObject(
                    "SELECT scope FROM deletion_requests WHERE requested_by = ?", String.class, user))
                    .as("scope").isEqualTo("account");
        }

        @Test
        void shouldRejectASecondTaskForTheSameStore() {
            // GIVEN
            final UUID request = insertSiteDeletion();
            jdbc.update("INSERT INTO deletion_tasks (request_id, store) VALUES (?, 'clickhouse')", request);

            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO deletion_tasks (request_id, store) VALUES (?, 'clickhouse')", request))
                    .as("one task per store")
                    .isInstanceOf(DuplicateKeyException.class);
        }

        @Test
        void shouldRejectAnUnknownStore() {
            // GIVEN
            final UUID request = insertSiteDeletion();

            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO deletion_tasks (request_id, store) VALUES (?, 'valkey')", request))
                    .as("store not introduced yet")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("deletion_tasks_store_check");
        }
    }

    @Nested
    class AuditLog {

        @Test
        void shouldStoreAnAuditRecord() {
            // GIVEN
            final UUID organization = UUID.randomUUID();
            final UUID actor = UUID.randomUUID();
            final UUID site = UUID.randomUUID();

            // WHEN
            jdbc.update("""
                    INSERT INTO audit_log (organization_id, actor_type, actor_id, action, target_type, target_id, details, request_id)
                    VALUES (?, 'user', ?, 'tracking_key.rotated', 'site', ?, ?::jsonb, ?)
                    """, organization, actor, site, "{\"environment\": \"production\", \"grace_hours\": 24}", "req-1");

            // THEN
            final Map<String, Object> row = jdbc.queryForMap("""
                    SELECT action, actor_id, details ->> 'environment' AS environment, (details ->> 'grace_hours')::int AS grace_hours
                    FROM audit_log WHERE organization_id = ? ORDER BY occurred_at DESC
                    """, organization);
            assertThat(row).as("audit record")
                    .containsEntry("action", "tracking_key.rotated")
                    .containsEntry("actor_id", actor)
                    .containsEntry("environment", "production")
                    .containsEntry("grace_hours", 24);
        }

        @Test
        void shouldRejectUpdates() {
            // GIVEN
            final UUID id = jdbc.queryForObject(
                    "INSERT INTO audit_log (actor_type, action, target_type) VALUES ('system', 'salts.rotated', 'site') RETURNING id",
                    UUID.class);

            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update("UPDATE audit_log SET action = 'salts.deleted' WHERE id = ?", id))
                    .as("changing an audit record")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("append-only");
        }

        @Test
        void shouldRejectASystemRecordWithAnActor() {
            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO audit_log (actor_type, actor_id, action, target_type) VALUES ('system', ?, 'salts.rotated', 'site')",
                    UUID.randomUUID()))
                    .as("system action with actor_id")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("audit_log_actor_check");
        }

        @Test
        void shouldRejectAnActionThatIsNotDotted() {
            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO audit_log (actor_type, action, target_type) VALUES ('system', 'Rotated Salts', 'site')"))
                    .as("free-text action")
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    @Nested
    class ObservedProperties {

        @Test
        void shouldRecordFirstAndLastSeenWithAnUpsert() {
            // GIVEN
            final UUID environment = insertEnvironment(insertSite(insertOrganization()));
            final Instant first = Instant.parse("2026-12-01T10:00:00Z");
            final Instant later = Instant.parse("2026-12-13T09:30:00Z");
            observe(environment, "purchase", "cart.value", "decimal", first);

            // WHEN
            observe(environment, "purchase", "cart.value", "decimal", later);

            // THEN
            final Map<String, Object> row = jdbc.queryForMap(
                    "SELECT first_seen_at, last_seen_at FROM observed_properties WHERE environment_id = ?", environment);
            assertThat(((Timestamp) row.get("first_seen_at")).toInstant()).as("first seen").isEqualTo(first);
            assertThat(((Timestamp) row.get("last_seen_at")).toInstant()).as("last seen").isEqualTo(later);
        }

        @Test
        void shouldKeepOneRowPerTypeOfAPath() {
            // GIVEN
            final UUID environment = insertEnvironment(insertSite(insertOrganization()));
            final Instant now = Instant.parse("2026-12-13T09:30:00Z");

            // WHEN
            observe(environment, "purchase", "items", "integer", now);
            observe(environment, "purchase", "items", "string[]", now);

            // THEN
            assertThat(jdbc.queryForList(
                    "SELECT type FROM observed_properties WHERE environment_id = ? AND path = 'items' ORDER BY type",
                    String.class, environment))
                    .as("types seen for the path").containsExactly("integer", "string[]");
        }

        @Test
        void shouldRejectAPathDeeperThanThreeLevels() {
            // GIVEN
            final UUID environment = insertEnvironment(insertSite(insertOrganization()));

            // WHEN / THEN
            assertThatThrownBy(() -> observe(environment, "purchase", "a.b.c.d", "string", Instant.now()))
                    .as("four-level path")
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void shouldRejectAnUnknownType() {
            // GIVEN
            final UUID environment = insertEnvironment(insertSite(insertOrganization()));

            // WHEN / THEN
            assertThatThrownBy(() -> observe(environment, "purchase", "cart", "object", Instant.now()))
                    .as("objects are flattened, never stored as a type")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("observed_properties_type_check");
        }

        @Test
        void shouldDeleteTheCatalogueWithTheSite() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());
            observe(insertEnvironment(site), "signup", "plan", "string", Instant.now());

            // WHEN
            jdbc.update("DELETE FROM sites WHERE id = ?", site);

            // THEN
            assertThat(count("observed_properties")).as("catalogue after deleting the site").isZero();
        }
    }

    @Nested
    class SavedSegments {

        @Test
        void shouldStoreASegmentWithItsFilters() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());

            // WHEN
            final UUID segment = insertSegment(site, "Germany", "country:is:DE", "page:contains:/docs");

            // THEN
            final Map<String, Object> row = jdbc.queryForMap(
                    "SELECT name, array_to_string(filters, '|') AS filters, created_at FROM saved_segments WHERE id = ?",
                    segment);
            assertThat(row).as("segment").containsEntry("name", "Germany")
                    .containsEntry("filters", "country:is:DE|page:contains:/docs");
            assertThat(row.get("created_at")).as("created at").isNotNull();
        }

        @Test
        void shouldRejectTheSameNameInAnotherCase() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());
            insertSegment(site, "Germany", "country:is:DE");

            // WHEN / THEN
            assertThatThrownBy(() -> insertSegment(site, "GERMANY", "country:is:AT")).as("same name, other case")
                    .isInstanceOf(DuplicateKeyException.class);
        }

        @Test
        void shouldAllowTheSameNameOnAnotherSite() {
            // GIVEN
            final UUID organization = insertOrganization();
            insertSegment(insertSite(organization), "Germany", "country:is:DE");

            // WHEN
            insertSegment(insertSite(organization), "Germany", "country:is:DE");

            // THEN
            assertThat(count("saved_segments")).as("segments").isEqualTo(2);
        }

        @Test
        void shouldRejectANameWithSurroundingSpaces() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());

            // WHEN / THEN
            assertThatThrownBy(() -> insertSegment(site, " Germany", "country:is:DE")).as("leading space")
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void shouldRejectMoreThanFiveFilters() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());

            // WHEN / THEN
            assertThatThrownBy(() -> insertSegment(site, "Many", "country:is:DE", "country:is:AT", "country:is:CH",
                    "country:is:FR", "country:is:IT", "country:is:ES")).as("six filters")
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void shouldRejectASegmentWithoutFilters() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());

            // WHEN / THEN
            assertThatThrownBy(() -> insertSegment(site, "None")).as("no filters")
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void shouldDeleteTheSegmentsWithTheSite() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());
            insertSegment(site, "Germany", "country:is:DE");

            // WHEN
            jdbc.update("DELETE FROM sites WHERE id = ?", site);

            // THEN
            assertThat(count("saved_segments")).as("segments after deleting the site").isZero();
        }

        @Test
        void shouldKeepTheSegmentWithoutACreatorWhenTheUserIsDeleted() {
            // GIVEN
            final UUID user = jdbc.queryForObject(
                    "INSERT INTO users (idp_issuer, idp_subject, email) VALUES ('https://idp.test', ?, 'a@example.com') "
                            + "RETURNING id", UUID.class, UUID.randomUUID().toString());
            final UUID segment = insertSegment(insertSite(insertOrganization()), "Germany", "country:is:DE");
            jdbc.update("UPDATE saved_segments SET created_by = ? WHERE id = ?", user, segment);

            // WHEN
            jdbc.update("DELETE FROM users WHERE id = ?", user);

            // THEN
            assertThat(jdbc.queryForObject("SELECT created_by FROM saved_segments WHERE id = ?", UUID.class, segment))
                    .as("creator after deleting the user").isNull();
        }
    }

    @Nested
    class Annotations {

        @Test
        void shouldStoreAnAnnotationOnADay() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());

            // WHEN
            final UUID annotation = insertAnnotation(site, LocalDate.of(2026, 12, 9), "Release");

            // THEN
            final Map<String, Object> row = jdbc.queryForMap("SELECT date, text, created_at FROM annotations WHERE id = ?",
                    annotation);
            assertThat(row.get("date").toString()).as("date").isEqualTo("2026-12-09");
            assertThat(row).as("annotation").containsEntry("text", "Release");
            assertThat(row.get("created_at")).as("created at").isNotNull();
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', value = {
            "a leading space   | 2026-12-09 | ' Release'",
            "an empty text     | 2026-12-09 | ''",
            "a day before 2000 | 1999-12-31 | Release",
            "a day after 2099  | 2100-01-01 | Release",
        })
        void shouldRejectAnInvalidAnnotation(final String label, final LocalDate date, final String text) {
            // GIVEN
            final UUID site = insertSite(insertOrganization());

            // WHEN / THEN
            assertThatThrownBy(() -> insertAnnotation(site, date, text)).as(label)
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void shouldRejectATextLongerThan120Characters() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());

            // WHEN / THEN
            insertAnnotation(site, LocalDate.of(2026, 12, 9), "x".repeat(120));
            assertThatThrownBy(() -> insertAnnotation(site, LocalDate.of(2026, 12, 9), "x".repeat(121)))
                    .as("121 characters").isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void shouldDeleteTheAnnotationsWithTheSite() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());
            insertAnnotation(site, LocalDate.of(2026, 12, 9), "Release");

            // WHEN
            jdbc.update("DELETE FROM sites WHERE id = ?", site);

            // THEN
            assertThat(count("annotations")).as("annotations after deleting the site").isZero();
        }

        @Test
        void shouldKeepTheAnnotationWithoutACreatorWhenTheUserIsDeleted() {
            // GIVEN
            final UUID user = jdbc.queryForObject(
                    "INSERT INTO users (idp_issuer, idp_subject, email) VALUES ('https://idp.test', ?, 'a@example.com') "
                            + "RETURNING id", UUID.class, UUID.randomUUID().toString());
            final UUID annotation = insertAnnotation(insertSite(insertOrganization()), LocalDate.of(2026, 12, 9),
                    "Release");
            jdbc.update("UPDATE annotations SET created_by = ? WHERE id = ?", user, annotation);

            // WHEN
            jdbc.update("DELETE FROM users WHERE id = ?", user);

            // THEN
            assertThat(jdbc.queryForObject("SELECT created_by FROM annotations WHERE id = ?", UUID.class, annotation))
                    .as("creator after deleting the user").isNull();
        }
    }

    @Nested
    class Goals {

        @Test
        void shouldStoreAGoalCountedPerVisitByDefault() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());

            // WHEN
            final UUID goal = insertGoal(site, "Pricing", "pageview", "/pricing*", null);

            // THEN
            final Map<String, Object> row = jdbc.queryForMap(
                    "SELECT name, type, path, event_name, count_by, created_at FROM goals WHERE id = ?", goal);
            assertThat(row).as("goal").containsEntry("name", "Pricing").containsEntry("type", "pageview")
                    .containsEntry("path", "/pricing*").containsEntry("event_name", null)
                    .containsEntry("count_by", "visits");
            assertThat(row.get("created_at")).as("created at").isNotNull();
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(nullValues = "null", textBlock = """
                pageview without a path,     pageview, null,     null
                pageview with an event name, pageview, /pricing, signup
                event without a name,        event,    null,     null
                event with a path,           event,    /pricing, signup
                revenue with a path,         revenue,  /pricing, purchase
                the pageview event,          event,    null,     pageview
                a path without a slash,      pageview, pricing,  null
                an unknown type,             visit,    /pricing, null
                """)
        void shouldRejectAnInconsistentGoal(final String label, final String type, final String path,
                final String eventName) {
            // GIVEN
            final UUID site = insertSite(insertOrganization());

            // WHEN / THEN
            assertThatThrownBy(() -> insertGoal(site, "Goal", type, path, eventName)).as(label)
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void shouldRejectTheSameNameInAnotherCase() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());
            insertGoal(site, "Signup", "event", null, "signup");

            // WHEN / THEN
            assertThatThrownBy(() -> insertGoal(site, "SIGNUP", "event", null, "register")).as("same name, other case")
                    .isInstanceOf(DuplicateKeyException.class);
        }

        @Test
        void shouldRejectANameWithSurroundingSpaces() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());

            // WHEN / THEN
            assertThatThrownBy(() -> insertGoal(site, "Signup ", "event", null, "signup")).as("trailing space")
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void shouldDeleteTheGoalsWithTheSiteAndKeepThemWithoutACreator() {
            // GIVEN
            final UUID user = jdbc.queryForObject(
                    "INSERT INTO users (idp_issuer, idp_subject, email) VALUES ('https://idp.test', ?, 'a@example.com') "
                            + "RETURNING id", UUID.class, UUID.randomUUID().toString());
            final UUID site = insertSite(insertOrganization());
            final UUID goal = insertGoal(site, "Signup", "event", null, "signup");
            jdbc.update("UPDATE goals SET created_by = ? WHERE id = ?", user, goal);

            // WHEN
            jdbc.update("DELETE FROM users WHERE id = ?", user);

            // THEN
            assertThat(jdbc.queryForObject("SELECT created_by FROM goals WHERE id = ?", UUID.class, goal))
                    .as("creator after deleting the user").isNull();

            // WHEN
            jdbc.update("DELETE FROM sites WHERE id = ?", site);

            // THEN
            assertThat(count("goals")).as("goals after deleting the site").isZero();
        }
    }

    @Nested
    class Funnels {

        @Test
        void shouldStoreAFunnelWithItsStepsInOrder() {
            // GIVEN
            final UUID funnel = insertFunnel(insertSite(insertOrganization()), "Signup");

            // WHEN
            insertStep(funnel, 1, "pageview", "/pricing*", null);
            insertStep(funnel, 2, "event", null, "signup");

            // THEN
            assertThat(jdbc.queryForList("""
                    SELECT position || ' ' || type || ' ' || coalesce(path, event_name) FROM funnel_steps
                    WHERE funnel_id = ? ORDER BY position
                    """, String.class, funnel)).as("steps").containsExactly("1 pageview /pricing*", "2 event signup");
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(nullValues = "null", textBlock = """
                pageview without a path,     1, pageview, null,     null
                pageview with an event name, 1, pageview, /pricing, signup
                event without a name,        1, event,    null,     null
                event with a path,           1, event,    /pricing, signup
                a revenue step,              1, revenue,  null,     purchase
                the pageview event,          1, event,    null,     pageview
                a path without a slash,      1, pageview, pricing,  null
                position 0,                  0, pageview, /pricing, null
                position 9,                  9, pageview, /pricing, null
                """)
        void shouldRejectAnInconsistentStep(final String label, final int position, final String type,
                final String path, final String eventName) {
            // GIVEN
            final UUID funnel = insertFunnel(insertSite(insertOrganization()), "Funnel");

            // WHEN / THEN
            assertThatThrownBy(() -> insertStep(funnel, position, type, path, eventName)).as(label)
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void shouldRejectTwoStepsAtOnePosition() {
            // GIVEN
            final UUID funnel = insertFunnel(insertSite(insertOrganization()), "Funnel");
            insertStep(funnel, 1, "pageview", "/", null);

            // WHEN / THEN
            assertThatThrownBy(() -> insertStep(funnel, 1, "event", null, "signup")).as("same position")
                    .isInstanceOf(DuplicateKeyException.class);
        }

        @Test
        void shouldRejectTheSameNameInAnotherCase() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());
            insertFunnel(site, "Signup");

            // WHEN / THEN
            assertThatThrownBy(() -> insertFunnel(site, "SIGNUP")).as("same name, other case")
                    .isInstanceOf(DuplicateKeyException.class);
        }

        @Test
        void shouldRejectANameWithSurroundingSpaces() {
            // GIVEN
            final UUID site = insertSite(insertOrganization());

            // WHEN / THEN
            assertThatThrownBy(() -> insertFunnel(site, " Signup")).as("leading space")
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void shouldDeleteTheFunnelsAndStepsWithTheSiteAndKeepThemWithoutACreator() {
            // GIVEN
            final UUID user = jdbc.queryForObject(
                    "INSERT INTO users (idp_issuer, idp_subject, email) VALUES ('https://idp.test', ?, 'a@example.com') "
                            + "RETURNING id", UUID.class, UUID.randomUUID().toString());
            final UUID site = insertSite(insertOrganization());
            final UUID funnel = insertFunnel(site, "Signup");
            insertStep(funnel, 1, "pageview", "/", null);
            jdbc.update("UPDATE funnels SET created_by = ? WHERE id = ?", user, funnel);

            // WHEN
            jdbc.update("DELETE FROM users WHERE id = ?", user);

            // THEN
            assertThat(jdbc.queryForObject("SELECT created_by FROM funnels WHERE id = ?", UUID.class, funnel))
                    .as("creator after deleting the user").isNull();

            // WHEN
            jdbc.update("DELETE FROM sites WHERE id = ?", site);

            // THEN
            assertThat(count("funnels")).as("funnels after deleting the site").isZero();
            assertThat(count("funnel_steps")).as("steps after deleting the site").isZero();
        }
    }

    private UUID insertFunnel(final UUID site, final String name) {
        return jdbc.queryForObject("INSERT INTO funnels (site_id, name) VALUES (?, ?) RETURNING id", UUID.class, site,
                name);
    }

    private void insertStep(final UUID funnel, final int position, final String type, final @Nullable String path,
            final @Nullable String eventName) {
        jdbc.update("INSERT INTO funnel_steps (funnel_id, position, type, path, event_name) VALUES (?, ?, ?, ?, ?)",
                funnel, position, type, path, eventName);
    }

    private UUID insertOrganization() {
        return jdbc.queryForObject("INSERT INTO organizations (name) VALUES ('Acme') RETURNING id", UUID.class);
    }

    private UUID insertSite(final UUID organization) {
        return jdbc.queryForObject(
                "INSERT INTO sites (organization_id, name, timezone) VALUES (?, 'Shop', 'Europe/Berlin') RETURNING id",
                UUID.class, organization);
    }

    private UUID insertEnvironment(final UUID site) {
        return jdbc.queryForObject(
                "INSERT INTO environments (site_id, name) VALUES (?, 'production') RETURNING id", UUID.class, site);
    }

    private void insertSalt(final UUID site, final LocalDate localDate, final byte[] salt) {
        jdbc.update("INSERT INTO daily_salts (site_id, local_date, salt) VALUES (?, ?, ?)", site, localDate, salt);
    }

    private void insertMetered(final UUID organization, final UUID site, final LocalDate day, final long billable) {
        jdbc.update("""
                INSERT INTO usage_daily (organization_id, site_id, environment, day, kind,
                    billable_events, duplicate_events, rejected_events, job_run_id)
                VALUES (?, ?, 'production', ?, 'metered', ?, 3, 7, ?)
                """, organization, site, day, billable, UUID.randomUUID());
    }

    private UUID insertSiteDeletion() {
        return jdbc.queryForObject("""
                INSERT INTO deletion_requests (scope, requested_by, organization_id, site_id)
                VALUES ('site', ?, ?, ?) RETURNING id
                """, UUID.class, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    }

    private void observe(final UUID environment, final String event, final String path, final String type, final Instant seenAt) {
        jdbc.update("""
                INSERT INTO observed_properties (environment_id, event_name, path, type, first_seen_at, last_seen_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (environment_id, event_name, path, type)
                DO UPDATE SET last_seen_at = greatest(observed_properties.last_seen_at, excluded.last_seen_at)
                """, environment, event, path, type, Timestamp.from(seenAt), Timestamp.from(seenAt));
    }

    private UUID insertSegment(final UUID site, final String name, final String... filters) {
        return jdbc.queryForObject("INSERT INTO saved_segments (site_id, name, filters) VALUES (?, ?, ?) RETURNING id",
                UUID.class, site, name, filters);
    }

    private UUID insertAnnotation(final UUID site, final LocalDate date, final String text) {
        return jdbc.queryForObject("INSERT INTO annotations (site_id, date, text) VALUES (?, ?, ?) RETURNING id",
                UUID.class, site, date, text);
    }

    private UUID insertGoal(final UUID site, final String name, final String type, final @Nullable String path,
            final @Nullable String eventName) {
        return jdbc.queryForObject(
                "INSERT INTO goals (site_id, name, type, path, event_name) VALUES (?, ?, ?, ?, ?) RETURNING id",
                UUID.class, site, name, type, path, eventName);
    }

    private static byte[] salt(final byte fill) {
        final byte[] salt = new byte[32];
        Arrays.fill(salt, fill);
        return salt;
    }

    private int count(final String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
