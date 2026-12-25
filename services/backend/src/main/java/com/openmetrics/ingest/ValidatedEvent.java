package com.openmetrics.ingest;

import java.math.BigDecimal;
import java.net.InetAddress;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * An event that passed protocol validation ({@link EventValidator}), in the shape the {@link EventWriter} stores
 * (docs/ARCHITECTURE.md sections 7.1, 7.2 and 8.2).
 *
 * @param eventId the client's event ID, a UUIDv7
 * @param name the event name
 * @param url the page URL, or {@code null} if the event has none
 * @param referrer the referring URL, or {@code null} if there is none
 * @param timestamp the event time: the receive time for browser keys, whose timestamps are ignored, and the
 *     {@code timestamp} sent with a secret API key, if any
 * @param receivedAt when ingest received the request
 * @param schemaVersion the version of the event's schema, or {@code null} if none was sent
 * @param revenue the revenue, or {@code null} if none was sent
 * @param properties the custom properties, flattened and split by type
 * @param warned whether the event was changed on the way in or broke its schema in warn mode
 *     ({@code validation_status = 'warned'})
 * @param schemaChecked whether the event was checked against its schema and matched it ({@code validation_status =
 *     'valid'} unless it is also warned)
 * @param context the end user's address and user agent sent with a secret API key, used for enrichment and the
 *     visitor hash and never stored; {@code null} for browser keys and when none was sent
 */
record ValidatedEvent(
        UUID eventId,
        String name,
        @Nullable String url,
        @Nullable String referrer,
        Instant timestamp,
        Instant receivedAt,
        @Nullable Integer schemaVersion,
        @Nullable Revenue revenue,
        Properties properties,
        boolean warned,
        boolean schemaChecked,
        @Nullable Context context) {

    ValidatedEvent {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(timestamp, "timestamp must not be null");
        Objects.requireNonNull(receivedAt, "receivedAt must not be null");
        Objects.requireNonNull(properties, "properties must not be null");
    }

    /** Creates an event that was not checked against a schema. */
    ValidatedEvent(final UUID eventId, final String name, final @Nullable String url, final @Nullable String referrer,
            final Instant timestamp, final Instant receivedAt, final @Nullable Integer schemaVersion,
            final @Nullable Revenue revenue, final Properties properties, final boolean warned) {
        this(eventId, name, url, referrer, timestamp, receivedAt, schemaVersion, revenue, properties, warned, false,
                null);
    }

    /**
     * Returns this event marked warned, for example because a value looks like personal data.
     *
     * @return the event with {@code warned} set
     */
    ValidatedEvent withWarning() {
        return new ValidatedEvent(eventId, name, url, referrer, timestamp, receivedAt, schemaVersion, revenue,
                properties, true, schemaChecked, context);
    }

    /**
     * Returns this event after its schema check.
     *
     * @param matched {@code true} if it matched its schema, {@code false} if it broke it (in warn mode)
     * @return the event, marked {@code valid} or {@code warned}
     */
    ValidatedEvent checked(final boolean matched) {
        return new ValidatedEvent(eventId, name, url, referrer, timestamp, receivedAt, schemaVersion, revenue,
                properties, warned || !matched, matched, context);
    }

    /**
     * Returns the event's {@code validation_status}.
     *
     * @return {@code warned}, {@code valid} or {@code unvalidated}
     */
    String validationStatus() {
        return warned ? "warned" : schemaChecked ? "valid" : "unvalidated";
    }

    /**
     * The end user's context that a server sends with an event (tracking protocol, {@code ServerContext}). Kept in
     * memory only; {@link #toString()} leaves the values out, so they cannot reach a log.
     *
     * @param ip the end user's address, or {@code null}
     * @param userAgent the end user's user agent, or {@code null}
     */
    record Context(@Nullable InetAddress ip, @Nullable String userAgent) {

        @Override
        public String toString() {
            return "Context[ip=" + (ip == null ? "none" : "***") + ", userAgent=" + (userAgent == null ? "none" : "***")
                    + "]";
        }
    }

    /**
     * Revenue in its original currency, never converted (section 8.5).
     *
     * @param amount the amount, exact, with at most 4 decimal places; negative for refunds
     * @param currency the ISO 4217 code
     */
    record Revenue(BigDecimal amount, String currency) {

        Revenue {
            Objects.requireNonNull(amount, "amount must not be null");
            Objects.requireNonNull(currency, "currency must not be null");
        }
    }

    /**
     * Custom properties flattened to dotted paths ({@code cart.coupon}) and split into one map per type, like the
     * {@code props_*} columns of the events table (ADR 009). Every path is in exactly one of them.
     *
     * @param strings string values, at most 1,024 characters each
     * @param numbers number values
     * @param booleans boolean values
     * @param arrays array values, each element as text; all elements of an array have one type
     * @param nulls paths sent as {@code null}
     * @param types the type of every path as the observed-properties catalogue records it: {@code string},
     *     {@code integer}, {@code decimal}, {@code boolean}, {@code null}, or an array type such as
     *     {@code integer[]} (an empty array counts as {@code string[]})
     */
    record Properties(
            Map<String, String> strings,
            Map<String, Double> numbers,
            Map<String, Boolean> booleans,
            Map<String, List<String>> arrays,
            List<String> nulls,
            Map<String, String> types) {

        /** No properties. */
        static final Properties NONE = new Properties(Map.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of());

        Properties {
            strings = Map.copyOf(strings);
            numbers = Map.copyOf(numbers);
            booleans = Map.copyOf(booleans);
            arrays = Map.copyOf(arrays);
            nulls = List.copyOf(nulls);
            types = Map.copyOf(types);
        }

        /** The number of paths. */
        int size() {
            return strings.size() + numbers.size() + booleans.size() + arrays.size() + nulls.size();
        }
    }
}
