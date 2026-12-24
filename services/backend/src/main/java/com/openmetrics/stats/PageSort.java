package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * The columns {@code stats/pages} (contracts/openapi.yaml, {@code getStatsPages}) can sort by. Its API name is the
 * lower-case constant name, also the column's name in {@link StatsQueries#pages}.
 */
enum PageSort {

    /** Visits that started on the page. */
    ENTRIES,

    /** Visits that ended on the page. */
    EXITS,

    /** Pageviews of the page in the visits. */
    PAGEVIEWS;

    String column() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Reads the {@code sort} query parameter.
     *
     * @param name the API name, or {@code null} for the default, {@link #ENTRIES}
     * @return the column
     * @throws ValidationFailedException if the name is unknown
     */
    static PageSort parse(final @Nullable String name) {
        if (name == null) {
            return ENTRIES;
        }
        return Arrays.stream(values()).filter(sort -> sort.column().equals(name)).findFirst()
                .orElseThrow(() -> new ValidationFailedException(new FieldError("#/query/sort",
                        FieldError.INVALID_FORMAT, "sort is one of " + Arrays.stream(values()).map(PageSort::column)
                                .collect(Collectors.joining(", ")) + ".")));
    }
}
