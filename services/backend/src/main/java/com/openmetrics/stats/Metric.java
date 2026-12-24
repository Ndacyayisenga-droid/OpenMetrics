package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The metrics of docs/metrics.md (ARCHITECTURE.md section 6.4). An event metric has the one ClickHouse expression
 * that computes it over a group of events, whatever the group: the range, a day, an hour or a dimension value; and
 * the one that computes it over one day of the rollup {@code events_daily}. The visit metrics ({@link #SESSIONS}) are
 * computed from sessions instead ({@link StatsRepository.SessionTotals}). Its API name is the lower-case constant
 * name.
 */
enum Metric {

    /** Distinct {@code event_id}s named {@code pageview}. */
    PAGEVIEWS("uniqExactIf(event_id, name = 'pageview')", "sumIf(events, name = 'pageview')"),

    /**
     * The sum of daily unique visitors: the distinct (local date, visitor) pairs. Within one day or hour that is the
     * distinct visitors.
     */
    VISITORS("uniqExact(local_date, visitor_id)", "uniqExactMerge(visitors)"),

    /** Visitors divided by the number of local dates; computed from {@link #VISITORS}, so it has no expression. */
    AVERAGE_DAILY_VISITORS(null, null),

    /** Distinct {@code event_id}s with any other name. */
    CUSTOM_EVENTS("uniqExactIf(event_id, name != 'pageview')", "sumIf(events, name != 'pageview')"),

    /** The visits (sessions) that started. */
    VISITS(null, null),

    /** The share of visits whose only event is one pageview. */
    BOUNCE_RATE(null, null),

    /** The average duration of the visits with more than one event. */
    VISIT_DURATION(null, null),

    /** Pageviews in visits divided by visits. */
    VIEWS_PER_VISIT(null, null);

    /** What {@code stats/aggregate} accepts. */
    static final Set<Metric> AGGREGATE = EnumSet.allOf(Metric.class);

    /** What {@code stats/timeseries} accepts. */
    static final Set<Metric> TIMESERIES = EnumSet.of(PAGEVIEWS, VISITORS, CUSTOM_EVENTS, VISITS, BOUNCE_RATE);

    /** The visit metrics, computed from sessions rather than events. */
    static final Set<Metric> SESSIONS = EnumSet.of(VISITS, BOUNCE_RATE, VISIT_DURATION, VIEWS_PER_VISIT);

    /** The event metrics: all but the visit metrics. */
    static final Set<Metric> EVENTS = EnumSet.of(PAGEVIEWS, VISITORS, AVERAGE_DAILY_VISITORS, CUSTOM_EVENTS);

    private final @Nullable String expression;

    private final @Nullable String daily;

    Metric(final @Nullable String expression, final @Nullable String daily) {
        this.expression = expression;
        this.daily = daily;
    }

    /** The expression over {@code events}, or {@code null} for a metric computed from another or from sessions. */
    @Nullable String expression() {
        return expression;
    }

    /**
     * The expression over the rows of one day of {@code events_daily}, or {@code null} for a metric computed from
     * another. It gives the same number for that day as {@link #expression()}.
     */
    @Nullable String daily() {
        return daily;
    }

    /** The column name in queries and the API name. */
    String apiName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Reads the {@code metrics} query parameter.
     *
     * @param names comma-separated API names, or {@code null} for all allowed metrics
     * @param allowed the metrics the endpoint offers
     * @return the metrics, in declaration order
     * @throws ValidationFailedException if a name is unknown or not allowed, or the list is empty
     */
    static Set<Metric> parse(final @Nullable String names, final Set<Metric> allowed) {
        if (names == null) {
            return EnumSet.copyOf(allowed);
        }
        final Set<Metric> metrics = EnumSet.noneOf(Metric.class);
        for (final String name : names.split(",", -1)) {
            metrics.add(Arrays.stream(values()).filter(allowed::contains)
                    .filter(metric -> metric.apiName().equals(name)).findFirst()
                    .orElseThrow(() -> new ValidationFailedException(new FieldError("#/query/metrics",
                            FieldError.INVALID_FORMAT, "metrics takes a comma-separated list of "
                                    + String.join(", ", allowed.stream().map(Metric::apiName).toList()) + "."))));
        }
        return metrics;
    }
}
