package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * The dimensions of {@code stats/breakdown} (contracts/openapi.yaml, {@code getStatsBreakdown}), each with the
 * ClickHouse expression of its value; {@code NULL} means none or unknown. Its API name is the lower-case constant
 * name.
 */
enum Dimension {

    /** The path, without query string. */
    PAGE("pathname"),

    /** The referrer's host; the pageview's own host counts as none. */
    REFERRER("nullIf(if(referrer_host = hostname, '', referrer_host), '')"),

    /** {@code utm_source}, else the referrer's host as for {@link #REFERRER}. */
    SOURCE("nullIf(if(utm_source != '', utm_source, if(referrer_host = hostname, '', referrer_host)), '')"),

    /** The channel classified at ingest: {@code paid}, {@code email}, {@code social}, {@code organic_search},
     * {@code referral} or {@code direct}. */
    CHANNEL("nullIf(channel, '')"),

    /** {@code utm_medium}. */
    MEDIUM("nullIf(utm_medium, '')"),

    /** {@code utm_campaign}. */
    CAMPAIGN("nullIf(utm_campaign, '')"),

    /** {@code utm_term}. */
    TERM("nullIf(utm_term, '')"),

    /** {@code utm_content}. */
    CONTENT("nullIf(utm_content, '')"),

    /** The ISO 3166-1 alpha-2 country code. */
    COUNTRY("nullIf(country_code, '')"),

    /** The region's English name and the country code, {@code Bavaria, DE}, so that regions of the same name differ. */
    REGION("if(region = '' OR country_code = '', NULL, concat(region, ', ', country_code))"),

    /** The city's English name, its region's and the country code, {@code Munich, Bavaria, DE}. */
    CITY("if(city = '' OR country_code = '', NULL, concat(city, ', ', if(region = '', '', concat(region, ', ')),"
            + " country_code))"),

    /** {@code desktop}, {@code mobile} or {@code tablet}. */
    DEVICE("nullIf(device_type, '')"),

    /** The browser's name. */
    BROWSER("nullIf(browser, '')"),

    /** The operating system's name. */
    OS("nullIf(os, '')");

    private final String expression;

    Dimension(final String expression) {
        this.expression = expression;
    }

    String expression() {
        return expression;
    }

    /** The API name, also the dimension's name in {@code breakdowns_daily}. */
    String apiName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Whether visits can be grouped by this dimension ({@code count=visits}): the acquisition dimensions, whose
     * expressions read only columns that {@code sessions} has too, with the values of a visit's first event.
     */
    boolean groupsVisits() {
        return switch (this) {
            case SOURCE, CHANNEL, MEDIUM, CAMPAIGN, TERM, CONTENT -> true;
            default -> false;
        };
    }

    /** The name of this dimension's rollup in {@link RollupWindow}: its days built into {@code breakdowns_daily}. */
    String rollup() {
        return RollupWindow.BREAKDOWNS_DAILY + ":" + apiName();
    }

    /**
     * Reads the {@code dimension} query parameter.
     *
     * @param name the API name
     * @return the dimension
     * @throws ValidationFailedException if the name is missing or unknown
     */
    static Dimension parse(final @Nullable String name) {
        if (name == null) {
            throw new ValidationFailedException(
                    new FieldError("#/query/dimension", "required", "dimension is required."));
        }
        return Arrays.stream(values()).filter(dimension -> dimension.name().toLowerCase(Locale.ROOT).equals(name))
                .findFirst().orElseThrow(() -> new ValidationFailedException(new FieldError("#/query/dimension",
                        FieldError.INVALID_FORMAT, "dimension is one of " + Arrays.stream(values())
                                .map(dimension -> dimension.name().toLowerCase(Locale.ROOT))
                                .collect(Collectors.joining(", ")) + ".")));
    }
}
