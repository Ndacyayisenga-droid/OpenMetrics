package com.openmetrics.privacy;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Literals for ClickHouse statements that take no bound values ({@code ALTER TABLE ... DELETE}, {@code DELETE FROM}).
 * Every value from outside reaches a statement only through {@link #string}, which escapes it: inside a quoted
 * ClickHouse string only the backslash and the quote are special, so both are escaped with a backslash.
 */
final class ClickHouseLiterals {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    private ClickHouseLiterals() {
    }

    /**
     * Returns a quoted string literal.
     *
     * @param value any text
     * @return the literal, for example {@code 'it\'s'}
     */
    static String string(final String value) {
        Objects.requireNonNull(value, "value must not be null");
        return "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'";
    }

    /**
     * Returns a UUID literal.
     *
     * @param value the UUID
     * @return {@code toUUID('...')}
     */
    static String uuid(final UUID value) {
        return "toUUID(" + string(value.toString()) + ")";
    }

    /**
     * Returns a date literal.
     *
     * @param value the date
     * @return {@code toDate('yyyy-mm-dd')}
     */
    static String date(final LocalDate value) {
        return "toDate(" + string(value.toString()) + ")";
    }

    /**
     * Returns a millisecond timestamp literal in UTC, cut to the millisecond like the event timestamps.
     *
     * @param value the instant
     * @return {@code toDateTime64('yyyy-mm-dd hh:mm:ss.sss', 3, 'UTC')}
     */
    static String timestamp(final Instant value) {
        return "toDateTime64(" + string(TIMESTAMP.format(value.truncatedTo(ChronoUnit.MILLIS))) + ", 3, 'UTC')";
    }
}
