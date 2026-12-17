package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The per-site limits of {@link ObservedProperties}, with a site's stored names and paths given in memory, and what
 * a flush writes after a failed one. Writing the catalogue to PostgreSQL: CatalogueIntegrationTests.
 */
@ExtendWith(OutputCaptureExtension.class)
class ObservedPropertiesTests {

    private static final UUID SITE = UUID.fromString("0193b9e2-0000-7000-8000-000000000002");

    /** A catalogue whose sites have the given names and paths stored, with small limits. */
    static ObservedProperties catalogue(final Set<String> names, final Set<String> paths, final int maxNames,
            final int maxPaths) {
        // Never written in unit tests: flush has nothing to write before record is called.
        return new ObservedProperties(new JdbcTemplate(), siteId -> new ObservedProperties.Site(names, paths),
                maxNames, maxPaths);
    }

    /** A catalogue whose sites have the given names and paths stored, with the real limits. */
    static ObservedProperties catalogue(final Set<String> names, final Set<String> paths) {
        return catalogue(names, paths, ObservedProperties.MAX_EVENT_NAMES, ObservedProperties.MAX_PROPERTY_PATHS);
    }

    private static ValidatedEvent event(final String name, final String... paths) {
        return event(Instant.now(), name, paths);
    }

    private static ValidatedEvent event(final Instant receivedAt, final String name, final String... paths) {
        final Map<String, String> strings = new HashMap<>();
        final Map<String, String> types = new HashMap<>();
        for (final String path : paths) {
            strings.put(path, "x");
            types.put(path, "string");
        }
        return new ValidatedEvent(UUID.randomUUID(), name, null, null, receivedAt, receivedAt, null, null,
                new ValidatedEvent.Properties(strings, Map.of(), Map.of(), Map.of(), List.of(), types), false);
    }

    @Test
    void shouldAdmitKnownNamesAndPathsAtTheLimits() {
        final ObservedProperties catalogue = catalogue(Set.of("signup"), Set.of("plan"), 1, 1);

        assertThat(catalogue.admit(SITE, event("signup", "plan"))).isNull();
        assertThat(catalogue.admit(SITE, event("signup"))).isNull();
    }

    @Test
    void shouldRefuseANewNameOverTheLimit() {
        final ObservedProperties catalogue = catalogue(Set.of("signup"), Set.of(), 1, 10);

        assertThat(catalogue.admit(SITE, event("purchase"))).isEqualTo(ObservedProperties.Limit.EVENT_NAMES);
    }

    @Test
    void shouldRefuseAnEventWhoseNewPathsTogetherGoOverTheLimit() {
        // GIVEN: one path stored, room for two
        final ObservedProperties catalogue = catalogue(Set.of("signup"), Set.of("plan"), 10, 3);

        // WHEN / THEN: two new paths fit, then a third does not, but known ones still do
        assertThat(catalogue.admit(SITE, event("signup", "plan", "a", "b", "c")))
                .isEqualTo(ObservedProperties.Limit.PROPERTY_PATHS);
        assertThat(catalogue.admit(SITE, event("signup", "a", "b"))).isNull();
        assertThat(catalogue.admit(SITE, event("signup", "c"))).isEqualTo(ObservedProperties.Limit.PROPERTY_PATHS);
        assertThat(catalogue.admit(SITE, event("other", "plan", "a", "b"))).isNull();
    }

    @Test
    void shouldCountWhatItAdmittedAgainstTheLimits() {
        // GIVEN: room for two names
        final ObservedProperties catalogue = catalogue(Set.of(), Set.of(), 2, 10);

        // WHEN / THEN
        assertThat(catalogue.admit(SITE, event("a"))).isNull();
        assertThat(catalogue.admit(SITE, event("b"))).isNull();
        assertThat(catalogue.admit(SITE, event("a"))).as("known by now").isNull();
        assertThat(catalogue.admit(SITE, event("c"))).isEqualTo(ObservedProperties.Limit.EVENT_NAMES);
    }

    @Test
    void shouldKeepTheLimitsOfEachSiteApart() {
        final ObservedProperties catalogue = catalogue(Set.of(), Set.of(), 1, 1);

        assertThat(catalogue.admit(SITE, event("a", "x"))).isNull();
        assertThat(catalogue.admit(UUID.randomUUID(), event("b", "y"))).as("another site").isNull();
    }

    @Test
    void shouldPointRejectionsAtTheMemberAndUseTheContractCodes() {
        assertThat(ObservedProperties.Limit.EVENT_NAMES.code()).isEqualTo("event_name_limit");
        assertThat(ObservedProperties.Limit.EVENT_NAMES.member()).isEqualTo("name");
        assertThat(ObservedProperties.Limit.PROPERTY_PATHS.code()).isEqualTo("property_limit_site");
        assertThat(ObservedProperties.Limit.PROPERTY_PATHS.member()).isEqualTo("properties");
    }

    /** A database that fails until it is up, and keeps the rows of each batch. */
    private static final class Database extends JdbcTemplate {

        private final List<List<Object>> rows = new ArrayList<>();

        private boolean up;

        @Override
        public int[] batchUpdate(final String sql, final List<? extends Object[]> batchArgs) {
            if (!up) {
                throw new DataAccessResourceFailureException("PostgreSQL is down");
            }
            batchArgs.forEach(row -> rows.add(List.of(row)));
            return new int[batchArgs.size()];
        }
    }

    @Test
    void shouldWriteTheFirstAndLastSeenTimesAfterAFailedFlush(final CapturedOutput output) {
        // GIVEN: one name and path seen twice, recorded while the database is down
        final Database database = new Database();
        final ObservedProperties catalogue = new ObservedProperties(database,
                siteId -> new ObservedProperties.Site(Set.of(), Set.of()), 10, 10);
        final UUID environment = UUID.randomUUID();
        final Instant first = Instant.parse("2026-12-17T08:00:00Z");
        final Instant last = first.plusSeconds(5);
        catalogue.record(new EventSource(UUID.randomUUID(), SITE, environment, "production", "UTC"),
                List.of(event(last, "signup", "plan"), event(first, "signup", "plan")));
        catalogue.flush();

        // WHEN
        database.up = true;
        catalogue.flush();
        catalogue.flush();

        // THEN: written once, at the next flush, with the earliest and latest time
        assertThat(output).contains("could not be written");
        assertThat(database.rows).containsExactly(
                List.of(environment, "signup", Timestamp.from(first), Timestamp.from(last), environment),
                List.of(environment, "signup", "plan", "string", Timestamp.from(first), Timestamp.from(last),
                        environment));
    }
}
