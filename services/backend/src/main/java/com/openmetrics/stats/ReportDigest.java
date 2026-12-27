package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.SchedulePeriods;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The numbers of a scheduled email report (feature A18) for one period, as plain text: the totals of the report's
 * metrics with their change on the previous period, the top values of its dimension, or its goals' conversions. The
 * numbers come from the same repository queries as the Stats API, for the period's dates in the site's timezone.
 */
@Component
@OnlyInRoles(Role.WORKER)
class ReportDigest {

    /** The environment of the standard reports, as on the Reports page by default. */
    static final String PRODUCTION = "production";

    private static final String NONE = "(none)";

    private final StatsRepository stats;

    private final GoalRepository goals;

    private final ReportRepository reports;

    private final ReportScheduleRepository schedules;

    ReportDigest(final StatsRepository stats, final GoalRepository goals, final ReportRepository reports,
            final ReportScheduleRepository schedules) {
        this.stats = Objects.requireNonNull(stats, "stats must not be null");
        this.goals = Objects.requireNonNull(goals, "goals must not be null");
        this.reports = Objects.requireNonNull(reports, "reports must not be null");
        this.schedules = Objects.requireNonNull(schedules, "schedules must not be null");
    }

    /**
     * Returns a report's numbers for a period.
     *
     * @param site the site
     * @param report the standard or custom report
     * @param frequency the schedule's frequency, which also sets the previous period
     * @param period the period
     * @return the lines of the summary, joined by line breaks
     */
    String summary(final ReadableSite site, final ReportScheduleRepository.ScheduledReport report,
            final String frequency, final SchedulePeriods.Period period) {
        final ZoneId zone = ZoneId.of(site.timezone());
        final StatsRange range = new StatsRange(StatsRange.Preset.CUSTOM, period.from(), period.to(), zone);
        final SchedulePeriods.Period before = SchedulePeriods.containing(frequency, period.from().minusDays(1));
        final StatsRange previous = new StatsRange(StatsRange.Preset.CUSTOM, before.from(), before.to(), zone);
        final String compared = "the previous " + unit(frequency);
        final List<String> lines = new ArrayList<>();
        if (report.standard() != null) {
            final BuiltInReport builtIn = BuiltInReport.parse(report.standard());
            lines.addAll(totals(site, PRODUCTION, range, previous, builtIn.totals(), Filters.NONE, compared));
            final @Nullable Dimension dimension = builtIn.dimension();
            if (dimension != null) {
                lines.add("");
                lines.addAll(top(site, PRODUCTION, range, dimension, BuiltInReport.TOP,
                        List.of(Metric.VISITORS, Metric.PAGEVIEWS), Filters.NONE));
            }
            if (builtIn.goals()) {
                lines.add("");
                lines.addAll(conversions(site, range));
            }
            return String.join("\n", lines);
        }
        final ReportSpec spec = reports.find(site.siteId(), Objects.requireNonNull(report.reportId()))
                .orElseThrow(() -> new IllegalStateException("The scheduled report no longer exists")).spec();
        final String environment = spec.environment();
        if (!PRODUCTION.equals(environment) && !schedules.hasEnvironment(site.siteId(), environment)) {
            return "The report's environment \"" + environment + "\" no longer exists, so it has no numbers.";
        }
        final Filters filters = Filters.parse(spec.filters());
        if (spec.type() == ReportSpec.Type.BREAKDOWN) {
            lines.addAll(top(site, environment, range, Objects.requireNonNull(spec.dimension()),
                    Math.min(Objects.requireNonNull(spec.limit()), BuiltInReport.TOP), spec.metrics(), filters));
        } else {
            lines.addAll(totals(site, environment, range, previous, spec.metrics(), filters, compared));
        }
        if (!filters.equals(Filters.NONE)) {
            lines.add("");
            lines.add("Filtered by " + String.join(", ", spec.filters()) + ".");
        }
        return String.join("\n", lines);
    }

    private List<String> totals(final ReadableSite site, final String environment, final StatsRange range,
            final StatsRange previous, final List<Metric> metrics, final Filters filters, final String compared) {
        final EnumSet<Metric> asked = EnumSet.copyOf(metrics);
        final Map<Metric, @Nullable Number> now = stats.aggregate(site, environment, range, asked, filters);
        final Map<Metric, @Nullable Number> before = stats.aggregate(site, environment, previous, asked, filters);
        return metrics.stream().map(metric -> {
            final String change = change(metric, now.get(metric), before.get(metric));
            return label(metric) + ": " + format(metric, now.get(metric))
                    + (change.isEmpty() ? "" : " (" + change + " on " + compared + ")");
        }).toList();
    }

    private List<String> top(final ReadableSite site, final String environment, final StatsRange range,
            final Dimension dimension, final int limit, final List<Metric> metrics, final Filters filters) {
        final List<StatsRepository.Row> rows = stats.breakdown(site, environment, range, dimension, limit, 0, filters)
                .rows();
        final List<String> lines = new ArrayList<>();
        lines.add("Top " + plural(dimension) + ":");
        if (rows.isEmpty()) {
            lines.add("No data in this period.");
            return lines;
        }
        for (int i = 0; i < rows.size(); i++) {
            final StatsRepository.Row row = rows.get(i);
            final List<String> values = new ArrayList<>();
            if (metrics.contains(Metric.VISITORS)) {
                values.add(count(row.visitors()) + (row.visitors() == 1 ? " visitor" : " visitors"));
            }
            if (metrics.contains(Metric.PAGEVIEWS)) {
                values.add(count(row.pageviews()) + (row.pageviews() == 1 ? " pageview" : " pageviews"));
            }
            lines.add((i + 1) + ". " + (row.value() == null ? NONE : row.value()) + ": " + String.join(", ", values));
        }
        return lines;
    }

    private List<String> conversions(final ReadableSite site, final StatsRange range) {
        final List<GoalRepository.StoredGoal> stored = goals.list(site.siteId());
        final List<String> lines = new ArrayList<>();
        lines.add("Goals:");
        if (stored.isEmpty()) {
            lines.add("The site has no goals yet.");
            return lines;
        }
        for (final GoalRepository.StoredGoal goal : stored.stream().limit(BuiltInReport.TOP).toList()) {
            final boolean visits = goal.definition().countBy() == GoalRepository.CountBy.VISITS;
            final Metric metric = visits ? Metric.VISITS : Metric.VISITORS;
            final long converted = number(stats.aggregate(site, PRODUCTION, range, EnumSet.of(metric),
                    Filters.NONE.withGoal(goal.definition().condition())).get(metric));
            final long total = number(stats.aggregate(site, PRODUCTION, range, EnumSet.of(metric), Filters.NONE)
                    .get(metric));
            lines.add(goal.definition().name() + ": " + count(converted) + " of " + count(total)
                    + (visits ? " visits" : " visitors")
                    + (total == 0 ? "" : " (" + percent(BigDecimal.valueOf(converted)
                            .divide(BigDecimal.valueOf(total), 3, RoundingMode.HALF_UP)) + ")"));
        }
        return lines;
    }

    /** A metric's name in emails. */
    static String label(final Metric metric) {
        return switch (metric) {
            case PAGEVIEWS -> "Pageviews";
            case VISITORS -> "Visitors";
            case AVERAGE_DAILY_VISITORS -> "Average daily visitors";
            case CUSTOM_EVENTS -> "Custom events";
            case VISITS -> "Visits";
            case BOUNCE_RATE -> "Bounce rate";
            case VISIT_DURATION -> "Visit duration";
            case VIEWS_PER_VISIT -> "Views per visit";
        };
    }

    /**
     * A metric's value in emails: counts with thousands separators, the bounce rate as a percentage, the visit
     * duration in minutes and seconds, and a dash where there is no value.
     */
    static String format(final Metric metric, final @Nullable Number value) {
        if (value == null) {
            return "-";
        }
        return switch (metric) {
            case BOUNCE_RATE -> percent(new BigDecimal(value.toString()));
            case VISIT_DURATION -> duration(value.longValue());
            case VIEWS_PER_VISIT, AVERAGE_DAILY_VISITORS ->
                    new BigDecimal(value.toString()).setScale(1, RoundingMode.HALF_UP).toPlainString();
            default -> count(value.longValue());
        };
    }

    /**
     * A value's change on the previous period: in percent, for the bounce rate in percentage points; empty where the
     * previous period has no value or a count of zero.
     */
    static String change(final Metric metric, final @Nullable Number now, final @Nullable Number before) {
        if (now == null || before == null) {
            return "";
        }
        final BigDecimal current = new BigDecimal(now.toString());
        final BigDecimal previous = new BigDecimal(before.toString());
        if (metric == Metric.BOUNCE_RATE) {
            final BigDecimal points = current.subtract(previous).movePointRight(2).setScale(1, RoundingMode.HALF_UP);
            return signed(points.toPlainString(), points.signum()) + " points";
        }
        if (previous.signum() == 0) {
            return "";
        }
        final BigDecimal percent = current.subtract(previous).movePointRight(2)
                .divide(previous, 0, RoundingMode.HALF_UP);
        return signed(percent.toPlainString(), percent.signum()) + "%";
    }

    private static String signed(final String number, final int signum) {
        return signum > 0 ? "+" + number : signum < 0 ? number : "±" + number;
    }

    static String percent(final BigDecimal fraction) {
        return fraction.movePointRight(2).setScale(1, RoundingMode.HALF_UP).toPlainString() + "%";
    }

    static String duration(final long seconds) {
        return seconds < 60 ? seconds + "s" : seconds / 60 + "m " + seconds % 60 + "s";
    }

    static String count(final long value) {
        return NumberFormat.getIntegerInstance(Locale.ENGLISH).format(value);
    }

    /** The length of a frequency's period. */
    static String unit(final String frequency) {
        return switch (frequency) {
            case "daily" -> "day";
            case "weekly" -> "week";
            case "monthly" -> "month";
            default -> throw new IllegalArgumentException("Unknown frequency: " + frequency);
        };
    }

    private static String plural(final Dimension dimension) {
        return switch (dimension) {
            case COUNTRY -> "countries";
            case CITY -> "cities";
            case OS -> "operating systems";
            case DEVICE -> "devices";
            default -> dimension.apiName().replace('_', ' ') + "s";
        };
    }

    private static long number(final @Nullable Number value) {
        return value == null ? 0 : value.longValue();
    }
}
