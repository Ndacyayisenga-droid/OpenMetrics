package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.SchedulePeriods;
import com.openmetrics.mail.Language;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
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
     * Returns a report's numbers for a period, in English.
     *
     * @param site the site
     * @param report the standard or custom report
     * @param frequency the schedule's frequency, which also sets the previous period
     * @param period the period
     * @return the lines of the summary, joined by line breaks
     */
    String summary(final ReadableSite site, final ReportScheduleRepository.ScheduledReport report,
            final String frequency, final SchedulePeriods.Period period) {
        return summary(site, report, frequency, period, Language.EN);
    }

    /**
     * Returns a report's numbers for a period.
     *
     * @param site the site
     * @param report the standard or custom report
     * @param frequency the schedule's frequency, which also sets the previous period
     * @param period the period
     * @param language the language of the labels and numbers
     * @return the lines of the summary, joined by line breaks
     */
    String summary(final ReadableSite site, final ReportScheduleRepository.ScheduledReport report,
            final String frequency, final SchedulePeriods.Period period, final Language language) {
        final ZoneId zone = ZoneId.of(site.timezone());
        final StatsRange range = new StatsRange(StatsRange.Preset.CUSTOM, period.from(), period.to(), zone);
        final SchedulePeriods.Period before = SchedulePeriods.containing(frequency, period.from().minusDays(1));
        final StatsRange previous = new StatsRange(StatsRange.Preset.CUSTOM, before.from(), before.to(), zone);
        final String compared = compared(frequency, language);
        final List<String> lines = new ArrayList<>();
        if (report.standard() != null) {
            final BuiltInReport builtIn = BuiltInReport.parse(report.standard());
            lines.addAll(totals(site, PRODUCTION, range, previous, builtIn.totals(), Filters.NONE, compared, language));
            final @Nullable Dimension dimension = builtIn.dimension();
            if (dimension != null) {
                lines.add("");
                lines.addAll(top(site, PRODUCTION, range, dimension, BuiltInReport.TOP,
                        List.of(Metric.VISITORS, Metric.PAGEVIEWS), Filters.NONE, language));
            }
            if (builtIn.goals()) {
                lines.add("");
                lines.addAll(conversions(site, range, language));
            }
            return String.join("\n", lines);
        }
        final ReportSpec spec = reports.find(site.siteId(), Objects.requireNonNull(report.reportId()))
                .orElseThrow(() -> new IllegalStateException("The scheduled report no longer exists")).spec();
        final String environment = spec.environment();
        if (!PRODUCTION.equals(environment) && !schedules.hasEnvironment(site.siteId(), environment)) {
            return language.text("The report's environment \"" + environment + "\" no longer exists, so it has no "
                    + "numbers.", "Die Umgebung „" + environment + "“ des Berichts gibt es nicht mehr, daher "
                    + "hat er keine Zahlen.");
        }
        final Filters filters = Filters.parse(spec.filters());
        if (spec.type() == ReportSpec.Type.BREAKDOWN) {
            lines.addAll(top(site, environment, range, Objects.requireNonNull(spec.dimension()),
                    Math.min(Objects.requireNonNull(spec.limit()), BuiltInReport.TOP), spec.metrics(), filters,
                    language));
        } else {
            lines.addAll(totals(site, environment, range, previous, spec.metrics(), filters, compared, language));
        }
        if (!filters.equals(Filters.NONE)) {
            lines.add("");
            lines.add(language.text("Filtered by ", "Gefiltert nach ") + String.join(", ", spec.filters()) + ".");
        }
        return String.join("\n", lines);
    }

    private List<String> totals(final ReadableSite site, final String environment, final StatsRange range,
            final StatsRange previous, final List<Metric> metrics, final Filters filters, final String compared,
            final Language language) {
        final EnumSet<Metric> asked = EnumSet.copyOf(metrics);
        final Map<Metric, @Nullable Number> now = stats.aggregate(site, environment, range, asked, filters);
        final Map<Metric, @Nullable Number> before = stats.aggregate(site, environment, previous, asked, filters);
        return metrics.stream().map(metric -> {
            final String change = change(metric, now.get(metric), before.get(metric), language);
            return label(metric, language) + ": " + format(metric, now.get(metric), language)
                    + (change.isEmpty() ? "" : " (" + change + language.text(" on ", " gegenüber ") + compared + ")");
        }).toList();
    }

    private List<String> top(final ReadableSite site, final String environment, final StatsRange range,
            final Dimension dimension, final int limit, final List<Metric> metrics, final Filters filters,
            final Language language) {
        final List<StatsRepository.Row> rows = stats.breakdown(site, environment, range, dimension, limit, 0, filters)
                .rows();
        final List<String> lines = new ArrayList<>();
        lines.add(language.text("Top " + plural(dimension) + ":", "Top-" + plural(dimension, language) + ":"));
        if (rows.isEmpty()) {
            lines.add(language.text("No data in this period.", "Keine Daten in diesem Zeitraum."));
            return lines;
        }
        for (int i = 0; i < rows.size(); i++) {
            final StatsRepository.Row row = rows.get(i);
            final List<String> values = new ArrayList<>();
            if (metrics.contains(Metric.VISITORS)) {
                values.add(count(row.visitors(), language) + language.text(row.visitors() == 1 ? " visitor"
                        : " visitors", " Besucher"));
            }
            if (metrics.contains(Metric.PAGEVIEWS)) {
                values.add(count(row.pageviews(), language) + (row.pageviews() == 1
                        ? language.text(" pageview", " Seitenaufruf") : language.text(" pageviews", " Seitenaufrufe")));
            }
            lines.add((i + 1) + ". " + (row.value() == null ? language.text(NONE, "(keine)") : row.value()) + ": "
                    + String.join(", ", values));
        }
        return lines;
    }

    private List<String> conversions(final ReadableSite site, final StatsRange range, final Language language) {
        final List<GoalRepository.StoredGoal> stored = goals.list(site.siteId());
        final List<String> lines = new ArrayList<>();
        lines.add(language.text("Goals:", "Ziele:"));
        if (stored.isEmpty()) {
            lines.add(language.text("The site has no goals yet.", "Die Website hat noch keine Ziele."));
            return lines;
        }
        for (final GoalRepository.StoredGoal goal : stored.stream().limit(BuiltInReport.TOP).toList()) {
            final boolean visits = goal.definition().countBy() == GoalRepository.CountBy.VISITS;
            final Metric metric = visits ? Metric.VISITS : Metric.VISITORS;
            final long converted = number(stats.aggregate(site, PRODUCTION, range, EnumSet.of(metric),
                    Filters.NONE.withGoal(goal.definition().condition())).get(metric));
            final long total = number(stats.aggregate(site, PRODUCTION, range, EnumSet.of(metric), Filters.NONE)
                    .get(metric));
            lines.add(goal.definition().name() + ": " + count(converted, language) + language.text(" of ", " von ")
                    + count(total, language)
                    + (visits ? language.text(" visits", " Besuchen") : language.text(" visitors", " Besuchern"))
                    + (total == 0 ? "" : " (" + percent(BigDecimal.valueOf(converted)
                            .divide(BigDecimal.valueOf(total), 3, RoundingMode.HALF_UP), language) + ")"));
        }
        return lines;
    }

    /** A metric's name in English emails. */
    static String label(final Metric metric) {
        return label(metric, Language.EN);
    }

    /** A metric's name in emails, as the web app names it. */
    static String label(final Metric metric, final Language language) {
        return switch (metric) {
            case PAGEVIEWS -> language.text("Pageviews", "Seitenaufrufe");
            case VISITORS -> language.text("Visitors", "Besucher");
            case AVERAGE_DAILY_VISITORS -> language.text("Average daily visitors", "Durchschnittliche Besucher pro Tag");
            case CUSTOM_EVENTS -> language.text("Custom events", "Benutzerdefinierte Ereignisse");
            case VISITS -> language.text("Visits", "Besuche");
            case BOUNCE_RATE -> language.text("Bounce rate", "Absprungrate");
            case VISIT_DURATION -> language.text("Visit duration", "Besuchsdauer");
            case VIEWS_PER_VISIT -> language.text("Views per visit", "Seiten pro Besuch");
        };
    }

    /** A metric's value in English emails. */
    static String format(final Metric metric, final @Nullable Number value) {
        return format(metric, value, Language.EN);
    }

    /**
     * A metric's value in emails: counts with thousands separators, the bounce rate as a percentage, the visit
     * duration in minutes and seconds, and a dash where there is no value.
     */
    static String format(final Metric metric, final @Nullable Number value, final Language language) {
        if (value == null) {
            return "-";
        }
        return switch (metric) {
            case BOUNCE_RATE -> percent(new BigDecimal(value.toString()), language);
            case VISIT_DURATION -> duration(value.longValue(), language);
            case VIEWS_PER_VISIT, AVERAGE_DAILY_VISITORS ->
                    decimal(new BigDecimal(value.toString()).setScale(1, RoundingMode.HALF_UP), language);
            default -> count(value.longValue(), language);
        };
    }

    /** A value's change on the previous period, in English. */
    static String change(final Metric metric, final @Nullable Number now, final @Nullable Number before) {
        return change(metric, now, before, Language.EN);
    }

    /**
     * A value's change on the previous period: in percent, for the bounce rate in percentage points; empty where the
     * previous period has no value or a count of zero.
     */
    static String change(final Metric metric, final @Nullable Number now, final @Nullable Number before,
            final Language language) {
        if (now == null || before == null) {
            return "";
        }
        final BigDecimal current = new BigDecimal(now.toString());
        final BigDecimal previous = new BigDecimal(before.toString());
        if (metric == Metric.BOUNCE_RATE) {
            final BigDecimal points = current.subtract(previous).movePointRight(2).setScale(1, RoundingMode.HALF_UP);
            return signed(decimal(points, language), points.signum())
                    + language.text(" points", " Prozentpunkte");
        }
        if (previous.signum() == 0) {
            return "";
        }
        final BigDecimal percent = current.subtract(previous).movePointRight(2)
                .divide(previous, 0, RoundingMode.HALF_UP);
        return signed(percent.toPlainString(), percent.signum()) + language.text("%", " %");
    }

    private static String signed(final String number, final int signum) {
        return signum > 0 ? "+" + number : signum < 0 ? number : "±" + number;
    }

    static String percent(final BigDecimal fraction) {
        return percent(fraction, Language.EN);
    }

    static String percent(final BigDecimal fraction, final Language language) {
        return decimal(fraction.movePointRight(2).setScale(1, RoundingMode.HALF_UP), language)
                + language.text("%", " %");
    }

    /** A decimal as written in the language: {@code 12.5} or {@code 12,5}. */
    private static String decimal(final BigDecimal value, final Language language) {
        final String plain = value.toPlainString();
        return language == Language.DE ? plain.replace('.', ',') : plain;
    }

    static String duration(final long seconds) {
        return duration(seconds, Language.EN);
    }

    static String duration(final long seconds, final Language language) {
        if (language == Language.DE) {
            return seconds < 60 ? seconds + " s" : seconds / 60 + " min " + seconds % 60 + " s";
        }
        return seconds < 60 ? seconds + "s" : seconds / 60 + "m " + seconds % 60 + "s";
    }

    static String count(final long value) {
        return count(value, Language.EN);
    }

    static String count(final long value, final Language language) {
        return language.integer(value);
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

    /** The period before, as a change is compared with it: {@code the previous week}, {@code der Vorwoche}. */
    static String compared(final String frequency, final Language language) {
        if (language == Language.EN) {
            return "the previous " + unit(frequency);
        }
        return switch (frequency) {
            case "daily" -> "dem Vortag";
            case "weekly" -> "der Vorwoche";
            case "monthly" -> "dem Vormonat";
            default -> throw new IllegalArgumentException("Unknown frequency: " + frequency);
        };
    }

    /** How often a schedule sends, as emails say it: {@code every week}, {@code wöchentlich}. */
    static String every(final String frequency, final Language language) {
        if (language == Language.EN) {
            return "every " + unit(frequency);
        }
        return switch (frequency) {
            case "daily" -> "täglich";
            case "weekly" -> "wöchentlich";
            case "monthly" -> "monatlich";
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

    private static String plural(final Dimension dimension, final Language language) {
        if (language == Language.EN) {
            return plural(dimension);
        }
        return switch (dimension) {
            case PAGE -> "Seiten";
            case REFERRER -> "Verweisquellen";
            case SOURCE -> "Quellen";
            case CHANNEL -> "Kanäle";
            case MEDIUM -> "Medien";
            case CAMPAIGN -> "Kampagnen";
            case TERM -> "Suchbegriffe";
            case CONTENT -> "Inhalte";
            case COUNTRY -> "Länder";
            case REGION -> "Regionen";
            case CITY -> "Städte";
            case DEVICE -> "Geräte";
            case BROWSER -> "Browser";
            case OS -> "Betriebssysteme";
        };
    }

    private static long number(final @Nullable Number value) {
        return value == null ? 0 : value.longValue();
    }
}
