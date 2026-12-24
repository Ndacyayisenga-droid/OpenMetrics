package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * The filters of a Stats API request (docs/ARCHITECTURE.md sections 5.5 and 10.3): allow-listed
 * {@code dimension:operator:value} triples from the repeated {@code filter} query parameter, all of which an event
 * must match. The SQL of a filter comes only from the {@link Dimension} and {@link Operator} constants; its value is
 * always a {@code ?} parameter.
 *
 * <p>Filters apply to events: totals, points and breakdowns count the events that match, so the totals with a filter
 * on a breakdown row equal that row. Visit metrics and pages count the visits with at least one matching event,
 * whole. Filtered queries read the raw events, never a rollup.
 *
 * <p>A goal's conversions add the goal's own condition ({@link #withGoal}), which the API cannot send: an event must
 * then match the filters and the goal.
 *
 * @param filters the filters, at most {@value #MAX}
 * @param goal the condition of a goal, or {@code null}
 */
record Filters(List<Filter> filters, @Nullable Condition goal) {

    /** No filter. */
    static final Filters NONE = new Filters(List.of());

    /** The most filters of one request, a query cost limit. */
    static final int MAX = 5;

    /** The longest value of a filter. */
    static final int MAX_VALUE_LENGTH = 500;

    /** The operators, each with the ClickHouse condition it makes of a dimension's expression and the value. */
    enum Operator {

        /** The value equals; none or unknown never does. */
        IS("ifNull((%s) = ?, 0)"),

        /** The value differs; none or unknown does. */
        IS_NOT("ifNull((%s) != ?, 1)"),

        /** The value contains the text, ignoring case; none or unknown never does. */
        CONTAINS("ifNull(positionCaseInsensitiveUTF8((%s), ?) > 0, 0)"),

        /** The value does not contain the text, ignoring case; none or unknown does not. */
        DOES_NOT_CONTAIN("ifNull(positionCaseInsensitiveUTF8((%s), ?) = 0, 1)");

        private final String condition;

        Operator(final String condition) {
            this.condition = condition;
        }

        /** The API name: the lower-case constant name. */
        String apiName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * One filter.
     *
     * @param dimension the dimension whose value is compared
     * @param operator how it is compared
     * @param value the value compared with, not empty and at most {@value #MAX_VALUE_LENGTH} characters
     */
    record Filter(Dimension dimension, Operator operator, String value) {

        Filter {
            Objects.requireNonNull(dimension, "dimension must not be null");
            Objects.requireNonNull(operator, "operator must not be null");
            Objects.requireNonNull(value, "value must not be null");
            if (value.isEmpty() || value.length() > MAX_VALUE_LENGTH) {
                throw new IllegalArgumentException("value must have 1 to " + MAX_VALUE_LENGTH + " characters");
            }
        }

        /** The condition, with one {@code ?} for the value. */
        String condition() {
            return operator.condition.formatted(dimension.expression());
        }
    }

    /**
     * A condition on events made by the backend, not from a request: its SQL is a constant of the backend's code,
     * and its values are {@code ?} parameters.
     *
     * @param sql the condition, with one {@code ?} for each parameter
     * @param parameters the values of its {@code ?}s, in order
     */
    record Condition(String sql, List<Object> parameters) {

        /** Checks the values and copies the parameters. */
        Condition {
            Objects.requireNonNull(sql, "sql must not be null");
            parameters = List.copyOf(parameters);
        }
    }

    Filters {
        filters = List.copyOf(filters);
        if (filters.size() > MAX) {
            throw new IllegalArgumentException("at most " + MAX + " filters");
        }
    }

    /**
     * Filters without a goal.
     *
     * @param filters the filters, at most {@value #MAX}
     */
    Filters(final List<Filter> filters) {
        this(filters, null);
    }

    /** These filters and the condition of a goal, which an event must also match. */
    Filters withGoal(final Condition condition) {
        return new Filters(filters, Objects.requireNonNull(condition, "condition must not be null"));
    }

    /** Whether there is no filter and no goal. */
    boolean isEmpty() {
        return filters.isEmpty() && goal == null;
    }

    /** The conditions joined with {@code AND}, the goal's last, or {@code 1} without any. */
    String condition() {
        if (isEmpty()) {
            return "1";
        }
        final List<String> conditions = new ArrayList<>(filters.stream().map(Filter::condition).toList());
        if (goal != null) {
            conditions.add("(" + goal.sql() + ")");
        }
        return String.join(" AND ", conditions);
    }

    /** {@code " AND "} and the conditions, to append to a {@code WHERE}; empty without any. */
    String and() {
        return isEmpty() ? "" : " AND " + condition();
    }

    /** The values of the conditions' {@code ?}s, in order. */
    List<Object> parameters() {
        final List<Object> values = new ArrayList<>(filters.stream().<Object>map(Filter::value).toList());
        if (goal != null) {
            values.addAll(goal.parameters());
        }
        return List.copyOf(values);
    }

    /**
     * Reads the {@code filter} query parameters.
     *
     * @param filter the parameters, each {@code dimension:operator:value}, or {@code null} for none
     * @return the filters
     * @throws ValidationFailedException if there are more than {@value #MAX}, or one is not a valid triple
     */
    static Filters parse(final @Nullable List<String> filter) {
        return parse(filter, "#/query/filter");
    }

    /**
     * Reads filters, for example those of a saved segment, reporting invalid ones under a pointer.
     *
     * @param filter the filters, each {@code dimension:operator:value}, or {@code null} for none
     * @param pointer the pointer of the list, for example {@code /filters}; an entry's is {@code pointer/index}
     * @return the filters
     * @throws ValidationFailedException if there are more than {@value #MAX}, or one is not a valid triple
     */
    static Filters parse(final @Nullable List<String> filter, final String pointer) {
        if (filter == null || filter.isEmpty()) {
            return NONE;
        }
        if (filter.size() > MAX) {
            throw new ValidationFailedException(new FieldError(pointer, "out_of_range",
                    "At most " + MAX + " filters are allowed."));
        }
        final List<Filter> parsed = new ArrayList<>();
        for (int index = 0; index < filter.size(); index++) {
            parsed.add(parse(filter.get(index), pointer + "/" + index));
        }
        return new Filters(parsed);
    }

    private static Filter parse(final @Nullable String text, final String pointer) {
        final String[] parts = text == null ? new String[0] : text.split(":", 3);
        if (parts.length != 3) {
            throw invalid(pointer, "A filter is dimension:operator:value, for example country:is:DE.");
        }
        final @Nullable Dimension dimension = Arrays.stream(Dimension.values())
                .filter(candidate -> candidate.apiName().equals(parts[0])).findFirst().orElse(null);
        if (dimension == null) {
            throw invalid(pointer, "The dimension of a filter is one of " + Arrays.stream(Dimension.values())
                    .map(Dimension::apiName).collect(Collectors.joining(", ")) + ".");
        }
        final @Nullable Operator operator = Arrays.stream(Operator.values())
                .filter(candidate -> candidate.apiName().equals(parts[1])).findFirst().orElse(null);
        if (operator == null) {
            throw invalid(pointer, "The operator of a filter is one of " + Arrays.stream(Operator.values())
                    .map(Operator::apiName).collect(Collectors.joining(", ")) + ".");
        }
        if (parts[2].isEmpty() || parts[2].length() > MAX_VALUE_LENGTH) {
            throw invalid(pointer, "The value of a filter has 1 to " + MAX_VALUE_LENGTH + " characters.");
        }
        return new Filter(dimension, operator, parts[2]);
    }

    private static ValidationFailedException invalid(final String pointer, final String detail) {
        return new ValidationFailedException(new FieldError(pointer, FieldError.INVALID_FORMAT, detail));
    }
}
