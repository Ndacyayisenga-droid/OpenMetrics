package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.Jobs;
import com.openmetrics.MutableClock;
import com.openmetrics.ingest.RecentEventsOnTheClock;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Golden-dataset tests of the session metrics (docs/ARCHITECTURE.md sections 6.3, 6.4 and 16): visits, bounce rate,
 * visit duration, views per visit, and the entry and exit page of each visit. Each case of the hand-checked dataset
 * in {@code tools/golden/sessions.json} (midnight, the 23- and 25-hour days of daylight-saving time, a timezone
 * change, single-event visits) is sent through the tracking endpoint to a site of its own, with the application's
 * clock set to each request's time. Every expected value must then come out of the raw events and, once the sessions
 * rollup has built the days, out of the table {@code sessions}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "openmetrics.ingest.trusted-proxies=127.0.0.1,::1",
    "openmetrics.ingest.geoip-database=src/test/resources/geoip/OpenMetrics-City-Test.mmdb",
    // A timezone change reaches ingest when the cached tracking key expires.
    "openmetrics.ingest.key-cache-ttl=1s"})
@Import({GoldenDatasetIntegrationTests.GoldenClock.class, RecentEventsOnTheClock.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SessionGoldenDatasetIntegrationTests extends AbstractIntegrationTest {

    private static final Path DATASET = Path.of("../../tools/golden/sessions.json");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String ENVIRONMENT = "production";

    /** Day 0 of a case is at least this many days back: within the retention period, before today everywhere. */
    private static final int DAYS_BACK = 10;

    /** The days of a case's dataset that the test builds; every case's requests are on day 0 or 1. */
    private static final int LAST_DAY = 1;

    /**
     * The start dates built into {@code sessions} and {@code pages_daily} by this test's rollup runs of one case, and
     * nothing else; both rollups build the same dates.
     */
    private static final class BuiltDays extends RollupWindow {

        private RollupWindow.@Nullable Days days;

        BuiltDays() {
            super(new JdbcTemplate());
        }

        @Override
        RollupWindow.@Nullable Days read(final String rollup) {
            return null;
        }

        @Override
        RollupWindow.@Nullable Days current(final String rollup) {
            return days;
        }

        @Override
        void built(final String rollup, final LocalDate day) {
            days = new RollupWindow.Days(days == null ? day : days.from(), day);
        }
    }

    /** A case of the dataset, sent to a site created for it. */
    private record GoldenCase(String name, JsonNode data, LocalDate day, UUID organizationId, UUID siteId,
            String hostname, String key) {

        LocalDate date(final JsonNode day) {
            return this.day.plusDays(day.asInt());
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private StatsProperties limits;

    @Autowired
    private Jobs jobs;

    @Autowired
    private MutableClock clock;

    private JsonNode dataset;

    private final Map<String, GoldenCase> cases = new LinkedHashMap<>();

    /** The event IDs sent, by case and the event's ID in the dataset. */
    private final Map<String, UUID> eventIds = new HashMap<>();

    /** The repositories of each case: all raw, and the built days from {@code sessions} and {@code pages_daily}. */
    private final Map<String, Map<String, StatsRepository>> sources = new HashMap<>();

    @BeforeAll
    void sendTheDatasetAndBuildTheSessions() throws IOException, InterruptedException {
        dataset = JSON.readTree(DATASET.toFile());
        try (HttpClient client = HttpClient.newHttpClient()) {
            for (final Map.Entry<String, JsonNode> entry : dataset.get("cases").properties()) {
                final GoldenCase golden = create(entry.getKey(), entry.getValue());
                cases.put(golden.name(), golden);
                send(client, golden);
                final BuiltDays built = new BuiltDays();
                // The rollup's last buildable date is the case's last day, so it builds the days up to it.
                final LocalDate last = golden.day().plusDays(LAST_DAY);
                final Clock buildClock = Clock.fixed(last.plusDays(2).atTime(12, 0).toInstant(ZoneOffset.UTC),
                        ZoneOffset.UTC);
                new SessionRollup(clickHouse, built, jobs, buildClock).build();
                new PageRollup(clickHouse, built, jobs, buildClock).build();
                for (final String rollup : List.of(RollupWindow.SESSIONS, RollupWindow.PAGES)) {
                    assertThat(built.current(rollup)).as("%s: built days of %s", golden.name(), rollup)
                            .isEqualTo(new RollupWindow.Days(last.minusDays(DailyRollup.RECOMPUTED_DAYS - 1), last));
                }
                sources.put(golden.name(), Map.of("raw", StatsDataset.raw(clickHouse, limits),
                        "table", new StatsRepository(clickHouse, limits, built)));
            }
        }
        clock.set(Instant.now());
    }

    @AfterAll
    void deleteTheSites() {
        final JdbcTemplate events = new JdbcTemplate(clickHouse);
        for (final GoldenCase golden : cases.values()) {
            for (final String table : List.of("events", "events_daily", "sessions", "pages_daily")) {
                events.update("DELETE FROM " + table + " WHERE site_id = ?", golden.siteId().toString());
            }
            jdbc.update("DELETE FROM organizations WHERE id = ?", golden.organizationId());
        }
    }

    private GoldenCase create(final String name, final JsonNode data) {
        final ZoneId zone = ZoneId.of(data.get("timezone").asString());
        final List<ZoneId> zones = new ArrayList<>(List.of(zone));
        if (data.has("timezone_changes")) {
            for (final JsonNode change : data.get("timezone_changes")) {
                zones.add(ZoneId.of(change.get("timezone").asString()));
            }
        }
        final LocalDate day = anchor(data.get("anchor").asString(), zones);
        final UUID organization = jdbc.queryForObject(
                "INSERT INTO organizations (name) VALUES ('Session golden dataset') RETURNING id", UUID.class);
        final UUID site = jdbc.queryForObject(
                "INSERT INTO sites (organization_id, name, timezone) VALUES (?, ?, ?) RETURNING id", UUID.class,
                organization, name, zone.getId());
        final String hostname = name.replace('_', '-') + "-" + site.toString().substring(0, 8) + ".example.com";
        jdbc.update("INSERT INTO site_hostnames (site_id, organization_id, hostname) VALUES (?, ?, ?)", site,
                organization, hostname);
        final UUID environment = jdbc.queryForObject(
                "INSERT INTO environments (site_id, name) VALUES (?, ?) RETURNING id", UUID.class, site, ENVIRONMENT);
        final String key = "om_pk_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO tracking_keys (environment_id, key) VALUES (?, ?)", environment, key);
        return new GoldenCase(name, data, day, organization, site, hostname, key);
    }

    /**
     * Day 0 of a case: the latest date at least {@link #DAYS_BACK} days back that has the anchor's length in the
     * first zone ({@code 23h}, {@code 25h}), or for {@code regular} with every day around it 24 hours long in every
     * zone.
     */
    private static LocalDate anchor(final String anchor, final List<ZoneId> zones) {
        for (LocalDate day = LocalDate.now(ZoneOffset.UTC).minusDays(DAYS_BACK);
                day.isAfter(LocalDate.now(ZoneOffset.UTC).minusYears(1)); day = day.minusDays(1)) {
            final LocalDate candidate = day;
            final boolean found = switch (anchor) {
                case "regular" -> zones.stream().allMatch(zone -> Stream.of(-1, 0, 1, 2)
                        .allMatch(offset -> hours(candidate.plusDays(offset), zone) == 24));
                case "23h" -> hours(candidate, zones.getFirst()) == 23;
                case "25h" -> hours(candidate, zones.getFirst()) == 25;
                default -> throw new IllegalArgumentException("Unknown anchor " + anchor);
            };
            if (found) {
                return candidate;
            }
        }
        throw new IllegalStateException("No " + anchor + " day in the last year in " + zones);
    }

    private static long hours(final LocalDate day, final ZoneId zone) {
        return Duration.between(day.atStartOfDay(zone), day.plusDays(1).atStartOfDay(zone)).toHours();
    }

    /** Sends the case's requests in order, and changes the site's timezone at the times the case says. */
    private void send(final HttpClient client, final GoldenCase golden) throws IOException, InterruptedException {
        final List<JsonNode> changes = new ArrayList<>();
        if (golden.data().has("timezone_changes")) {
            golden.data().get("timezone_changes").forEach(changes::add);
        }
        ZoneId zone = ZoneId.of(golden.data().get("timezone").asString());
        for (final JsonNode request : golden.data().get("requests")) {
            final Instant at = at(golden, zone, request);
            while (!changes.isEmpty() && !at(golden, zone, changes.getFirst()).isAfter(at)) {
                zone = ZoneId.of(changes.removeFirst().get("timezone").asString());
                jdbc.update("UPDATE sites SET timezone = ? WHERE id = ?", zone.getId(), golden.siteId());
                // Until then ingest has the tracking key with the old timezone in its cache.
                Thread.sleep(Duration.ofMillis(1_100));
            }
            clock.set(at);
            final HttpResponse<String> response = client.send(tracking(golden, request),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("%s on day %s at %s: %s", golden.name(),
                    request.get("day").asInt(), request.get("time").asString(), response.body()).isEqualTo(202);
        }
    }

    /**
     * A moment of the case: a time with an offset is that moment on the day; one without is the local time in the
     * site's timezone, which must exist exactly once on that day.
     */
    private static Instant at(final GoldenCase golden, final ZoneId zone, final JsonNode moment) {
        return at(golden.date(moment.get("day")), zone, moment.get("time").asString());
    }

    private static Instant at(final LocalDate date, final ZoneId zone, final String time) {
        if (time.length() > "00:00:00".length()) {
            final OffsetTime offsetTime = OffsetTime.parse(time);
            return OffsetDateTime.of(date, offsetTime.toLocalTime(), offsetTime.getOffset()).toInstant();
        }
        final LocalDateTime local = date.atTime(LocalTime.parse(time));
        assertThat(zone.getRules().getValidOffsets(local)).as("offsets of %s in %s", local, zone).hasSize(1);
        return local.atZone(zone).toInstant();
    }

    /** The request of the dataset to the case's site, as the browser script sends it. */
    private HttpRequest tracking(final GoldenCase golden, final JsonNode request) {
        final String origin = "https://" + golden.hostname();
        final ArrayNode events = JSON.createArrayNode();
        for (final JsonNode event : request.get("events")) {
            final ObjectNode sent = events.addObject()
                    .put("event_id", eventId(golden, event.get("id").asString()).toString())
                    .put("name", event.get("name").asString())
                    .put("url", origin + event.get("path").asString());
            if (event.has("referrer")) {
                final String referrer = event.get("referrer").asString();
                sent.put("referrer", referrer.startsWith("/") ? origin + referrer : referrer);
            }
        }
        final JsonNode visitor = dataset.get("visitors").get(request.get("visitor").asString());
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/t/v1/events?key=" + golden.key()))
                .header("Content-Type", "text/plain")
                .header("Origin", origin)
                .header("User-Agent", visitor.get("user_agent").asString())
                .header("X-Forwarded-For", visitor.get("ip").asString())
                .POST(HttpRequest.BodyPublishers.ofString(
                        JSON.writeValueAsString(JSON.createObjectNode().set("events", events))))
                .build();
    }

    /** The same UUIDv7 for every request that sends the dataset's event, as a retry does. */
    private UUID eventId(final GoldenCase golden, final String id) {
        return eventIds.computeIfAbsent(golden.name() + "/" + id, key -> {
            final UUID random = UUID.randomUUID();
            return new UUID((random.getMostSignificantBits() & ~0xF000L) | 0x7000L,
                    random.getLeastSignificantBits());
        });
    }

    /** The site as the stats API reads it: with its timezone at the end of the case. */
    private ReadableSite site(final GoldenCase golden) {
        return new ReadableSite(golden.organizationId(), golden.siteId(), finalZone(golden).getId(), "EUR");
    }

    private static ZoneId finalZone(final GoldenCase golden) {
        ZoneId zone = ZoneId.of(golden.data().get("timezone").asString());
        if (golden.data().has("timezone_changes")) {
            for (final JsonNode change : golden.data().get("timezone_changes")) {
                zone = ZoneId.of(change.get("timezone").asString());
            }
        }
        return zone;
    }

    private StatsRange range(final GoldenCase golden, final JsonNode expected) {
        return StatsRange.resolve("custom", golden.date(expected.get("from")).toString(),
                golden.date(expected.get("to")).toString(), finalZone(golden), Clock.systemUTC());
    }

    /** Every expected range of every case, named for the test report. */
    Stream<String> ranges() throws IOException {
        final JsonNode data = JSON.readTree(DATASET.toFile());
        final List<String> ranges = new ArrayList<>();
        for (final Map.Entry<String, JsonNode> entry : data.get("cases").properties()) {
            for (final JsonNode expected : entry.getValue().get("expected")) {
                ranges.add(entry.getKey() + " day " + expected.get("from").asInt() + " to "
                        + expected.get("to").asInt());
            }
        }
        return ranges.stream();
    }

    private record Expected(GoldenCase golden, JsonNode values) {
    }

    private Expected expected(final String range) {
        final String[] parts = range.split(" ");
        final GoldenCase golden = cases.get(parts[0]);
        for (final JsonNode expected : golden.data().get("expected")) {
            if (expected.get("from").asInt() == Integer.parseInt(parts[2])
                    && expected.get("to").asInt() == Integer.parseInt(parts[4])) {
                return new Expected(golden, expected);
            }
        }
        throw new IllegalArgumentException(range);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("ranges")
    void shouldComputeTheSessionMetrics(final String range) {
        final Expected expected = expected(range);
        final JsonNode totals = expected.values().get("totals");
        final StatsRepository.SessionTotals wanted = new StatsRepository.SessionTotals(totals.get("visits").asLong(),
                totals.get("bounces").asLong(), totals.get("pageviews").asLong(),
                totals.get("timed_visits").asLong(), totals.get("duration_ms").asLong());
        sources.get(expected.golden().name()).forEach((name, source) -> {
            final StatsRepository.SessionTotals actual = source.sessionTotals(site(expected.golden()), ENVIRONMENT,
                    range(expected.golden(), expected.values()));
            assertThat(actual).as("%s from %s", range, name).isEqualTo(wanted);
            assertThat(actual.bounceRate()).as("%s from %s: bounce rate", range, name)
                    .isEqualTo(decimal(totals.get("bounce_rate")));
            assertThat(actual.visitDuration()).as("%s from %s: visit duration", range, name)
                    .isEqualTo(totals.get("visit_duration_seconds").isNull() ? Optional.empty()
                            : Optional.of(Duration.ofSeconds(totals.get("visit_duration_seconds").asLong())));
            assertThat(actual.viewsPerVisit()).as("%s from %s: views per visit", range, name)
                    .isEqualTo(decimal(totals.get("views_per_visit")));
        });
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("ranges")
    void shouldGiveTheSessionMetricsAsTotalsAndPerDay(final String range) {
        final Expected expected = expected(range);
        final JsonNode totals = expected.values().get("totals");
        final Map<Metric, @Nullable Number> wanted = new EnumMap<>(Metric.class);
        wanted.put(Metric.VISITS, totals.get("visits").asLong());
        wanted.put(Metric.BOUNCE_RATE, decimal(totals.get("bounce_rate")).orElse(null));
        wanted.put(Metric.VISIT_DURATION, totals.get("visit_duration_seconds").isNull() ? null
                : totals.get("visit_duration_seconds").asLong());
        wanted.put(Metric.VIEWS_PER_VISIT, decimal(totals.get("views_per_visit")).orElse(null));
        final GoldenCase golden = expected.golden();
        final StatsRange resolved = range(golden, expected.values());
        sources.get(golden.name()).forEach((name, source) -> {
            assertThat(source.aggregate(site(golden), ENVIRONMENT, resolved, Metric.SESSIONS))
                    .as("%s from %s: aggregate", range, name).isEqualTo(wanted);
            final List<StatsRepository.Point> days = source.timeseries(site(golden), ENVIRONMENT, resolved,
                    Interval.DAY, EnumSet.of(Metric.VISITS, Metric.BOUNCE_RATE));
            assertThat(days.stream().mapToLong(point -> point.values().get(Metric.VISITS).longValue()).sum())
                    .as("%s from %s: visits of the days", range, name).isEqualTo(totals.get("visits").asLong());
            if (resolved.days() == 1) {
                // Only an interval with events is a point, and bounce rate is absent without visits.
                assertThat(days).as("%s from %s: the day", range, name).hasSize(totals.get("visits").asLong() > 0
                        ? 1 : 0).allSatisfy(point -> assertThat(point.values().get(Metric.BOUNCE_RATE))
                                .isEqualTo(wanted.get(Metric.BOUNCE_RATE)));
                // Per hour, each visit is in the hour of its first event, also on a 23- or 25-hour day.
                assertThat(source.timeseries(site(golden), ENVIRONMENT, resolved, Interval.HOUR,
                        EnumSet.of(Metric.VISITS)).stream().mapToLong(point -> point.values().get(Metric.VISITS)
                        .longValue()).sum()).as("%s from %s: visits of the hours", range, name)
                        .isEqualTo(totals.get("visits").asLong());
            }
        });
    }

    private static Optional<BigDecimal> decimal(final JsonNode value) {
        return value.isNull() ? Optional.empty() : Optional.of(new BigDecimal(value.asString()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("ranges")
    void shouldFindTheVisitsWithTheirEntryAndExitPages(final String range) {
        final Expected expected = expected(range);
        if (!expected.values().has("sessions")) {
            return;
        }
        final GoldenCase golden = expected.golden();
        final LocalDate day = golden.date(expected.values().get("from"));
        final ZoneId zone = ZoneId.of(golden.data().get("timezone").asString());
        final List<Visit> wanted = new ArrayList<>();
        for (final JsonNode session : expected.values().get("sessions")) {
            final LocalDate ended = session.has("ended_day") ? golden.date(session.get("ended_day")) : day;
            wanted.add(new Visit(day, at(day, zone, session.get("started").asString()),
                    at(ended, zone, session.get("ended").asString()), session.get("events").asLong(),
                    session.get("pageviews").asLong(), session.get("entry_page").asString(),
                    session.get("exit_page").asString()));
        }
        sources.get(golden.name()).forEach((name, source) -> assertThat(source.sessions(site(golden), ENVIRONMENT,
                range(golden, expected.values())).stream().map(Visit::of).sorted(Comparator.comparing(Visit::started))
                .toList()).as("%s from %s", range, name).containsExactlyElementsOf(wanted));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("ranges")
    void shouldGiveTheEntryAndExitPagesAndTheTimeOnPage(final String range) {
        final Expected expected = expected(range);
        if (!expected.values().has("pages")) {
            return;
        }
        final GoldenCase golden = expected.golden();
        final StatsRange resolved = range(golden, expected.values());
        final List<StatsRepository.PageRow> byEntries = new ArrayList<>();
        final Map<String, JsonNode> rates = new HashMap<>();
        for (final JsonNode page : expected.values().get("pages")) {
            byEntries.add(new StatsRepository.PageRow(page.get("page").asString(), page.get("entries").asLong(),
                    page.get("bounces").asLong(), page.get("exits").asLong(), page.get("pageviews").asLong(),
                    page.get("timed_pageviews").asLong(), page.get("time_ms").asLong(), 0, 0, 0));
            rates.put(page.get("page").asString(), page);
        }
        // The dataset lists the pages in the default order; the others are its rows sorted as the contract says.
        final Map<PageSort, List<StatsRepository.PageRow>> wanted = new EnumMap<>(PageSort.class);
        wanted.put(PageSort.ENTRIES, byEntries);
        wanted.put(PageSort.EXITS, byEntries.stream().sorted(Comparator.comparingLong(StatsRepository.PageRow::exits)
                .reversed().thenComparing(Comparator.comparingLong(StatsRepository.PageRow::pageviews).reversed())
                .thenComparing(StatsRepository.PageRow::page)).toList());
        wanted.put(PageSort.PAGEVIEWS, byEntries.stream().sorted(Comparator.comparingLong(
                StatsRepository.PageRow::pageviews).reversed().thenComparing(StatsRepository.PageRow::page)).toList());
        sources.get(golden.name()).forEach((name, source) -> {
            wanted.forEach((sort, rows) -> assertThat(unscrolled(source.pages(site(golden), ENVIRONMENT, resolved,
                    sort, 100, 0)))
                    .as("%s from %s by %s", range, name, sort).isEqualTo(new StatsRepository.Page<>(rows, false)));
            for (final StatsRepository.PageRow row : byEntries) {
                final JsonNode page = rates.get(row.page());
                assertThat(row.bounceRate()).as("%s: bounce rate of %s", range, row.page())
                        .isEqualTo(decimal(page.get("bounce_rate")));
                assertThat(row.timeOnPage()).as("%s: time on page of %s", range, row.page())
                        .isEqualTo(page.get("time_on_page_seconds").isNull() ? Optional.empty()
                                : Optional.of(Duration.ofSeconds(page.get("time_on_page_seconds").asLong())));
            }
            assertThat(unscrolled(source.pages(site(golden), ENVIRONMENT, resolved, PageSort.ENTRIES, 2, 1)))
                    .as("%s from %s: the second page of two rows", range, name)
                    .isEqualTo(new StatsRepository.Page<>(byEntries.subList(1, 3), byEntries.size() > 3));
        });
    }

    /**
     * The rows without their scroll depth counts, which the dataset does not give: it has no scroll events, so every
     * row has none, which the check below makes sure of.
     */
    private static StatsRepository.Page<StatsRepository.PageRow> unscrolled(
            final StatsRepository.Page<StatsRepository.PageRow> page) {
        assertThat(page.rows()).allSatisfy(row -> assertThat(row.scrollDepth()).isEmpty());
        return new StatsRepository.Page<>(page.rows().stream().map(row -> new StatsRepository.PageRow(row.page(),
                row.entries(), row.bounces(), row.exits(), row.pageviews(), row.timedPageviews(), row.timeMillis(),
                0, 0, 0)).toList(), page.more());
    }

    /** What the dataset says about a session: all but the visitor's hash, which the test cannot know. */
    private record Visit(LocalDate startDate, Instant started, Instant ended, long events, long pageviews,
            String entryPage, String exitPage) {

        static Visit of(final StatsRepository.Session session) {
            return new Visit(session.startDate(), session.startedAt(), session.endedAt(), session.events(),
                    session.pageviews(), session.entryPage(), session.exitPage());
        }
    }
}
