package com.openmetrics.privacy;

import com.openmetrics.api.model.DeletionCriteria;
import com.openmetrics.api.model.DeletionPropertyCriterion;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * What a data deletion deletes (scope {@code data}, docs/ARCHITECTURE.md section 9.2): a site's events that match
 * every given criterion and were received before the request. At least one criterion is given.
 *
 * @param environment the environment's name, or {@code null} for every environment
 * @param from the first local date (the site's timezone), or {@code null} from the first event
 * @param to the last local date, or {@code null} up to the request
 * @param eventName the event name, or {@code null} for every event
 * @param propertyPath a custom property's flattened path, or {@code null} for every property
 * @param propertyValue the property's value as text; {@code null} without a property, or once cleared after the
 *     backup retention (then the criteria only describe the request and are never matched again)
 */
public record DataCriteria(@Nullable String environment, @Nullable LocalDate from, @Nullable LocalDate to,
        @Nullable String eventName, @Nullable String propertyPath, @Nullable String propertyValue) {

    /** A number as the tracking protocol sends it, compared with {@code props_number}. */
    private static final Pattern NUMBER = Pattern.compile("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?");

    /**
     * Checks the criteria's shape; the API checks each value's format first.
     */
    public DataCriteria {
        if (environment == null && from == null && to == null && eventName == null && propertyPath == null) {
            throw new IllegalArgumentException("At least one criterion is required");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("from must not be after to");
        }
        if (propertyValue != null && propertyPath == null) {
            throw new IllegalArgumentException("A property value needs its path");
        }
    }

    /**
     * Returns the criteria of the contract's {@code DeletionCriteria}.
     *
     * @param criteria the request body, validated against the contract's formats
     * @return the criteria
     */
    static DataCriteria fromApi(final DeletionCriteria criteria) {
        final DeletionPropertyCriterion property = criteria.property();
        return new DataCriteria(criteria.environment(), criteria.from(), criteria.to(), criteria.eventName(),
                property == null ? null : property.path(), property == null ? null : property.value());
    }

    /**
     * Returns the criteria as the contract's {@code DeletionCriteria}.
     *
     * @return the API representation
     */
    DeletionCriteria toApi() {
        return new DeletionCriteria(environment, from, to, eventName,
                propertyPath == null ? null : new DeletionPropertyCriterion(propertyPath, propertyValue));
    }

    /**
     * The condition on the {@code events} table: the site's events that match every criterion and were received
     * up to the request.
     *
     * @param siteId the site
     * @param requestedAt when the deletion was requested
     * @return a condition for a {@code WHERE} clause, built from escaped literals only
     * @throws IllegalStateException if the property value was cleared, so the events can no longer be matched
     */
    String eventsCondition(final UUID siteId, final Instant requestedAt) {
        final List<String> conditions = common(siteId, requestedAt);
        if (from != null) {
            conditions.add("local_date >= " + ClickHouseLiterals.date(from));
        }
        if (to != null) {
            conditions.add("local_date <= " + ClickHouseLiterals.date(to));
        }
        if (eventName != null) {
            conditions.add("name = " + ClickHouseLiterals.string(eventName));
        }
        if (propertyPath != null) {
            if (propertyValue == null) {
                throw new IllegalStateException("The property value was cleared; the events cannot be matched");
            }
            conditions.add(propertyCondition(propertyPath, propertyValue));
        }
        return String.join(" AND ", conditions);
    }

    /**
     * The condition on {@code ingest_diagnostics}: the site's rejected and warned events of the environment and the
     * event name, received up to the request, on the local dates with a day's margin (diagnostics have no local
     * date, only the UTC time they were received). Properties are not matched: a diagnostic's raw payload cannot be
     * matched reliably, so every diagnostic that matches the other criteria is deleted.
     *
     * @param siteId the site
     * @param requestedAt when the deletion was requested
     * @return a condition for a {@code WHERE} clause, built from escaped literals only
     */
    String diagnosticsCondition(final UUID siteId, final Instant requestedAt) {
        final List<String> conditions = common(siteId, requestedAt);
        if (from != null) {
            conditions.add("toDate(received_at) >= " + ClickHouseLiterals.date(from.minusDays(1)));
        }
        if (to != null) {
            conditions.add("toDate(received_at) <= " + ClickHouseLiterals.date(to.plusDays(1)));
        }
        if (eventName != null) {
            conditions.add("event_name = " + ClickHouseLiterals.string(eventName));
        }
        return String.join(" AND ", conditions);
    }

    private List<String> common(final UUID siteId, final Instant requestedAt) {
        Objects.requireNonNull(siteId, "siteId must not be null");
        Objects.requireNonNull(requestedAt, "requestedAt must not be null");
        final List<String> conditions = new ArrayList<>();
        conditions.add("site_id = " + ClickHouseLiterals.uuid(siteId));
        conditions.add("received_at <= " + ClickHouseLiterals.timestamp(requestedAt));
        if (environment != null) {
            conditions.add("environment = " + ClickHouseLiterals.string(environment));
        }
        return conditions;
    }

    /** A property with the value in any of the typed maps that can hold it (ADR 009). */
    private static String propertyCondition(final String path, final String value) {
        final String key = ClickHouseLiterals.string(path);
        final String text = ClickHouseLiterals.string(value);
        final List<String> matches = new ArrayList<>();
        matches.add("props_string[" + key + "] = " + text);
        matches.add("has(props_array[" + key + "], " + text + ")");
        if (NUMBER.matcher(value).matches()) {
            matches.add("(mapContains(props_number, " + key + ") AND props_number[" + key + "] = toFloat64(" + text
                    + "))");
        }
        if (value.equals("true") || value.equals("false")) {
            matches.add("(mapContains(props_bool, " + key + ") AND props_bool[" + key + "] = " + value + ")");
        }
        return "(" + String.join(" OR ", matches) + ")";
    }
}
