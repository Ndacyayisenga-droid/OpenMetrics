package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * The query builder of the Stats API (docs/ARCHITECTURE.md sections 5.5 and 8.4): turns metrics, dimensions and a
 * range into parameterized ClickHouse SQL. Totals and daily points read the days built into the rollup
 * {@code events_daily} from there and every other day, such as today, from the raw {@code events}, and so do custom
 * events by name; hourly points, breakdowns and visitors now read only raw events. Each day is read from one of the two, and both give the same numbers for a day.
 *
 * <ul>
 *   <li>SQL text comes only from the allow-listed {@link Metric}, {@link Dimension}, {@link Interval} and
 *       {@link Filters.Operator} constants; every value (site, environment, dates, timezone, filter values, limit,
 *       offset) is a {@code ?} parameter.</li>
 *   <li>With {@link Filters}, every query reads the raw events.</li>
 *   <li>The site comes from the authorization result ({@link ReadableSite}), never from the request.</li>
 *   <li>Every query reads one environment and the range's local dates, leaves bots out, and carries the limits of
 *       {@link StatsProperties} in its {@code SETTINGS}.</li>
 * </ul>
 */
final class StatsQueries {

    /** The longest page of a breakdown. */
    static final int MAX_BREAKDOWN_ROWS = 100;

    private static final String FILTER =
            "site_id = ? AND environment = ? AND local_date BETWEEN ? AND ? AND NOT is_bot";

    /** Events after one instant up to another, after {@link #FILTER}. */
    private static final String WINDOW = " AND timestamp > ? AND timestamp <= ?";

    /** The live activity lists at most this many pages and sources (contracts/openapi.yaml, {@code StatsLive}). */
    static final int LIVE_ROWS = 10;

    /** The {@code DateTime64(3, 'UTC')} text of an instant. */
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    /**
     * A query and its parameters, in order.
     *
     * @param sql the SQL
     * @param parameters the values of its {@code ?}s
     */
    record Query(String sql, List<Object> parameters) {

        Query {
            Objects.requireNonNull(sql, "sql must not be null");
            parameters = List.copyOf(parameters);
        }
    }

    private final String settings;

    StatsQueries(final StatsProperties limits) {
        Objects.requireNonNull(limits, "limits must not be null");
        // Numbers from the configuration, not from the request.
        this.settings = "SETTINGS max_execution_time = " + limits.queryTimeout().toSeconds()
                + ", timeout_overflow_mode = 'throw', max_rows_to_read = " + limits.maxRowsToRead()
                + ", read_overflow_mode = 'throw', max_memory_usage = " + limits.maxMemoryUsage().toBytes();
    }

    /**
     * The totals of a range: one row with a column per metric, named by its API name. Average daily visitors is
     * computed from the {@code visitors} column.
     *
     * @param rollup the days built into {@code events_daily}, or {@code null} for none
     */
    Query aggregate(final ReadableSite site, final String environment, final StatsRange range,
            final Set<Metric> metrics, final Filters filters, final RollupWindow.@Nullable Days rollup) {
        if (!Collections.disjoint(metrics, Metric.SESSIONS)) {
            throw new IllegalArgumentException("visit metrics come from sessionTotals: " + metrics);
        }
        final RollupWindow.@Nullable Days days = overlap(range, rollup, filters);
        if (days != null) {
            return combined(null, site, environment, range, metrics, days);
        }
        return new Query("SELECT " + columns(metrics, Metric::expression) + " FROM events WHERE " + FILTER
                + filters.and() + " " + settings, filter(site, environment, range, filters));
    }

    /**
     * A metric over time: one row per interval with events, oldest first, with its start in epoch seconds
     * ({@code start}) and a column per metric.
     *
     * @param rollup the days built into {@code events_daily}, or {@code null} for none; used for {@code day} only
     * @throws ValidationFailedException if {@code hour} is asked for a range of more than
     *     {@value Interval#MAX_HOURLY_DAYS} days
     */
    Query timeseries(final ReadableSite site, final String environment, final StatsRange range,
            final Interval interval, final Set<Metric> metrics, final Filters filters,
            final RollupWindow.@Nullable Days rollup) {
        if (!Metric.TIMESERIES.containsAll(metrics) || !Collections.disjoint(metrics, Metric.SESSIONS)) {
            throw new IllegalArgumentException("not a timeseries metric of events: " + metrics);
        }
        checkHourly(range, interval);
        final RollupWindow.@Nullable Days days = interval == Interval.DAY ? overlap(range, rollup, filters) : null;
        if (days != null) {
            return combined(interval.start(), site, environment, range, metrics, days);
        }
        final List<Object> parameters = new ArrayList<>();
        parameters.add(range.timezone().getId());
        parameters.addAll(filter(site, environment, range, filters));
        return new Query("SELECT " + interval.start() + " AS start, " + columns(metrics, Metric::expression)
                + " FROM events WHERE " + FILTER + filters.and() + " GROUP BY start ORDER BY start " + settings,
                parameters);
    }

    /**
     * The built days of the range from {@code events_daily}, one row per day, and its other days from
     * {@code events}, summed: over the whole range, or per {@code start} if it is given.
     */
    private Query combined(final @Nullable String start, final ReadableSite site, final String environment,
            final StatsRange range, final Set<Metric> metrics, final RollupWindow.Days days) {
        final String key = start == null ? "" : start + " AS start, ";
        final List<Object> parameters = new ArrayList<>();
        if (start != null) {
            parameters.add(range.timezone().getId());
        }
        parameters.addAll(List.of(site.siteId().toString(), environment, days.from().toString(),
                days.through().toString()));
        if (start != null) {
            parameters.add(range.timezone().getId());
        }
        parameters.addAll(filter(site, environment, range, Filters.NONE));
        parameters.addAll(List.of(days.from().toString(), days.through().toString()));
        return new Query("SELECT " + (start == null ? "" : "start, ")
                + columns(metrics, metric -> "sum(" + metric.apiName() + ")")
                + " FROM (SELECT " + key + columns(metrics, Metric::daily) + " FROM events_daily"
                + " WHERE site_id = ? AND environment = ? AND local_date BETWEEN ? AND ? GROUP BY local_date"
                + " UNION ALL SELECT " + key + columns(metrics, Metric::expression) + " FROM events WHERE " + FILTER
                + " AND (local_date < ? OR local_date > ?)" + (start == null ? "" : " GROUP BY start") + ")"
                + (start == null ? "" : " GROUP BY start ORDER BY start") + " " + settings, parameters);
    }

    /**
     * The sessions that started in a range (docs/ARCHITECTURE.md section 6.3): the built start dates from the table
     * {@code sessions}, the others, such as today, computed from the raw events ({@link SessionsSql}). Its columns
     * are those of {@link SessionsSql#COLUMNS}; it has no {@code SETTINGS}, so it can be the source of another query.
     *
     * With filters, only the sessions with an event that matches them, all computed from the raw events.
     *
     * @param rollup the start dates built into {@code sessions}, or {@code null} for none
     */
    static Query sessionSource(final ReadableSite site, final String environment, final StatsRange range,
            final Filters filters, final RollupWindow.@Nullable Days rollup) {
        Objects.requireNonNull(site, "site must not be null");
        Objects.requireNonNull(environment, "environment must not be null");
        final SessionsSql.SiteEnvironment siteEnvironment = new SessionsSql.SiteEnvironment(site.siteId(),
                environment);
        final RollupWindow.@Nullable Days days = overlap(range, rollup, filters);
        if (days == null) {
            return SessionsSql.sessions(siteEnvironment, range.from(), range.to(), filters);
        }
        final List<String> parts = new ArrayList<>();
        final List<Object> parameters = new ArrayList<>();
        parts.add("SELECT local_date AS start_date" + SessionsSql.COLUMNS.substring("start_date".length())
                + " FROM sessions WHERE site_id = ? AND environment = ? AND local_date BETWEEN ? AND ?");
        parameters.addAll(List.of(site.siteId().toString(), environment, days.from().toString(),
                days.through().toString()));
        // The built days are one unbroken range, so at most one part before and one after them is not built.
        if (range.from().isBefore(days.from())) {
            final Query before = SessionsSql.sessions(siteEnvironment, range.from(), days.from().minusDays(1));
            parts.add(before.sql());
            parameters.addAll(before.parameters());
        }
        if (range.to().isAfter(days.through())) {
            final Query after = SessionsSql.sessions(siteEnvironment, days.through().plusDays(1), range.to());
            parts.add(after.sql());
            parameters.addAll(after.parameters());
        }
        return new Query(String.join(" UNION ALL ", parts), parameters);
    }

    /**
     * Every session that started in a range ({@link #sessionSource}), by start time, with its start and end also in
     * epoch milliseconds ({@code started_ms}, {@code ended_ms}): the JDBC driver reads a {@code DateTime64} in the
     * JVM's timezone.
     *
     * @param rollup the start dates built into {@code sessions}, or {@code null} for none
     */
    Query sessions(final ReadableSite site, final String environment, final StatsRange range,
            final RollupWindow.@Nullable Days rollup) {
        final Query source = sessionSource(site, environment, range, Filters.NONE, rollup);
        return new Query("SELECT *, toUnixTimestamp64Milli(started_at) AS started_ms,"
                + " toUnixTimestamp64Milli(ended_at) AS ended_ms FROM (" + source.sql()
                + ") ORDER BY started_at, visitor_id " + settings,
                source.parameters());
    }

    /**
     * The session totals of a range ({@link #sessionSource}): {@code visits}; {@code bounces}, the visits whose only
     * event is one pageview; {@code visit_pageviews}, the pageviews in the visits; {@code timed_visits}, the visits with
     * more than one event; and {@code duration_ms}, the sum of their durations (last event time minus first) in
     * milliseconds.
     *
     * @param rollup the start dates built into {@code sessions}, or {@code null} for none
     */
    Query sessionTotals(final ReadableSite site, final String environment, final StatsRange range,
            final Filters filters, final RollupWindow.@Nullable Days rollup) {
        final Query source = sessionSource(site, environment, range, filters, rollup);
        return new Query("SELECT count() AS visits, countIf(events = 1 AND pageviews = 1) AS bounces,"
                + " sum(pageviews) AS visit_pageviews, countIf(events > 1) AS timed_visits,"
                + " sumIf(toUnixTimestamp64Milli(ended_at) - toUnixTimestamp64Milli(started_at), events > 1)"
                + " AS duration_ms FROM (" + source.sql() + ") " + settings, source.parameters());
    }

    /**
     * The visits over time: one row per interval in which visits started, oldest first, with its start in epoch
     * seconds ({@code start}), {@code visits} and {@code bounces} (as in {@link #sessionTotals}).
     *
     * @param rollup the start dates built into {@code sessions}, or {@code null} for none
     * @throws ValidationFailedException if {@code hour} is asked for a range of more than
     *     {@value Interval#MAX_HOURLY_DAYS} days
     */
    Query sessionTimeseries(final ReadableSite site, final String environment, final StatsRange range,
            final Interval interval, final Filters filters, final RollupWindow.@Nullable Days rollup) {
        checkHourly(range, interval);
        final Query source = sessionSource(site, environment, range, filters, rollup);
        final List<Object> parameters = new ArrayList<>();
        parameters.add(range.timezone().getId());
        parameters.addAll(source.parameters());
        return new Query("SELECT " + interval.sessionStart() + " AS start, count() AS visits,"
                + " countIf(events = 1 AND pageviews = 1) AS bounces FROM (" + source.sql()
                + ") GROUP BY start ORDER BY start " + settings, parameters);
    }

    /** The built days within the range, or {@code null} if there are none or there are filters. */
    private static RollupWindow.@Nullable Days overlap(final StatsRange range,
            final RollupWindow.@Nullable Days rollup, final Filters filters) {
        // A rollup holds every event of its days, so filtered queries read the raw events.
        if (rollup == null || !filters.isEmpty()) {
            return null;
        }
        final LocalDate from = range.from().isAfter(rollup.from()) ? range.from() : rollup.from();
        final LocalDate through = range.to().isBefore(rollup.through()) ? range.to() : rollup.through();
        return from.isAfter(through) ? null : new RollupWindow.Days(from, through);
    }

    /**
     * One page of a dimension's values over pageviews: {@code value} ({@code NULL} for none or unknown),
     * {@code visitors} and {@code pageviews}, by visitors, then pageviews, both descending, then by value. Reads one
     * row more than {@code limit}, which tells whether there is a next page. Built days come from
     * {@code breakdowns_daily} and the others from {@code events}; a value's visitors and pageviews are added up over
     * the days, as the distinct (local date, visitor) pairs and the distinct pageviews are.
     *
     * @param rollup the days of the dimension built into {@code breakdowns_daily}, or {@code null} for none
     */
    Query breakdown(final ReadableSite site, final String environment, final StatsRange range,
            final Dimension dimension, final int limit, final long offset, final Filters filters,
            final RollupWindow.@Nullable Days rollup) {
        page(limit, offset);
        final String raw = "SELECT toNullable(" + dimension.expression() + ") AS value, "
                + Metric.VISITORS.expression() + " AS visitors, uniqExact(event_id) AS pageviews FROM events WHERE "
                + FILTER + filters.and() + " AND name = 'pageview'";
        final String order = " ORDER BY visitors DESC, pageviews DESC, value ASC LIMIT ? OFFSET ? " + settings;
        final RollupWindow.@Nullable Days days = overlap(range, rollup, filters);
        final List<Object> parameters = new ArrayList<>();
        final String sql;
        if (days == null) {
            parameters.addAll(filter(site, environment, range, filters));
            sql = raw + " GROUP BY value" + order;
        } else {
            parameters.addAll(List.of(site.siteId().toString(), environment, days.from().toString(),
                    days.through().toString(), dimension.apiName()));
            parameters.addAll(filter(site, environment, range, Filters.NONE));
            parameters.addAll(List.of(days.from().toString(), days.through().toString()));
            sql = "SELECT value, sum(visitors) AS visitors, sum(pageviews) AS pageviews FROM (SELECT value, visitors,"
                    + " pageviews FROM breakdowns_daily WHERE site_id = ? AND environment = ? AND local_date BETWEEN ?"
                    + " AND ? AND dimension = ? UNION ALL " + raw + " AND (local_date < ? OR local_date > ?)"
                    + " GROUP BY value) GROUP BY value" + order;
        }
        parameters.add(limit + 1);
        parameters.add(offset);
        return new Query(sql, parameters);
    }

    /**
     * One page of a dimension's values over the visits that started in the range, each visit under the value of its
     * first event ({@code count=visits}): {@code value}, {@code visits}, {@code visitors} (per day, as for the totals)
     * and {@code pageviews} (all of the visits' pageviews), by visits, then visitors, both descending, then by value.
     * Reads one row more than {@code limit}, which tells whether there is a next page.
     *
     * @param dimension a dimension that {@linkplain Dimension#groupsVisits() groups visits}
     * @param rollup the start dates built into {@code sessions}, or {@code null} for none
     */
    Query visitBreakdown(final ReadableSite site, final String environment, final StatsRange range,
            final Dimension dimension, final int limit, final long offset, final Filters filters,
            final RollupWindow.@Nullable Days rollup) {
        if (!dimension.groupsVisits()) {
            throw new IllegalArgumentException("Visits are not grouped by " + dimension.apiName());
        }
        page(limit, offset);
        final Query source = sessionSource(site, environment, range, filters, rollup);
        final List<Object> parameters = new ArrayList<>(source.parameters());
        parameters.add(limit + 1);
        parameters.add(offset);
        return new Query("SELECT toNullable(" + dimension.expression() + ") AS value, count() AS visits,"
                + " uniqExact(start_date, visitor_id) AS visitors, sum(pageviews) AS pageviews FROM ("
                + source.sql() + ") GROUP BY value ORDER BY visits DESC, visitors DESC, value ASC LIMIT ? OFFSET ? "
                + settings, parameters);
    }

    /**
     * One page of the custom events by name: {@code name}, {@code custom_events} and {@code visitors}, by custom
     * events, then visitors, both descending, then by name. Reads one row more than {@code limit}, which tells
     * whether there is a next page.
     *
     * @param rollup the days built into {@code events_daily}, or {@code null} for none
     */
    Query events(final ReadableSite site, final String environment, final StatsRange range, final int limit,
            final long offset, final Filters filters, final RollupWindow.@Nullable Days rollup) {
        page(limit, offset);
        final String raw = "SELECT name, " + Metric.CUSTOM_EVENTS.expression() + " AS custom_events, "
                + Metric.VISITORS.expression() + " AS visitors FROM events WHERE " + FILTER + filters.and()
                + " AND name != 'pageview'";
        final String order = " ORDER BY custom_events DESC, visitors DESC, name ASC LIMIT ? OFFSET ? " + settings;
        final RollupWindow.@Nullable Days days = overlap(range, rollup, filters);
        final List<Object> parameters = new ArrayList<>();
        final String sql;
        if (days == null) {
            parameters.addAll(filter(site, environment, range, filters));
            sql = raw + " GROUP BY name" + order;
        } else {
            // Visitors of a name are summed over days, as for the totals: one row per built day and name.
            parameters.addAll(List.of(site.siteId().toString(), environment, days.from().toString(),
                    days.through().toString()));
            parameters.addAll(filter(site, environment, range, Filters.NONE));
            parameters.addAll(List.of(days.from().toString(), days.through().toString()));
            sql = "SELECT name, sum(custom_events) AS custom_events, sum(visitors) AS visitors FROM (SELECT name, "
                    + Metric.CUSTOM_EVENTS.daily() + " AS custom_events, " + Metric.VISITORS.daily()
                    + " AS visitors FROM events_daily WHERE site_id = ? AND environment = ? AND local_date BETWEEN ?"
                    + " AND ? AND name != 'pageview' GROUP BY local_date, name UNION ALL " + raw
                    + " AND (local_date < ? OR local_date > ?) GROUP BY name) GROUP BY name" + order;
        }
        parameters.add(limit + 1);
        parameters.add(offset);
        return new Query(sql, parameters);
    }

    /**
     * One page of the pages of the visits that started in the range, without a rollup: from the raw events (see
     * {@link #pages(ReadableSite, String, StatsRange, PageSort, int, long, Filters, RollupWindow.Days)}).
     */
    Query pages(final ReadableSite site, final String environment, final StatsRange range, final PageSort sort,
            final int limit, final long offset, final Filters filters) {
        return pages(site, environment, range, sort, limit, offset, filters, null);
    }

    /**
     * One page of the pages of the visits that started in the range: the built start dates from the table
     * {@code pages_daily}, the others, such as today, from the raw events ({@link SessionsSql#pageviews}); with
     * filters, all from the raw events. Its columns are {@code page}, {@code entries}, {@code bounces} (entries of visits whose only
     * event was that pageview), {@code exits}, {@code pageviews}, {@code timed_pageviews} (those followed by another
     * pageview of the visit), {@code time_ms} (the sum of their times to it), {@code page_visits} (the visits that
     * viewed the page), {@code scrolled_visits} (those with a {@code scroll_depth} event on it) and {@code depth_sum}
     * (the sum of the deepest depth of each visit on it), by the sort column descending, then
     * pageviews descending, then page. Reads one row more than {@code limit}, which tells whether there is a next page.
     * With filters, only the visits with an event that matches them.
     *
     * @param rollup the start dates built into {@code pages_daily}, or {@code null} for none
     */
    Query pages(final ReadableSite site, final String environment, final StatsRange range, final PageSort sort,
            final int limit, final long offset, final Filters filters, final RollupWindow.@Nullable Days rollup) {
        Objects.requireNonNull(sort, "sort must not be null");
        page(limit, offset);
        final SessionsSql.SiteEnvironment siteEnvironment = new SessionsSql.SiteEnvironment(site.siteId(),
                environment);
        final RollupWindow.@Nullable Days days = overlap(range, rollup, filters);
        final String order = " GROUP BY page ORDER BY " + sort.column() + " DESC"
                + (sort == PageSort.PAGEVIEWS ? "" : ", pageviews DESC") + ", page ASC LIMIT ? OFFSET ? " + settings;
        final List<Object> parameters = new ArrayList<>();
        final String sql;
        if (days == null) {
            final Query source = SessionsSql.pageviews(siteEnvironment, range.from(), range.to(), filters);
            parameters.addAll(source.parameters());
            sql = "SELECT page, " + SessionsSql.pageCounts("") + " FROM (" + source.sql() + ")" + order;
        } else {
            // The parts name their counts with a prefix: the outer sums named like the columns they sum would be
            // read as aggregates of aggregates.
            final List<String> parts = new ArrayList<>();
            parts.add("SELECT page, " + SessionsSql.PAGE_COUNTS.stream().map(column -> column + " AS part_" + column)
                    .collect(Collectors.joining(", "))
                    + " FROM pages_daily WHERE site_id = ? AND environment = ? AND local_date BETWEEN ? AND ?");
            parameters.addAll(List.of(site.siteId().toString(), environment, days.from().toString(),
                    days.through().toString()));
            // The built days are one unbroken range, so at most one part before and one after them is not built.
            if (range.from().isBefore(days.from())) {
                final Query before = SessionsSql.pageviews(siteEnvironment, range.from(), days.from().minusDays(1),
                        Filters.NONE);
                parts.add("SELECT page, " + SessionsSql.pageCounts("part_") + " FROM (" + before.sql()
                        + ") GROUP BY page");
                parameters.addAll(before.parameters());
            }
            if (range.to().isAfter(days.through())) {
                final Query after = SessionsSql.pageviews(siteEnvironment, days.through().plusDays(1), range.to(),
                        Filters.NONE);
                parts.add("SELECT page, " + SessionsSql.pageCounts("part_") + " FROM (" + after.sql()
                        + ") GROUP BY page");
                parameters.addAll(after.parameters());
            }
            sql = "SELECT page, " + SessionsSql.PAGE_COUNTS.stream()
                    .map(column -> "sum(part_" + column + ") AS " + column).collect(Collectors.joining(", "))
                    + " FROM (" + String.join(" UNION ALL ", parts) + ")" + order;
        }
        parameters.add(limit + 1);
        parameters.add(offset);
        return new Query(sql, parameters);
    }

    /**
     * The conversions of goals counted by visits, in one pass over the raw events
     * ({@link SessionsSql#goalVisits}): one row with a column {@code goal_<i>} per goal, in order.
     */
    Query goalVisits(final ReadableSite site, final String environment, final StatsRange range,
            final Filters filters, final List<Filters.Condition> goals) {
        final Query source = SessionsSql.goalVisits(new SessionsSql.SiteEnvironment(site.siteId(), environment),
                range.from(), range.to(), filters, goals);
        return new Query(source.sql() + " " + settings, source.parameters());
    }

    /**
     * The conversions of goals counted by visitors, in one pass over the raw events: one row with a column
     * {@code goal_<i>} per goal, in order, with the visitors (distinct local date and visitor, as
     * {@link Metric#VISITORS}) of the events that match the filters and the goal.
     */
    Query goalVisitors(final ReadableSite site, final String environment, final StatsRange range,
            final Filters filters, final List<Filters.Condition> goals) {
        if (goals.isEmpty()) {
            throw new IllegalArgumentException("at least one goal");
        }
        // The columns come before the events' condition in the SQL text, so do their parameters.
        final List<Object> parameters = new ArrayList<>();
        final List<String> columns = new ArrayList<>();
        for (int i = 0; i < goals.size(); i++) {
            columns.add("uniqExactIf(local_date, visitor_id, (" + goals.get(i).sql() + ")) AS goal_" + i);
            parameters.addAll(goals.get(i).parameters());
        }
        parameters.addAll(filter(site, environment, range, filters));
        return new Query("SELECT " + String.join(", ", columns) + " FROM events WHERE " + FILTER + filters.and() + " "
                + settings, parameters);
    }

    /**
     * The funnel of the visits that started in the range, from the raw events ({@link SessionsSql#funnel}): one row
     * per {@code level} reached, with its {@code visits}.
     */
    Query funnel(final ReadableSite site, final String environment, final StatsRange range,
            final List<Filters.Condition> steps, final Filters filters) {
        final Query source = SessionsSql.funnel(new SessionsSql.SiteEnvironment(site.siteId(), environment),
                range.from(), range.to(), steps, filters);
        return new Query(source.sql() + " " + settings, source.parameters());
    }

    /**
     * The revenue of the range (docs/ARCHITECTURE.md section 8.5): the events with revenue, duplicates removed, summed
     * as absolute amounts per local date, original currency and whether they are refunds ({@code refund}: 1 for events
     * named {@code refund} and for negative amounts), with their count ({@code events}). Each row has the reference rate of its currency
     * ({@code from_rate}, {@code from_date}) and of the reporting currency ({@code to_rate}, {@code to_date}): the
     * latest rate in {@code fx_rates} on or before the row's date, or nulls if there is none (always for EUR, which has
     * no rates).
     */
    Query revenue(final ReadableSite site, final String environment, final StatsRange range, final Filters filters) {
        final String rates = "(SELECT currency, date, argMax(rate, loaded_at) AS rate FROM fx_rates"
                + " GROUP BY currency, date)";
        final List<Object> parameters = new ArrayList<>();
        parameters.add(site.reportingCurrency());
        parameters.addAll(filter(site, environment, range, filters));
        return new Query("SELECT g.local_date AS local_date, g.currency AS currency, g.refund AS refund,"
                + " g.amount AS amount, g.events AS events, f.rate AS from_rate, f.date AS from_date,"
                + " t.rate AS to_rate, t.date AS to_date FROM (SELECT local_date, revenue_currency AS currency,"
                + " toUInt8(name = 'refund' OR revenue_amount < 0) AS refund, sum(abs(revenue_amount)) AS amount,"
                + " count() AS events,"
                + " ? AS reporting FROM (SELECT local_date, revenue_currency, name, revenue_amount FROM events WHERE "
                + FILTER + filters.and() + " AND revenue_amount IS NOT NULL LIMIT 1 BY event_id)"
                + " GROUP BY local_date, currency, refund) AS g"
                + " ASOF LEFT JOIN " + rates + " AS f ON g.currency = f.currency AND g.local_date >= f.date"
                + " ASOF LEFT JOIN " + rates + " AS t ON g.reporting = t.currency AND g.local_date >= t.date"
                + " ORDER BY local_date, currency, refund " + settings + ", join_use_nulls = 1", parameters);
    }

    /**
     * Visitors now: the distinct visitors with an event after {@code from} up to {@code to}, in one column
     * {@code visitors}. The local dates of the two instants narrow the parts read.
     */
    Query realtime(final ReadableSite site, final String environment, final Instant from, final Instant to) {
        return realtime(site, environment, from, to, Filters.NONE);
    }

    /** Visitors now, as {@link #realtime(ReadableSite, String, Instant, Instant)}, of the events matching the filters. */
    Query realtime(final ReadableSite site, final String environment, final Instant from, final Instant to,
            final Filters filters) {
        return new Query("SELECT uniqExact(visitor_id) AS visitors FROM events WHERE " + FILTER + WINDOW
                + filters.and() + " " + settings, window(site, environment, from, to, filters));
    }

    /**
     * The live activity's minutes: per minute ({@code minute}, its start in seconds since the epoch) after {@code from} up to {@code to}
     * that has events, the {@code pageviews} and the {@code visitors}. Minutes without events have no row.
     */
    Query liveMinutes(final ReadableSite site, final String environment, final Instant from, final Instant to) {
        return liveMinutes(site, environment, from, to, Filters.NONE);
    }

    /** The live activity's minutes, of the events matching the filters. */
    Query liveMinutes(final ReadableSite site, final String environment, final Instant from, final Instant to,
            final Filters filters) {
        return new Query("SELECT toUnixTimestamp(toStartOfMinute(timestamp)) AS minute, uniqExactIf(event_id, name = 'pageview')"
                + " AS pageviews, " + Metric.VISITORS.expression() + " AS visitors FROM events WHERE " + FILTER
                + WINDOW + filters.and() + " GROUP BY minute ORDER BY minute " + settings,
                window(site, environment, from, to, filters));
    }

    /**
     * The live activity's top pages: the {@value #LIVE_ROWS} pathnames ({@code page}) with the most {@code visitors}
     * among the pageviews after {@code from} up to {@code to}, with their {@code pageviews}.
     */
    Query livePages(final ReadableSite site, final String environment, final Instant from, final Instant to) {
        return livePages(site, environment, from, to, Filters.NONE);
    }

    /** The live activity's top pages, among the pageviews matching the filters. */
    Query livePages(final ReadableSite site, final String environment, final Instant from, final Instant to,
            final Filters filters) {
        return new Query("SELECT pathname AS page, " + Metric.VISITORS.expression() + " AS visitors,"
                + " uniqExact(event_id) AS pageviews FROM events WHERE " + FILTER + WINDOW + filters.and()
                + " AND name = 'pageview' GROUP BY page ORDER BY visitors DESC, pageviews DESC, page ASC LIMIT "
                + LIVE_ROWS + " " + settings, window(site, environment, from, to, filters));
    }

    /**
     * The live activity's top sources: the {@value #LIVE_ROWS} values of the {@code source} dimension ({@code source},
     * null for direct traffic) with the most {@code visitors} among the pageviews after {@code from} up to {@code to}.
     */
    Query liveSources(final ReadableSite site, final String environment, final Instant from, final Instant to) {
        return liveSources(site, environment, from, to, Filters.NONE);
    }

    /** The live activity's top sources, among the pageviews matching the filters. */
    Query liveSources(final ReadableSite site, final String environment, final Instant from, final Instant to,
            final Filters filters) {
        return new Query("SELECT toNullable(" + Dimension.SOURCE.expression() + ") AS source, "
                + Metric.VISITORS.expression() + " AS visitors FROM events WHERE " + FILTER + WINDOW + filters.and()
                + " AND name = 'pageview' GROUP BY source ORDER BY visitors DESC, source ASC NULLS FIRST LIMIT "
                + LIVE_ROWS + " " + settings, window(site, environment, from, to, filters));
    }

    /** The parameters of {@link #FILTER} and {@link #WINDOW}; the local dates of the two instants narrow the parts read. */
    private static List<Object> window(final ReadableSite site, final String environment, final Instant from,
            final Instant to, final Filters filters) {
        final List<Object> parameters = new ArrayList<>(window(site, environment, from, to));
        parameters.addAll(Objects.requireNonNull(filters, "filters must not be null").parameters());
        return parameters;
    }

    private static List<Object> window(final ReadableSite site, final String environment, final Instant from,
            final Instant to) {
        Objects.requireNonNull(site, "site must not be null");
        Objects.requireNonNull(environment, "environment must not be null");
        if (!from.isBefore(to)) {
            throw new IllegalArgumentException("from must be before to");
        }
        final ZoneId zone = ZoneId.of(site.timezone());
        return List.of(site.siteId().toString(), environment, LocalDate.ofInstant(from, zone).toString(),
                LocalDate.ofInstant(to, zone).toString(), TIMESTAMP.format(from), TIMESTAMP.format(to));
    }

    private static void checkHourly(final StatsRange range, final Interval interval) {
        if (interval == Interval.HOUR && range.days() > Interval.MAX_HOURLY_DAYS) {
            throw new ValidationFailedException(new FieldError("#/query/interval", "out_of_range",
                    "interval=hour is allowed for ranges of at most " + Interval.MAX_HOURLY_DAYS + " days."));
        }
    }

    private static void page(final int limit, final long offset) {
        if (limit < 1 || limit > MAX_BREAKDOWN_ROWS || offset < 0) {
            throw new IllegalArgumentException("limit must be 1 to " + MAX_BREAKDOWN_ROWS + ", offset not negative");
        }
    }

    /** A column per metric, named by its API name; average daily visitors is the {@code visitors} column. */
    private static String columns(final Set<Metric> metrics, final Function<Metric, @Nullable String> expression) {
        if (metrics.isEmpty()) {
            throw new IllegalArgumentException("metrics must not be empty");
        }
        return metrics.stream().map(metric -> metric == Metric.AVERAGE_DAILY_VISITORS ? Metric.VISITORS : metric)
                .distinct().map(metric -> expression.apply(metric) + " AS " + metric.apiName())
                .collect(Collectors.joining(", "));
    }

    /** The parameters of {@code FILTER} and then of the filters' conditions. */
    private static List<Object> filter(final ReadableSite site, final String environment, final StatsRange range,
            final Filters filters) {
        Objects.requireNonNull(site, "site must not be null");
        Objects.requireNonNull(environment, "environment must not be null");
        Objects.requireNonNull(range, "range must not be null");
        final List<Object> parameters = new ArrayList<>(List.of(site.siteId().toString(), environment,
                range.from().toString(), range.to().toString()));
        parameters.addAll(filters.parameters());
        return parameters;
    }
}
