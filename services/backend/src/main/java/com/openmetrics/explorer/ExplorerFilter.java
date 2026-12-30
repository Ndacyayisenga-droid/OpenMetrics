package com.openmetrics.explorer;

import com.openmetrics.api.model.ExplorerEvent;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The filters of the Event Explorer's list and stream ({@code listEvents}, {@code streamEvents}): an event must match
 * every filter given. The list applies them in ClickHouse ({@link #sql}), the stream to each new event
 * ({@link #matches}); both give the same answer for an event.
 *
 * @param eventName only events with this name, or {@code null}
 * @param path only events whose page path contains this text, ignoring case, or {@code null}
 * @param country only events from this country code, or {@code null}
 * @param propertyName with {@code propertyValue}, only events with a property of this value, or {@code null}
 * @param propertyValue the property's value as text, or {@code null} with no property filter
 */
record ExplorerFilter(@Nullable String eventName, @Nullable String path, @Nullable String country,
        @Nullable String propertyName, @Nullable String propertyValue) {

    /** No filter: every event. */
    static final ExplorerFilter NONE = new ExplorerFilter(null, null, null, null, null);

    /** A number as the tracking protocol sends it, compared with {@code props_number}. */
    private static final Pattern NUMBER = Pattern.compile("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?");

    /**
     * Creates the filters.
     *
     * @throws IllegalArgumentException if only one of the property's name and value is given
     */
    ExplorerFilter {
        if ((propertyName == null) != (propertyValue == null)) {
            throw new IllegalArgumentException("a property filter needs a name and a value");
        }
    }

    /**
     * The filters of a request, as the contract names them.
     *
     * @param eventName the {@code event_name} parameter, or {@code null}
     * @param path the {@code path} parameter, or {@code null}
     * @param country the {@code country} parameter, or {@code null}
     * @param property the {@code property} parameter, {@code name:value}, or {@code null}; the contract's pattern
     *     makes sure it has a colon with a name before it and a value after it
     * @return the filters
     */
    static ExplorerFilter of(final @Nullable String eventName, final @Nullable String path,
            final @Nullable String country, final @Nullable String property) {
        if (property == null) {
            return new ExplorerFilter(eventName, path, country, null, null);
        }
        final int colon = property.indexOf(':');
        if (colon < 1 || colon == property.length() - 1) {
            throw new IllegalArgumentException("a property filter is name:value");
        }
        return new ExplorerFilter(eventName, path, country, property.substring(0, colon),
                property.substring(colon + 1));
    }

    /**
     * The conditions on {@code events}, each starting with {@code AND}, with their values added to the arguments in
     * the order of their placeholders.
     *
     * @param arguments the query's arguments, to which the values are added
     * @return the conditions, empty without filters
     */
    String sql(final List<Object> arguments) {
        Objects.requireNonNull(arguments, "arguments must not be null");
        final StringBuilder sql = new StringBuilder();
        if (eventName != null) {
            sql.append(" AND name = ?");
            arguments.add(eventName);
        }
        if (path != null) {
            sql.append(" AND positionCaseInsensitiveUTF8(pathname, ?) > 0");
            arguments.add(path);
        }
        if (country != null) {
            sql.append(" AND country_code = ?");
            arguments.add(country);
        }
        if (propertyName != null && propertyValue != null) {
            sql.append(" AND (props_string[?] = ? OR has(props_array[?], ?)");
            arguments.addAll(List.of(propertyName, propertyValue, propertyName, propertyValue));
            if (NUMBER.matcher(propertyValue).matches()) {
                sql.append(" OR (mapContains(props_number, ?) AND props_number[?] = toFloat64(?))");
                arguments.addAll(List.of(propertyName, propertyName, propertyValue));
            }
            if (propertyValue.equals("true") || propertyValue.equals("false")) {
                sql.append(" OR (mapContains(props_bool, ?) AND props_bool[?] = ?)");
                arguments.addAll(List.of(propertyName, propertyName, Boolean.parseBoolean(propertyValue)));
            }
            sql.append(')');
        }
        return sql.toString();
    }

    /**
     * Whether an event matches every filter.
     *
     * @param event the event
     * @return whether it matches
     */
    boolean matches(final ExplorerEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        if (eventName != null && !eventName.equals(event.name())) {
            return false;
        }
        if (path != null && !event.page().path().toLowerCase(Locale.ROOT).contains(path.toLowerCase(Locale.ROOT))) {
            return false;
        }
        if (country != null && !country.equals(event.country())) {
            return false;
        }
        return propertyName == null || propertyMatches(event.properties().get(propertyName));
    }

    private boolean propertyMatches(final @Nullable Object value) {
        return switch (value) {
            case String text -> text.equals(propertyValue);
            case List<?> items -> items.stream().anyMatch(item -> Objects.equals(String.valueOf(item), propertyValue));
            case Boolean flag -> flag.toString().equals(propertyValue);
            case Number number -> propertyValue != null && NUMBER.matcher(propertyValue).matches()
                    && new BigDecimal(number.toString()).compareTo(new BigDecimal(propertyValue)) == 0;
            case null, default -> false;
        };
    }
}
