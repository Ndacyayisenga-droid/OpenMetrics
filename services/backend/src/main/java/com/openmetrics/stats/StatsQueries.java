package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The query builder of the Stats API (docs/ARCHITECTURE.md section 5.5): turns metrics, dimensions and a range into
 * parameterized ClickHouse SQL over the raw {@code events}.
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
     */
    Query aggregate(final ReadableSite site, final String environment, final StatsRange range,
            final Set<Metric> metrics) {
        return new Query("SELECT " + columns(metrics) + " FROM events WHERE " + FILTER + " " + settings,
                filter(site, environment, range));
    }

    /**
     * A metric over time: one row per interval with events, oldest first, with its start in epoch seconds
     * ({@code start}) and a column per metric.
     *
     * @throws ValidationFailedException if {@code hour} is asked for a range of more than
     *     {@value Interval#MAX_HOURLY_DAYS} days
     */
    Query timeseries(final ReadableSite site, final String environment, final StatsRange range,
            final Interval interval, final Set<Metric> metrics) {
        if (!Metric.TIMESERIES.containsAll(metrics)) {
            throw new IllegalArgumentException("not a timeseries metric: " + metrics);
        }
        if (interval == Interval.HOUR && range.days() > Interval.MAX_HOURLY_DAYS) {
            throw new ValidationFailedException(new FieldError("#/query/interval", "out_of_range",
                    "interval=hour is allowed for ranges of at most " + Interval.MAX_HOURLY_DAYS + " days."));
        }
        final List<Object> parameters = new ArrayList<>();
        parameters.add(range.timezone().getId());
        parameters.addAll(filter(site, environment, range));
        return new Query("SELECT " + interval.start() + " AS start, " + columns(metrics) + " FROM events WHERE "
                + FILTER + " GROUP BY start ORDER BY start " + settings, parameters);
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

    private static String columns(final Set<Metric> metrics) {
        if (metrics.isEmpty()) {
            throw new IllegalArgumentException("metrics must not be empty");
        }
        return metrics.stream().map(metric -> metric == Metric.AVERAGE_DAILY_VISITORS ? Metric.VISITORS : metric)
                .distinct().map(metric -> metric.expression() + " AS " + metric.apiName())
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
