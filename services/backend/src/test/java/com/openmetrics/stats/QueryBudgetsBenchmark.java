package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import com.openmetrics.stats.QueryBudgets.Budgets;
import com.openmetrics.stats.QueryBudgets.Result;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The performance budgets of the main stats queries (issue #105; tools/benchmark/README.md): loads a month of
 * synthetic events from the ordering-key benchmark's generator (tools/benchmark/generate-events.mjs) into ClickHouse
 * in Testcontainers, builds the rollups with the real jobs, runs the queries of the Dashboard, Reports and the Live
 * page through {@link StatsRepository} for a large, a medium and a small site, and fails if a p95 duration is over its
 * budget in tools/benchmark/budgets.json. The report is written to target/benchmark/.
 *
 * <p>Not part of {@code ./mvnw verify}: its name matches neither test pattern. Run it with
 * {@code ./mvnw verify -DskipUnitTests -Dit.test=QueryBudgetsBenchmark}; {@code -Dbenchmark.scale} and
 * {@code -Dbenchmark.runs} change the data and the runs, and then the budgets are only reported. It needs Node.js.
 */
@SpringBootTest
class QueryBudgetsBenchmark extends AbstractIntegrationTest {

    private static final Logger LOG = LoggerFactory.getLogger(QueryBudgetsBenchmark.class);

    private static final Path ROOT = Path.of("..", "..").toAbsolutePath().normalize();

    private static final Path BUDGETS = ROOT.resolve("tools/benchmark/budgets.json");

    private static final Path REPORT = Path.of("target", "benchmark");

    private static final Duration LOAD_TIMEOUT = Duration.ofMinutes(30);

    private static final String ENVIRONMENT = "production";

    private static final ZoneId UTC = ZoneId.of("UTC");

    private static final int ROWS = 10;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private StatsRepository stats;

    @Autowired
    private RollupWindow window;

    @Autowired
    private DailyRollup dailyRollup;

    @Autowired
    private SessionRollup sessionRollup;

    @Autowired
    private PageRollup pageRollup;

    @Autowired
    private BreakdownRollup breakdownRollup;

    @Test
    void shouldKeepTheMainQueriesWithinTheirBudgets() throws IOException, InterruptedException {
        // GIVEN
        final JsonMapper json = JsonMapper.builder().build();
        final Budgets budgets = json.readValue(BUDGETS.toFile(), Budgets.class);
        final double scale = Double.parseDouble(System.getProperty("benchmark.scale", String.valueOf(budgets.scale())));
        final int runs = Integer.parseInt(System.getProperty("benchmark.runs", String.valueOf(budgets.runs())));
        final boolean enforced = scale == budgets.scale() && runs == budgets.runs();
        final JsonNode generated = json.readTree(generate(scale));
        final LocalDate today = LocalDate.parse(generated.get("today").asString());
        load(generated, today);

        // WHEN
        final List<Result> results = new ArrayList<>();
        for (final String size : List.of("large", "medium", "small")) {
            final ReadableSite site = new ReadableSite(UUID.randomUUID(),
                    UUID.fromString(generated.get("sites").get(size).asString()), "UTC", "EUR");
            // The queries must read the generated events, or the durations say nothing.
            assertThat(stats.aggregate(site, ENVIRONMENT, range("30d"), Set.of(Metric.PAGEVIEWS)).get(Metric.PAGEVIEWS))
                    .as("pageviews of the %s site", size).isNotNull()
                    .satisfies(pageviews -> assertThat(pageviews.longValue()).isPositive());
            for (final Map.Entry<String, Consumer<ReadableSite>> query : queries().entrySet()) {
                results.add(measure(size, query.getKey(), query.getValue(), site, runs, budgets));
            }
        }

        // THEN
        final String heading = "Query budgets, %s (scale %s, %d runs)".formatted(today, scale, runs);
        Files.createDirectories(REPORT);
        final String report = QueryBudgets.markdown(results, heading, enforced);
        Files.writeString(REPORT.resolve("query-budgets.md"), report);
        // Also in the log, which keeps the durations where the job summary is not at hand.
        LOG.info("{}", report);
        json.writeValue(REPORT.resolve("query-budgets.json").toFile(),
                Map.of("date", today.toString(), "scale", scale, "runs", runs, "enforced", enforced, "results", results));
        if (enforced) {
            assertThat(QueryBudgets.failures(results)).as("queries over their budget").isEmpty();
        }
    }

    /**
     * Runs a query once as a warm-up and then {@code runs} times; stops at the first run that fails, such as one over
     * the query limits of StatsProperties, and reports the failure.
     */
    private static Result measure(final String size, final String name, final Consumer<ReadableSite> query,
            final ReadableSite site, final int runs, final Budgets budgets) {
        final List<Double> durations = new ArrayList<>();
        for (int run = 0; run <= runs; run++) {
            final long start = System.nanoTime();
            try {
                query.accept(site);
            } catch (final DataAccessException exception) {
                durations.add((System.nanoTime() - start) / 1_000_000.0);
                final String cause = Objects.requireNonNullElse(exception.getMostSpecificCause().getMessage(), "");
                LOG.warn("{} site, {} failed", size, name, exception);
                return QueryBudgets.failure(size, name, durations, cause.lines().findFirst().orElse(cause), budgets);
            }
            if (run > 0) {
                durations.add((System.nanoTime() - start) / 1_000_000.0);
            }
        }
        return QueryBudgets.result(size, name, durations, budgets);
    }

    /** Runs the generator; returns its JSON. */
    private static String generate(final double scale) throws IOException, InterruptedException {
        final Process node = new ProcessBuilder("node", ROOT.resolve("tools/benchmark/generate-events.mjs").toString(),
                "--scale=" + scale).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        final String output = new String(node.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(node.waitFor()).as("generate-events.mjs exit code").isZero();
        return output;
    }

    /**
     * Inserts the events, merges them, and builds the rollups for the generated days that have closed, as the jobs
     * hold them in production: every closed day from the first.
     */
    private void load(final JsonNode generated, final LocalDate today) {
        long start = System.nanoTime();
        new JdbcTemplate(clickHouse).execute((ConnectionCallback<Void>) connection -> {
            connection.setNetworkTimeout(Runnable::run, Math.toIntExact(LOAD_TIMEOUT.toMillis()));
            final JdbcTemplate jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            for (final JsonNode statement : generated.get("statements")) {
                jdbc.execute(statement.asString());
            }
            jdbc.execute("OPTIMIZE TABLE events FINAL");
            return null;
        });
        LOG.info("Loaded and merged the events in {} s", seconds(start));
        start = System.nanoTime();
        // The jobs build at most their last few days on a first run: mark the day before the data as built.
        final LocalDate before = today.minusDays(30);
        window.built(RollupWindow.EVENTS_DAILY, before);
        window.built(RollupWindow.SESSIONS, before);
        window.built(RollupWindow.PAGES, before);
        for (final Dimension dimension : Dimension.values()) {
            window.built(dimension.rollup(), before);
        }
        dailyRollup.build();
        sessionRollup.build();
        pageRollup.build();
        breakdownRollup.build();
        LOG.info("Built the rollups in {} s", seconds(start));
    }

    private static long seconds(final long start) {
        return Duration.ofNanos(System.nanoTime() - start).toSeconds();
    }

    /** The queries, by name: those of the Dashboard, the Reports tabs and the Live page for their default ranges. */
    private Map<String, Consumer<ReadableSite>> queries() {
        final Map<String, Consumer<ReadableSite>> queries = new LinkedHashMap<>();
        for (final String range : List.of("today", "7d", "30d")) {
            queries.put("aggregate_" + range, site -> stats.aggregate(site, ENVIRONMENT, range(range), Metric.AGGREGATE));
        }
        queries.put("timeseries_hourly_today",
                site -> stats.timeseries(site, ENVIRONMENT, range("today"), Interval.HOUR, Metric.TIMESERIES));
        queries.put("timeseries_daily_30d",
                site -> stats.timeseries(site, ENVIRONMENT, range("30d"), Interval.DAY, Metric.TIMESERIES));
        for (final Dimension dimension : List.of(Dimension.PAGE, Dimension.SOURCE, Dimension.CHANNEL, Dimension.COUNTRY,
                Dimension.DEVICE)) {
            queries.put("breakdown_" + dimension.apiName() + "_30d",
                    site -> stats.breakdown(site, ENVIRONMENT, range("30d"), dimension, ROWS, 0));
        }
        queries.put("pages_30d", site -> stats.pages(site, ENVIRONMENT, range("30d"), PageSort.ENTRIES, ROWS, 0));
        queries.put("custom_events_30d", site -> stats.events(site, ENVIRONMENT, range("30d"), ROWS, 0));
        queries.put("visitors_now", site -> stats.realtime(site, ENVIRONMENT, minutesAgo(5), Instant.now()));
        queries.put("live_minutes", site -> stats.liveMinutes(site, ENVIRONMENT, minutesAgo(30), Instant.now()));
        queries.put("live_pages", site -> stats.livePages(site, ENVIRONMENT, minutesAgo(30), Instant.now()));
        queries.put("live_sources", site -> stats.liveSources(site, ENVIRONMENT, minutesAgo(30), Instant.now()));
        return queries;
    }

    private static StatsRange range(final String preset) {
        return StatsRange.resolve(preset, null, null, UTC, Clock.systemUTC());
    }

    private static Instant minutesAgo(final int minutes) {
        return Instant.now().minus(Duration.ofMinutes(minutes));
    }
}
