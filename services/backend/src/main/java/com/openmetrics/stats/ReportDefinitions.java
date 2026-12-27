package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.api.model.AggregateMetric;
import com.openmetrics.api.model.RangePreset;
import com.openmetrics.api.model.ReportChart;
import com.openmetrics.api.model.ReportDefinition;
import com.openmetrics.api.model.ReportRange;
import com.openmetrics.api.model.ReportType;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Reads custom report definitions from the API ({@code ReportDefinition}) into {@link ReportSpec}s, checking every
 * member against the allow-lists of the report type, and writes them back with the defaults filled in.
 */
final class ReportDefinitions {

    /** The environment of a definition that names none; every site has it. */
    static final String DEFAULT_ENVIRONMENT = "production";

    /** The presets short enough for {@code interval: hour} whatever the day. */
    private static final Set<StatsRange.Preset> HOURLY_PRESETS = EnumSet.of(StatsRange.Preset.TODAY,
            StatsRange.Preset.YESTERDAY, StatsRange.Preset.LAST_7_DAYS);

    private static final String OUT_OF_RANGE = "out_of_range";

    private ReportDefinitions() {
    }

    /**
     * Checks a definition and reads it.
     *
     * @param definition the definition from a request
     * @param pointer the pointer of the definition in the body, for example {@code /definition}, or empty for the
     *     whole body
     * @param hasEnvironment whether the site has an environment other than {@code production}
     * @return the definition, with the defaults filled in
     * @throws ValidationFailedException listing every member the type does not allow
     */
    static ReportSpec read(final ReportDefinition definition, final String pointer,
            final Predicate<String> hasEnvironment) {
        final List<FieldError> errors = new ArrayList<>();
        final ReportSpec.Type type = ReportSpec.Type.of(definition.type().getValue());
        final String typeName = "A " + type.apiName() + " report";

        final @Nullable Dimension dimension = definition.dimension() == null ? null
                : Dimension.parse(definition.dimension().getValue());
        if (type == ReportSpec.Type.BREAKDOWN && dimension == null) {
            errors.add(new FieldError(pointer + "/dimension", "required", "A breakdown report needs a dimension."));
        } else if (type != ReportSpec.Type.BREAKDOWN && dimension != null) {
            errors.add(new FieldError(pointer + "/dimension", OUT_OF_RANGE,
                    "Only breakdown reports have a dimension."));
        }

        @Nullable Interval interval = definition.interval() == null ? null
                : Interval.parse(definition.interval().getValue());
        if (type == ReportSpec.Type.TIMESERIES && interval == null) {
            interval = Interval.DAY;
        } else if (type != ReportSpec.Type.TIMESERIES && interval != null) {
            errors.add(new FieldError(pointer + "/interval", OUT_OF_RANGE,
                    "Only timeseries reports have an interval."));
            interval = null;
        }

        @Nullable Integer limit = definition.limit();
        if (type == ReportSpec.Type.BREAKDOWN && limit == null) {
            limit = ReportSpec.DEFAULT_LIMIT;
        } else if (type != ReportSpec.Type.BREAKDOWN && limit != null) {
            errors.add(new FieldError(pointer + "/limit", OUT_OF_RANGE, "Only breakdown reports have a limit."));
            limit = null;
        }

        final List<Metric> metrics = new ArrayList<>();
        int index = 0;
        for (final AggregateMetric metric : definition.metrics()) {
            final Metric parsed = Metric.valueOf(metric.getValue().toUpperCase(Locale.ROOT));
            if (type.metrics().contains(parsed)) {
                metrics.add(parsed);
            } else {
                errors.add(new FieldError(pointer + "/metrics/" + index, OUT_OF_RANGE, typeName + " shows "
                        + type.metrics().stream().map(Metric::apiName).collect(Collectors.joining(", ")) + "."));
            }
            index++;
        }

        final List<String> filters = definition.filters() == null ? List.of() : definition.filters();
        try {
            Filters.parse(filters, pointer + "/filters");
        } catch (final ValidationFailedException exception) {
            errors.addAll(exception.errors());
        }

        final ReportSpec.Chart chart = ReportSpec.Chart.of(definition.chart().getValue());
        if (!type.charts().contains(chart)) {
            errors.add(new FieldError(pointer + "/chart", OUT_OF_RANGE, typeName + " is drawn as "
                    + type.charts().stream().map(ReportSpec.Chart::apiName).collect(Collectors.joining(", ")) + "."));
        }

        final ReportRange range = definition.range();
        final StatsRange.Preset preset = preset(range.preset());
        final @Nullable LocalDate from = range.from();
        final @Nullable LocalDate to = range.to();
        if (preset == StatsRange.Preset.CUSTOM) {
            if (from == null) {
                errors.add(new FieldError(pointer + "/range/from", "required", "A custom range needs from."));
            }
            if (to == null) {
                errors.add(new FieldError(pointer + "/range/to", "required", "A custom range needs to."));
            }
            if (from != null && to != null && from.isAfter(to)) {
                errors.add(new FieldError(pointer + "/range/to", OUT_OF_RANGE, "to is not before from."));
            }
        } else {
            if (from != null) {
                errors.add(new FieldError(pointer + "/range/from", OUT_OF_RANGE,
                        "from is allowed only with the custom preset."));
            }
            if (to != null) {
                errors.add(new FieldError(pointer + "/range/to", OUT_OF_RANGE,
                        "to is allowed only with the custom preset."));
            }
        }
        if (interval == Interval.HOUR && !hourly(preset, from, to)) {
            errors.add(new FieldError(pointer + "/interval", OUT_OF_RANGE, "interval hour needs a range of at most "
                    + Interval.MAX_HOURLY_DAYS + " days: today, yesterday, 7d or a custom range that short."));
        }

        final String environment = definition.environment() == null ? DEFAULT_ENVIRONMENT : definition.environment();
        if (!DEFAULT_ENVIRONMENT.equals(environment) && !hasEnvironment.test(environment)) {
            errors.add(new FieldError(pointer + "/environment", OUT_OF_RANGE,
                    "The site has no environment with this name."));
        }

        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors.toArray(FieldError[]::new));
        }
        return new ReportSpec(type, dimension, interval, metrics, filters, preset, from, to, environment, limit,
                chart);
    }

    /**
     * Resolves a definition's range on today's date in the site's timezone, within the site's retention period.
     *
     * @param spec the definition
     * @param site the site
     * @param clock the current time
     * @param pointer the pointer of the definition, for the errors
     * @return the range
     * @throws ValidationFailedException if a custom range does not lie in the retention period
     */
    static StatsRange range(final ReportSpec spec, final ReadableSite site, final Clock clock, final String pointer) {
        try {
            return StatsRange.resolve(spec.preset().apiName(), spec.from() == null ? null : spec.from().toString(),
                    spec.to() == null ? null : spec.to().toString(), ZoneId.of(site.timezone()),
                    Period.ofMonths(site.retentionMonths()), clock);
        } catch (final ValidationFailedException exception) {
            throw new ValidationFailedException(exception.errors().stream()
                    .map(error -> new FieldError(pointer + "/range/" + switch (error.pointer()) {
                        case "#/query/from" -> "from";
                        case "#/query/to" -> "to";
                        default -> "preset";
                    }, error.code(), error.detail()))
                    .toArray(FieldError[]::new));
        }
    }

    /**
     * Writes a definition as the API shows it, with the defaults filled in.
     *
     * @param spec the definition
     * @return the API's definition
     */
    static ReportDefinition write(final ReportSpec spec) {
        return new ReportDefinition(ReportType.fromValue(spec.type().apiName()),
                spec.dimension() == null ? null
                        : com.openmetrics.api.model.Dimension.fromValue(spec.dimension().apiName()),
                spec.interval() == null ? null
                        : ReportDefinition.IntervalEnum.fromValue(spec.interval().name().toLowerCase(Locale.ROOT)),
                spec.metrics().stream().map(metric -> AggregateMetric.fromValue(metric.apiName()))
                        .collect(Collectors.toCollection(LinkedHashSet::new)),
                spec.filters(), new ReportRange(RangePreset.fromValue(spec.preset().apiName()), spec.from(), spec.to()),
                spec.environment(), spec.limit(), ReportChart.fromValue(spec.chart().apiName()));
    }

    private static StatsRange.Preset preset(final RangePreset preset) {
        for (final StatsRange.Preset candidate : StatsRange.Preset.values()) {
            if (candidate.apiName().equals(preset.getValue())) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("Unknown preset " + preset);
    }

    private static boolean hourly(final StatsRange.Preset preset, final @Nullable LocalDate from,
            final @Nullable LocalDate to) {
        if (preset == StatsRange.Preset.CUSTOM) {
            return from == null || to == null || ChronoUnit.DAYS.between(from, to) + 1 <= Interval.MAX_HOURLY_DAYS;
        }
        return HOURLY_PRESETS.contains(preset);
    }
}
