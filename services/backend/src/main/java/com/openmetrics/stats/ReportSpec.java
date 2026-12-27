package com.openmetrics.stats;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * A custom report's definition (contracts/openapi.yaml, {@code ReportDefinition}), checked against the allow-lists
 * of its type by {@link ReportDefinitions}. It is run as the Stats API operation of its type, so its numbers are
 * that operation's.
 *
 * @param type what the report shows
 * @param dimension the dimension of a breakdown, otherwise {@code null}
 * @param interval the interval of a time series, otherwise {@code null}
 * @param metrics the metrics, in the order chosen
 * @param filters the Stats API {@code filter} values
 * @param preset the range rule
 * @param from the first date of a custom range, otherwise {@code null}
 * @param to the last date of a custom range, otherwise {@code null}
 * @param environment the environment
 * @param limit the rows of a breakdown, otherwise {@code null}
 * @param chart how the report is drawn
 */
record ReportSpec(Type type, @Nullable Dimension dimension, @Nullable Interval interval, List<Metric> metrics,
        List<String> filters, StatsRange.Preset preset, @Nullable LocalDate from, @Nullable LocalDate to,
        String environment, @Nullable Integer limit, Chart chart) {

    /** The rows of a breakdown report that names no limit. */
    static final int DEFAULT_LIMIT = 10;

    /** Checks the values and copies the lists. */
    ReportSpec {
        Objects.requireNonNull(type, "type must not be null");
        metrics = List.copyOf(metrics);
        filters = List.copyOf(filters);
        Objects.requireNonNull(preset, "preset must not be null");
        Objects.requireNonNull(environment, "environment must not be null");
        Objects.requireNonNull(chart, "chart must not be null");
        if ((dimension != null) != (type == Type.BREAKDOWN) || (limit != null) != (type == Type.BREAKDOWN)) {
            throw new IllegalArgumentException("dimension and limit are for breakdown reports only, and required");
        }
        if ((interval != null) != (type == Type.TIMESERIES)) {
            throw new IllegalArgumentException("interval is for timeseries reports only, and required");
        }
        if (metrics.isEmpty() || !type.metrics().containsAll(metrics)) {
            throw new IllegalArgumentException("metrics must be allowed for " + type);
        }
        if (!type.charts().contains(chart)) {
            throw new IllegalArgumentException("chart must be allowed for " + type);
        }
        if ((preset == StatsRange.Preset.CUSTOM) != (from != null && to != null)
                || preset != StatsRange.Preset.CUSTOM && (from != null || to != null)) {
            throw new IllegalArgumentException("from and to are for custom ranges only, and required");
        }
    }

    /** The metrics as a set, as the Stats API queries take them. */
    Set<Metric> metricSet() {
        return EnumSet.copyOf(metrics);
    }

    /** What a report shows, with the metrics and charts it allows. */
    enum Type {

        /** Metrics over the range, like {@code stats/aggregate}. */
        TOTALS(Metric.AGGREGATE, EnumSet.of(Chart.NUMBER, Chart.TABLE)),

        /** Metrics per day or hour, like {@code stats/timeseries}. */
        TIMESERIES(Metric.TIMESERIES, EnumSet.of(Chart.LINE, Chart.BAR, Chart.TABLE)),

        /** The top values of a dimension, like {@code stats/breakdown}, which counts visitors and pageviews. */
        BREAKDOWN(EnumSet.of(Metric.VISITORS, Metric.PAGEVIEWS), EnumSet.of(Chart.BAR, Chart.TABLE));

        private final Set<Metric> metrics;

        private final Set<Chart> charts;

        Type(final Set<Metric> metrics, final Set<Chart> charts) {
            this.metrics = metrics;
            this.charts = charts;
        }

        /** The metrics the type allows. */
        Set<Metric> metrics() {
            return EnumSet.copyOf(metrics);
        }

        /** The charts the type allows. */
        Set<Chart> charts() {
            return EnumSet.copyOf(charts);
        }

        /** The API name: the lower-case constant name. */
        String apiName() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** The type with this API name. */
        static Type of(final String apiName) {
            return valueOf(apiName.toUpperCase(Locale.ROOT));
        }
    }

    /** How a report is drawn. */
    enum Chart {
        NUMBER, LINE, BAR, TABLE;

        /** The API name: the lower-case constant name. */
        String apiName() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** The chart with this API name. */
        static Chart of(final String apiName) {
            return valueOf(apiName.toUpperCase(Locale.ROOT));
        }
    }
}
