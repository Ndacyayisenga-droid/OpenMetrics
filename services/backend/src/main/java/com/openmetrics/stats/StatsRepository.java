package com.openmetrics.stats;

import com.openmetrics.ClickHouse;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Runs the queries of {@link StatsQueries} against ClickHouse. A query over a limit of {@link StatsProperties} fails
 * with {@link QueryTooExpensiveException}; any other failure is a {@link DataAccessException}.
 */
@Repository
@OnlyInRoles({Role.APP, Role.WORKER})
class StatsRepository {

    /** ClickHouse's error codes for a query over a limit: rows, time, memory, bytes, rows or bytes. */
    private static final Set<Integer> LIMIT_ERRORS = Set.of(158, 159, 241, 307, 396);

    private final JdbcTemplate clickHouse;

    private final StatsQueries queries;

    private final RollupWindow rollup;

    StatsRepository(@ClickHouse final DataSource clickHouse, final StatsProperties limits,
            final RollupWindow rollup) {
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
        this.queries = new StatsQueries(limits);
        this.rollup = Objects.requireNonNull(rollup, "rollup must not be null");
    }

    /**
     * A point of a timeseries.
     *
     * @param start when the interval starts
     * @param values the metrics: a {@code Long}, and for bounce rate a {@code BigDecimal} with three decimal places,
     *     absent for an interval without visits
     */
    record Point(Instant start, Map<Metric, Number> values) {
    }

    /**
     * A row of a breakdown.
     *
     * @param value the dimension's value, or {@code null} for none or unknown
     * @param visitors the visitors
     * @param pageviews the pageviews
     * @param visits the visits, for a breakdown of visits; {@code null} for one of pageviews
     */
    record Row(@Nullable String value, long visitors, long pageviews, @Nullable Long visits) {

        /** A row of a breakdown of pageviews. */
        Row(final @Nullable String value, final long visitors, final long pageviews) {
            this(value, visitors, pageviews, null);
        }
    }

    /**
     * A row of the custom events by name.
     *
     * @param name the event name
     * @param customEvents the distinct events
     * @param visitors the visitors
     */
    record EventRow(String name, long customEvents, long visitors) {
    }

    /**
     * A page of the visits that started in a range.
     *
     * @param page the pathname
     * @param entries the visits whose first pageview was this page
     * @param bounces the entries of visits whose only event was that pageview
     * @param exits the visits whose last pageview was this page
     * @param pageviews the pageviews of this page in the visits
     * @param timedPageviews the pageviews followed by another pageview of their visit
     * @param timeMillis the sum of the times of those pageviews to the next pageview, in milliseconds
     * @param pageVisits the visits that viewed this page
     * @param scrolledVisits those of them with a {@code scroll_depth} event on this page
     * @param depthSum the sum over those visits of the deepest scroll depth reached on this page, in percent
     */
    record PageRow(String page, long entries, long bounces, long exits, long pageviews, long timedPageviews,
            long timeMillis, long pageVisits, long scrolledVisits, long depthSum) {

        /**
         * The average of the deepest scroll depth each visit reached on this page, in whole percent. A visit without
         * a {@code scroll_depth} event on the page counts as 0, as it scrolled less than a quarter. Empty if no visit
         * has one: the site does not track scroll depth, at least not in the range.
         */
        Optional<Integer> scrollDepth() {
            return scrolledVisits == 0 ? Optional.empty() : Optional.of(BigDecimal.valueOf(depthSum)
                    .divide(BigDecimal.valueOf(pageVisits), 0, RoundingMode.HALF_UP).intValueExact());
        }

        /** Bounces divided by entries, to three decimal places; empty without entries. */
        Optional<BigDecimal> bounceRate() {
            return entries == 0 ? Optional.empty() : Optional.of(BigDecimal.valueOf(bounces)
                    .divide(BigDecimal.valueOf(entries), 3, RoundingMode.HALF_UP));
        }

        /**
         * The average time to the next pageview of the visit, to the second; empty if no pageview has a next one.
         * The last pageview of a visit has no time on page and is left out.
         */
        Optional<Duration> timeOnPage() {
            return timedPageviews == 0 ? Optional.empty() : Optional.of(Duration.ofSeconds(BigDecimal.valueOf(
                    timeMillis).divide(BigDecimal.valueOf(timedPageviews * 1000), 0, RoundingMode.HALF_UP)
                    .longValueExact()));
        }
    }

    /**
     * One page of rows.
     *
     * @param rows the rows, at most the requested number
     * @param more whether there are rows after these
     */
    record Page<T>(List<T> rows, boolean more) {

        Page {
            rows = List.copyOf(rows);
        }

        /** The first {@code limit} rows of one more than a page. */
        static <T> Page<T> of(final List<T> rows, final int limit) {
            return rows.size() > limit ? new Page<>(rows.subList(0, limit), true) : new Page<>(rows, false);
        }
    }

    /**
     * The totals of a range.
     *
     * @return each metric's value: a {@code Long}; for average daily visitors a {@code BigDecimal} with one decimal
     *     place; for the visit metrics as {@link SessionTotals} computes them, the value or {@code null} where it has
     *     none, with visit duration in seconds
     */
    Map<Metric, @Nullable Number> aggregate(final ReadableSite site, final String environment,
            final StatsRange range, final Set<Metric> metrics) {
        return aggregate(site, environment, range, metrics, Filters.NONE);
    }

    /** The totals of a range over the events that match the filters, as {@link #aggregate} without filters. */
    Map<Metric, @Nullable Number> aggregate(final ReadableSite site, final String environment,
            final StatsRange range, final Set<Metric> metrics, final Filters filters) {
        final Map<Metric, @Nullable Number> values = new EnumMap<>(Metric.class);
        final Set<Metric> events = EnumSet.copyOf(Metric.EVENTS);
        events.retainAll(metrics);
        if (!events.isEmpty()) {
            final StatsQueries.Query query = queries.aggregate(site, environment, range, events, filters,
                    rollup.current());
            run(() -> clickHouse.queryForObject(query.sql(), (row, number) -> {
                for (final Metric metric : events) {
                    values.put(metric, metric == Metric.AVERAGE_DAILY_VISITORS
                            ? BigDecimal.valueOf(row.getLong(Metric.VISITORS.apiName()))
                                    .divide(BigDecimal.valueOf(range.days()), 1, RoundingMode.HALF_UP)
                            : row.getLong(metric.apiName()));
                }
                return values;
            }, query.parameters().toArray()));
        }
        if (!Collections.disjoint(metrics, Metric.SESSIONS)) {
            final SessionTotals totals = sessionTotals(site, environment, range, filters);
            for (final Metric metric : metrics) {
                switch (metric) {
                    case VISITS -> values.put(metric, totals.visits());
                    case BOUNCE_RATE -> values.put(metric, totals.bounceRate().orElse(null));
                    case VISIT_DURATION -> values.put(metric,
                            totals.visitDuration().map(Duration::toSeconds).orElse(null));
                    case VIEWS_PER_VISIT -> values.put(metric, totals.viewsPerVisit().orElse(null));
                    default -> {
                        // An event metric, read above.
                    }
                }
            }
        }
        return values;
    }

    /**
     * The intervals of a range that have events, oldest first. Bounce rate is absent from an interval without
     * visits; any other metric asked for is in every interval.
     */
    List<Point> timeseries(final ReadableSite site, final String environment, final StatsRange range,
            final Interval interval, final Set<Metric> metrics) {
        return timeseries(site, environment, range, interval, metrics, Filters.NONE);
    }

    /** The intervals of a range over the events that match the filters, as {@link #timeseries} without filters. */
    List<Point> timeseries(final ReadableSite site, final String environment, final StatsRange range,
            final Interval interval, final Set<Metric> metrics, final Filters filters) {
        final Map<Instant, Map<Metric, Number>> points = new TreeMap<>();
        final Set<Metric> events = EnumSet.copyOf(Metric.EVENTS);
        events.retainAll(metrics);
        if (!events.isEmpty()) {
            final StatsQueries.Query query = queries.timeseries(site, environment, range, interval, events,
                    filters, rollup.current());
            run(() -> clickHouse.query(query.sql(), (row, number) -> {
                final Map<Metric, Number> values = point(points, row.getLong("start"));
                for (final Metric metric : events) {
                    values.put(metric, row.getLong(metric.apiName()));
                }
                return values;
            }, query.parameters().toArray()));
        }
        if (!Collections.disjoint(metrics, Metric.SESSIONS)) {
            final StatsQueries.Query query = queries.sessionTimeseries(site, environment, range, interval,
                    filters, rollup.current(RollupWindow.SESSIONS));
            run(() -> clickHouse.query(query.sql(), (row, number) -> {
                final Map<Metric, Number> values = point(points, row.getLong("start"));
                final long visits = row.getLong("visits");
                if (metrics.contains(Metric.VISITS)) {
                    values.put(Metric.VISITS, visits);
                }
                if (metrics.contains(Metric.BOUNCE_RATE)) {
                    new SessionTotals(visits, row.getLong("bounces"), 0, 0, 0).bounceRate()
                            .ifPresent(rate -> values.put(Metric.BOUNCE_RATE, rate));
                }
                return values;
            }, query.parameters().toArray()));
        }
        return points.entrySet().stream().map(entry -> {
            for (final Metric metric : metrics) {
                if (metric != Metric.BOUNCE_RATE) {
                    entry.getValue().putIfAbsent(metric, 0L);
                }
            }
            return new Point(entry.getKey(), entry.getValue());
        }).toList();
    }

    private static Map<Metric, Number> point(final Map<Instant, Map<Metric, Number>> points, final long start) {
        return points.computeIfAbsent(Instant.ofEpochSecond(start), key -> new EnumMap<>(Metric.class));
    }

    /** One page of a dimension's values. */
    Page<Row> breakdown(final ReadableSite site, final String environment, final StatsRange range,
            final Dimension dimension, final int limit, final long offset) {
        return breakdown(site, environment, range, dimension, limit, offset, Filters.NONE);
    }

    /** One page of a dimension's values over the pageviews that match the filters. */
    Page<Row> breakdown(final ReadableSite site, final String environment, final StatsRange range,
            final Dimension dimension, final int limit, final long offset, final Filters filters) {
        final StatsQueries.Query query = queries.breakdown(site, environment, range, dimension, limit, offset,
                filters, rollup.current(dimension.rollup()));
        return Page.of(run(() -> clickHouse.query(query.sql(), (row, number) -> new Row(row.getString("value"),
                row.getLong("visitors"), row.getLong("pageviews")), query.parameters().toArray())), limit);
    }

    /**
     * One page of a dimension's values over the visits that started in the range and have an event matching the
     * filters, each under the value of its first event.
     */
    Page<Row> visitBreakdown(final ReadableSite site, final String environment, final StatsRange range,
            final Dimension dimension, final int limit, final long offset, final Filters filters) {
        final StatsQueries.Query query = queries.visitBreakdown(site, environment, range, dimension, limit, offset,
                filters, rollup.current(RollupWindow.SESSIONS));
        return Page.of(run(() -> clickHouse.query(query.sql(), (row, number) -> new Row(row.getString("value"),
                row.getLong("visitors"), row.getLong("pageviews"), row.getLong("visits")),
                query.parameters().toArray())), limit);
    }

    /** One page of the custom events by name. */
    Page<EventRow> events(final ReadableSite site, final String environment, final StatsRange range,
            final int limit, final long offset) {
        return events(site, environment, range, limit, offset, Filters.NONE);
    }

    /** One page of the custom events by name, over the events that match the filters. */
    Page<EventRow> events(final ReadableSite site, final String environment, final StatsRange range,
            final int limit, final long offset, final Filters filters) {
        final StatsQueries.Query query = queries.events(site, environment, range, limit, offset, filters,
                rollup.current());
        return Page.of(run(() -> clickHouse.query(query.sql(), (row, number) -> new EventRow(row.getString("name"),
                row.getLong("custom_events"), row.getLong("visitors")), query.parameters().toArray())), limit);
    }

    /** One page of the pages of the visits that started in the range. */
    Page<PageRow> pages(final ReadableSite site, final String environment, final StatsRange range,
            final PageSort sort, final int limit, final long offset) {
        return pages(site, environment, range, sort, limit, offset, Filters.NONE);
    }

    /** One page of the pages of the visits that started in the range and have an event matching the filters. */
    Page<PageRow> pages(final ReadableSite site, final String environment, final StatsRange range,
            final PageSort sort, final int limit, final long offset, final Filters filters) {
        final StatsQueries.Query query = queries.pages(site, environment, range, sort, limit, offset, filters,
                rollup.current(RollupWindow.PAGES));
        return Page.of(run(() -> clickHouse.query(query.sql(), (row, number) -> new PageRow(row.getString("page"),
                row.getLong("entries"), row.getLong("bounces"), row.getLong("exits"), row.getLong("pageviews"),
                row.getLong("timed_pageviews"), row.getLong("time_ms"), row.getLong("page_visits"),
                row.getLong("scrolled_visits"), row.getLong("depth_sum")), query.parameters().toArray())), limit);
    }

    /**
     * A session (docs/ARCHITECTURE.md section 6.3), shown as a visit.
     *
     * @param startDate the site-local date on which it started
     * @param visitorId the visitor's daily hash, unsigned
     * @param startedAt the time of its first event
     * @param endedAt the time of its last event
     * @param events its distinct events
     * @param pageviews its pageviews
     * @param entryPage the pathname of its first pageview, empty without one
     * @param exitPage the pathname of its last pageview, empty without one
     * @param referrerHost the referrer host of its first event
     * @param channel the channel of its first event
     */
    record Session(LocalDate startDate, long visitorId, Instant startedAt, Instant endedAt, long events,
            long pageviews, String entryPage, String exitPage, String referrerHost, String channel) {
    }

    /** Every session that started in a range, by start time, from the table or computed from raw events. */
    List<Session> sessions(final ReadableSite site, final String environment, final StatsRange range) {
        final StatsQueries.Query query = queries.sessions(site, environment, range,
                rollup.current(RollupWindow.SESSIONS));
        return run(() -> clickHouse.query(query.sql(), (row, number) -> new Session(
                row.getObject("start_date", LocalDate.class), Long.parseUnsignedLong(row.getString("visitor_id")),
                Instant.ofEpochMilli(row.getLong("started_ms")), Instant.ofEpochMilli(row.getLong("ended_ms")),
                row.getLong("events"),
                row.getLong("pageviews"), row.getString("entry_page"), row.getString("exit_page"),
                row.getString("referrer_host"), row.getString("channel")), query.parameters().toArray()));
    }

    /**
     * The session totals of a range (docs/ARCHITECTURE.md section 6.4), from which the session metrics are computed.
     *
     * @param visits the visits (sessions) that started in the range
     * @param bounces the visits whose only event is one pageview: one pageview and no engagement event
     * @param pageviews the pageviews in the visits
     * @param timedVisits the visits with more than one event, over which the visit duration is averaged
     * @param durationMillis the sum of the durations of the timed visits (last event time minus first)
     */
    record SessionTotals(long visits, long bounces, long pageviews, long timedVisits, long durationMillis) {

        /** Bounces divided by visits, to three decimal places; empty without visits. */
        Optional<BigDecimal> bounceRate() {
            return visits == 0 ? Optional.empty() : Optional.of(BigDecimal.valueOf(bounces)
                    .divide(BigDecimal.valueOf(visits), 3, RoundingMode.HALF_UP));
        }

        /**
         * The average duration of the visits with more than one event, to the second; empty without such visits.
         * Single-event visits have no duration and are left out.
         */
        Optional<Duration> visitDuration() {
            return timedVisits == 0 ? Optional.empty() : Optional.of(Duration.ofSeconds(BigDecimal.valueOf(
                    durationMillis).divide(BigDecimal.valueOf(timedVisits * 1000), 0, RoundingMode.HALF_UP)
                    .longValueExact()));
        }

        /** Pageviews in visits divided by visits, to two decimal places; empty without visits. */
        Optional<BigDecimal> viewsPerVisit() {
            return visits == 0 ? Optional.empty() : Optional.of(BigDecimal.valueOf(pageviews)
                    .divide(BigDecimal.valueOf(visits), 2, RoundingMode.HALF_UP));
        }
    }

    /** The session totals of a range, from the table for built days and from the raw events for the others. */
    SessionTotals sessionTotals(final ReadableSite site, final String environment, final StatsRange range) {
        return sessionTotals(site, environment, range, Filters.NONE);
    }

    /** The session totals of the sessions with an event matching the filters, from the raw events. */
    SessionTotals sessionTotals(final ReadableSite site, final String environment, final StatsRange range,
            final Filters filters) {
        final StatsQueries.Query query = queries.sessionTotals(site, environment, range, filters,
                rollup.current(RollupWindow.SESSIONS));
        return run(() -> clickHouse.queryForObject(query.sql(), (row, number) -> new SessionTotals(
                row.getLong("visits"), row.getLong("bounces"), row.getLong("visit_pageviews"), row.getLong("timed_visits"),
                row.getLong("duration_ms")), query.parameters().toArray()));
    }

    /**
     * The visits that started in the range and reached each step of a funnel, from the raw events.
     *
     * @param steps the steps' conditions, in order
     * @param filters the filters, which every event that completes a step must also match
     * @return the visits at each step, in the steps' order
     */
    List<Long> funnel(final ReadableSite site, final String environment, final StatsRange range,
            final List<Filters.Condition> steps, final Filters filters) {
        final StatsQueries.Query query = queries.funnel(site, environment, range, steps, filters);
        final long[] atLevel = new long[steps.size() + 1];
        run(() -> clickHouse.query(query.sql(), (row, number) -> atLevel[row.getInt("level")] = row.getLong("visits"),
                query.parameters().toArray()));
        // A visit that reached a step also reached every step before it.
        final List<Long> visits = new ArrayList<>();
        long reached = 0;
        for (int level = steps.size(); level >= 1; level--) {
            reached += atLevel[level];
            visits.addFirst(reached);
        }
        return List.copyOf(visits);
    }

    /**
     * The conversions of goals in the range, from the raw events in one query: the visits with an event that matches
     * the filters and the goal, for goals counted by visits.
     *
     * @param goals the goals' conditions
     * @return each goal's conversions, in the goals' order; empty without goals
     */
    List<Long> goalVisits(final ReadableSite site, final String environment, final StatsRange range,
            final Filters filters, final List<Filters.Condition> goals) {
        return goals.isEmpty() ? List.of()
                : goalCounts(queries.goalVisits(site, environment, range, filters, goals), goals.size());
    }

    /**
     * The conversions of goals in the range, from the raw events in one query: the visitors (per day, as
     * {@link Metric#VISITORS}) with an event that matches the filters and the goal, for goals counted by visitors.
     *
     * @param goals the goals' conditions
     * @return each goal's conversions, in the goals' order; empty without goals
     */
    List<Long> goalVisitors(final ReadableSite site, final String environment, final StatsRange range,
            final Filters filters, final List<Filters.Condition> goals) {
        return goals.isEmpty() ? List.of()
                : goalCounts(queries.goalVisitors(site, environment, range, filters, goals), goals.size());
    }

    private List<Long> goalCounts(final StatsQueries.Query query, final int goals) {
        return run(() -> clickHouse.queryForObject(query.sql(), (row, number) -> {
            final List<Long> counts = new ArrayList<>();
            for (int i = 0; i < goals; i++) {
                counts.add(row.getLong("goal_" + i));
            }
            return List.copyOf(counts);
        }, query.parameters().toArray()));
    }

    /** The revenue of the range per local date, original currency and refund or not, with the rates to convert it. */
    List<RevenueReport.Row> revenue(final ReadableSite site, final String environment, final StatsRange range,
            final Filters filters) {
        final StatsQueries.Query query = queries.revenue(site, environment, range, filters);
        return List.copyOf(run(() -> clickHouse.query(query.sql(), (row, number) -> new RevenueReport.Row(
                row.getObject("local_date", LocalDate.class), row.getString("currency"), row.getInt("refund") == 1,
                row.getBigDecimal("amount"), row.getLong("events"), row.getBigDecimal("from_rate"),
                row.getObject("from_date", LocalDate.class), row.getBigDecimal("to_rate"),
                row.getObject("to_date", LocalDate.class)), query.parameters().toArray())));
    }

    /** The minutes after {@code from} up to {@code to} that have events, oldest first. */
    List<LiveMinute> liveMinutes(final ReadableSite site, final String environment, final Instant from,
            final Instant to) {
        return liveMinutes(site, environment, from, to, Filters.NONE);
    }

    /** The minutes with events matching the filters after {@code from} up to {@code to}, oldest first. */
    List<LiveMinute> liveMinutes(final ReadableSite site, final String environment, final Instant from,
            final Instant to, final Filters filters) {
        final StatsQueries.Query query = queries.liveMinutes(site, environment, from, to, filters);
        return List.copyOf(run(() -> clickHouse.query(query.sql(), (row, number) -> new LiveMinute(
                Instant.ofEpochSecond(row.getLong("minute")), row.getLong("pageviews"), row.getLong("visitors")),
                query.parameters().toArray())));
    }

    /** The pages with the most visitors after {@code from} up to {@code to}, as rows of the page. */
    List<Row> livePages(final ReadableSite site, final String environment, final Instant from, final Instant to) {
        return livePages(site, environment, from, to, Filters.NONE);
    }

    /** The pages with the most visitors among the pageviews matching the filters, as rows of the page. */
    List<Row> livePages(final ReadableSite site, final String environment, final Instant from, final Instant to,
            final Filters filters) {
        final StatsQueries.Query query = queries.livePages(site, environment, from, to, filters);
        return List.copyOf(run(() -> clickHouse.query(query.sql(), (row, number) -> new Row(row.getString("page"),
                row.getLong("visitors"), row.getLong("pageviews")), query.parameters().toArray())));
    }

    /** The sources with the most visitors after {@code from} up to {@code to}, as rows without pageviews. */
    List<Row> liveSources(final ReadableSite site, final String environment, final Instant from, final Instant to) {
        return liveSources(site, environment, from, to, Filters.NONE);
    }

    /** The sources with the most visitors among the pageviews matching the filters, as rows without pageviews. */
    List<Row> liveSources(final ReadableSite site, final String environment, final Instant from, final Instant to,
            final Filters filters) {
        final StatsQueries.Query query = queries.liveSources(site, environment, from, to, filters);
        return List.copyOf(run(() -> clickHouse.query(query.sql(), (row, number) -> new Row(row.getString("source"),
                row.getLong("visitors"), 0), query.parameters().toArray())));
    }

    /**
     * A minute of the live activity.
     *
     * @param start the start of the minute
     * @param pageviews its pageviews
     * @param visitors its distinct visitors
     */
    record LiveMinute(Instant start, long pageviews, long visitors) {
    }

    /** The distinct visitors with an event after {@code from} up to {@code to}. */
    long realtime(final ReadableSite site, final String environment, final Instant from, final Instant to) {
        return realtime(site, environment, from, to, Filters.NONE);
    }

    /** The distinct visitors with an event matching the filters after {@code from} up to {@code to}. */
    long realtime(final ReadableSite site, final String environment, final Instant from, final Instant to,
            final Filters filters) {
        final StatsQueries.Query query = queries.realtime(site, environment, from, to, filters);
        return run(() -> clickHouse.queryForObject(query.sql(), Long.class, query.parameters().toArray()));
    }

    private static <T> T run(final Supplier<@Nullable T> query) {
        try {
            return Objects.requireNonNull(query.get());
        } catch (final DataAccessException exception) {
            for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                if (cause instanceof final SQLException sql && LIMIT_ERRORS.contains(sql.getErrorCode())) {
                    throw new QueryTooExpensiveException(exception);
                }
            }
            throw exception;
        }
    }
}
