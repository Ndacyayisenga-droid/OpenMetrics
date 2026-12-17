package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * The query builder of the Stats API (docs/ARCHITECTURE.md sections 5.5 and 8.4): turns metrics, dimensions and a
 * range into parameterized ClickHouse SQL. Totals and daily points read the days built into the rollup
 * {@code events_daily} from there and every other day, such as today, from the raw {@code events}; hourly points and
 * breakdowns read only raw events. Each day is read from one of the two, and both give the same numbers for a day.
 *
 * <ul>
 *   <li>SQL text comes only from the allow-listed {@link Metric}, {@link Dimension} and {@link Interval} constants;
 *       every value (site, environment, dates, timezone, limit, offset) is a {@code ?} parameter.</li>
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
            final Set<Metric> metrics, final RollupWindow.@Nullable Days rollup) {
        final RollupWindow.@Nullable Days days = overlap(range, rollup);
        if (days != null) {
            return combined(null, site, environment, range, metrics, days);
        }
        return new Query("SELECT " + columns(metrics, Metric::expression) + " FROM events WHERE " + FILTER + " "
                + settings, filter(site, environment, range));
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
            final Interval interval, final Set<Metric> metrics, final RollupWindow.@Nullable Days rollup) {
        if (!Metric.TIMESERIES.containsAll(metrics)) {
            throw new IllegalArgumentException("not a timeseries metric: " + metrics);
        }
        if (interval == Interval.HOUR && range.days() > Interval.MAX_HOURLY_DAYS) {
            throw new ValidationFailedException(new FieldError("#/query/interval", "out_of_range",
                    "interval=hour is allowed for ranges of at most " + Interval.MAX_HOURLY_DAYS + " days."));
        }
        final RollupWindow.@Nullable Days days = interval == Interval.DAY ? overlap(range, rollup) : null;
        if (days != null) {
            return combined(interval.start(), site, environment, range, metrics, days);
        }
        final List<Object> parameters = new ArrayList<>();
        parameters.add(range.timezone().getId());
        parameters.addAll(filter(site, environment, range));
        return new Query("SELECT " + interval.start() + " AS start, " + columns(metrics, Metric::expression)
                + " FROM events WHERE " + FILTER + " GROUP BY start ORDER BY start " + settings, parameters);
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
        parameters.addAll(filter(site, environment, range));
        parameters.addAll(List.of(days.from().toString(), days.through().toString()));
        return new Query("SELECT " + (start == null ? "" : "start, ")
                + columns(metrics, metric -> "sum(" + metric.apiName() + ")")
                + " FROM (SELECT " + key + columns(metrics, Metric::daily) + " FROM events_daily"
                + " WHERE site_id = ? AND environment = ? AND local_date BETWEEN ? AND ? GROUP BY local_date"
                + " UNION ALL SELECT " + key + columns(metrics, Metric::expression) + " FROM events WHERE " + FILTER
                + " AND (local_date < ? OR local_date > ?)" + (start == null ? "" : " GROUP BY start") + ")"
                + (start == null ? "" : " GROUP BY start ORDER BY start") + " " + settings, parameters);
    }

    /** The built days within the range, or {@code null} if there are none. */
    private static RollupWindow.@Nullable Days overlap(final StatsRange range,
            final RollupWindow.@Nullable Days rollup) {
        if (rollup == null) {
            return null;
        }
        final LocalDate from = range.from().isAfter(rollup.from()) ? range.from() : rollup.from();
        final LocalDate through = range.to().isBefore(rollup.through()) ? range.to() : rollup.through();
        return from.isAfter(through) ? null : new RollupWindow.Days(from, through);
    }

    /**
     * One page of a dimension's values over pageviews: {@code value} ({@code NULL} for none or unknown),
     * {@code visitors} and {@code pageviews}, by visitors, then pageviews, both descending, then by value.
     */
    Query breakdown(final ReadableSite site, final String environment, final StatsRange range,
            final Dimension dimension, final int limit, final long offset) {
        if (limit < 1 || limit > MAX_BREAKDOWN_ROWS || offset < 0) {
            throw new IllegalArgumentException("limit must be 1 to " + MAX_BREAKDOWN_ROWS + ", offset not negative");
        }
        final List<Object> parameters = filter(site, environment, range);
        parameters.add(limit);
        parameters.add(offset);
        return new Query("SELECT " + dimension.expression() + " AS value, " + Metric.VISITORS.expression()
                + " AS visitors, uniqExact(event_id) AS pageviews FROM events WHERE " + FILTER
                + " AND name = 'pageview' GROUP BY value ORDER BY visitors DESC, pageviews DESC, value ASC"
                + " LIMIT ? OFFSET ? " + settings, parameters);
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

    private static List<Object> filter(final ReadableSite site, final String environment, final StatsRange range) {
        Objects.requireNonNull(site, "site must not be null");
        Objects.requireNonNull(environment, "environment must not be null");
        Objects.requireNonNull(range, "range must not be null");
        return new ArrayList<>(List.of(site.siteId().toString(), environment, range.from().toString(),
                range.to().toString()));
    }
}
