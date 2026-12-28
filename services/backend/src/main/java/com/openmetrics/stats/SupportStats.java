package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * The analytics staff see with a customer's consent (feature C9): a site's production totals for a range and the top
 * 10 rows of its main breakdowns, read through the same queries and cache as the Stats API. Nothing else of the site
 * is read. The caller checks the consent (support module) and records the view.
 */
@Service
@OnlyInRoles(Role.APP)
public class SupportStats {

    /** The ranges staff can choose. */
    public static final Set<String> RANGES = Set.of("today", "7d", "30d", "90d");

    /** The breakdowns of an overview, in order. */
    static final List<Dimension> DIMENSIONS = List.of(Dimension.CHANNEL, Dimension.SOURCE, Dimension.PAGE,
            Dimension.COUNTRY, Dimension.DEVICE);

    private final StatsController stats;

    SupportStats(final StatsController stats) {
        this.stats = Objects.requireNonNull(stats, "stats must not be null");
    }

    /**
     * Reads a site's overview.
     *
     * @param site the site
     * @param range one of {@link #RANGES}
     * @return the numbers
     * @throws IllegalArgumentException if the range is not one of {@link #RANGES}
     */
    public Overview overview(final ReadableSite site, final String range) {
        Objects.requireNonNull(site, "site must not be null");
        if (!RANGES.contains(Objects.requireNonNull(range, "range must not be null"))) {
            throw new IllegalArgumentException("range must be one of " + RANGES);
        }
        return stats.support(site, range);
    }

    /**
     * A site's numbers for a range.
     *
     * @param from the first day, in the site's timezone
     * @param to the last day
     * @param visitors unique visitors
     * @param visits visits
     * @param pageviews pageviews
     * @param bounceRate percent of visits with one pageview, or null without visits
     * @param visitDuration average seconds per visit, or null without visits
     * @param breakdowns the top rows of each breakdown, in the order of {@code DIMENSIONS}
     */
    public record Overview(LocalDate from, LocalDate to, long visitors, long visits, long pageviews,
            @Nullable BigDecimal bounceRate, @Nullable Integer visitDuration, List<Breakdown> breakdowns) {

        /** Checks that no required value is null and copies the breakdowns. */
        public Overview {
            Objects.requireNonNull(from, "from must not be null");
            Objects.requireNonNull(to, "to must not be null");
            breakdowns = List.copyOf(Objects.requireNonNull(breakdowns, "breakdowns must not be null"));
        }
    }

    /**
     * The top rows of one breakdown.
     *
     * @param dimension the dimension's API name, for example {@code page}
     * @param rows the rows, most visitors first
     */
    public record Breakdown(String dimension, List<Row> rows) {

        /** Checks that no value is null and copies the rows. */
        public Breakdown {
            Objects.requireNonNull(dimension, "dimension must not be null");
            rows = List.copyOf(Objects.requireNonNull(rows, "rows must not be null"));
        }
    }

    /**
     * One row of a breakdown.
     *
     * @param value the dimension's value; empty for none
     * @param visitors unique visitors
     * @param pageviews pageviews
     */
    public record Row(String value, long visitors, long pageviews) {

        /** Checks that the value is not null. */
        public Row {
            Objects.requireNonNull(value, "value must not be null");
        }
    }
}
