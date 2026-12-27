package com.openmetrics.stats;

import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The tabs of Reports that can be scheduled as emails (contracts/openapi.yaml, {@code StandardReport}), and what each
 * email shows: totals of some metrics with their change on the previous period, the top values of a dimension, or the
 * conversions of the site's goals.
 */
enum BuiltInReport {

    /** The key numbers of the site. */
    OVERVIEW("overview", "Overview", List.of(Metric.VISITORS, Metric.VISITS, Metric.PAGEVIEWS, Metric.BOUNCE_RATE,
            Metric.VISIT_DURATION), null, false),

    /** Visitors and where they came from. */
    ACQUISITION("acquisition", "Acquisition", List.of(Metric.VISITORS), Dimension.SOURCE, false),

    /** How visitors engaged, and the top pages. */
    ENGAGEMENT("engagement", "Engagement", List.of(Metric.VIEWS_PER_VISIT, Metric.VISIT_DURATION,
            Metric.BOUNCE_RATE), Dimension.PAGE, false),

    /** Where visitors were. */
    LOCATIONS("locations", "Locations", List.of(Metric.VISITORS), Dimension.COUNTRY, false),

    /** The conversions of the site's goals. */
    CONVERSIONS("conversions", "Conversions", List.of(Metric.VISITORS, Metric.VISITS), null, true);

    /** The most dimension values or goals an email lists. */
    static final int TOP = 10;

    private final String apiName;

    private final String title;

    private final List<Metric> totals;

    private final @Nullable Dimension dimension;

    private final boolean goals;

    BuiltInReport(final String apiName, final String title, final List<Metric> totals,
            final @Nullable Dimension dimension, final boolean goals) {
        this.apiName = apiName;
        this.title = title;
        this.totals = List.copyOf(totals);
        this.dimension = dimension;
        this.goals = goals;
    }

    /** The name in the API, which is also the tab in the web app. */
    String apiName() {
        return apiName;
    }

    /** The name in emails and in the Management API. */
    String title() {
        return title;
    }

    /** The metrics whose totals the email shows first. */
    List<Metric> totals() {
        return totals;
    }

    /** The dimension whose top values the email lists, or {@code null}. */
    @Nullable Dimension dimension() {
        return dimension;
    }

    /** Whether the email lists the conversions of the site's goals. */
    boolean goals() {
        return goals;
    }

    /**
     * Returns the report with an API name.
     *
     * @param name the API name, for example {@code overview}
     * @return the report
     * @throws IllegalArgumentException if no report has this name
     */
    static BuiltInReport parse(final String name) {
        Objects.requireNonNull(name, "name must not be null");
        for (final BuiltInReport report : values()) {
            if (report.apiName.equals(name)) {
                return report;
            }
        }
        throw new IllegalArgumentException("Unknown standard report: " + name);
    }
}
