package com.openmetrics.explorer;

import com.openmetrics.FieldError;
import com.openmetrics.PageCursor;
import com.openmetrics.ValidationFailedException;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

/**
 * The {@code cursor} of {@code listEvents}: the receive time and ID of the last event of the previous page, the
 * position the next page starts after, and when the cursor was issued. Like {@link PageCursor}, it expires after a
 * day. Unlike it, it carries the sort position itself, because an event ID alone may name several stored rows (a
 * retry stored twice).
 *
 * @param receivedAt the last event's receive time
 * @param eventId the last event's ID
 * @param issuedAt when the cursor was issued
 */
record ExplorerCursor(Instant receivedAt, UUID eventId, Instant issuedAt) {

    /** Tolerated clock difference for cursors issued by another instance. */
    private static final Duration CLOCK_SKEW = Duration.ofMinutes(5);

    ExplorerCursor {
        Objects.requireNonNull(receivedAt, "receivedAt must not be null");
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(issuedAt, "issuedAt must not be null");
    }

    /**
     * Reads a cursor.
     *
     * @param cursor the cursor from the request
     * @param now the current time
     * @return the cursor
     * @throws ValidationFailedException if the cursor is malformed, expired or issued in the future
     */
    static ExplorerCursor parse(final String cursor, final Instant now) {
        Objects.requireNonNull(cursor, "cursor must not be null");
        Objects.requireNonNull(now, "now must not be null");
        final ExplorerCursor parsed;
        try {
            final String[] parts = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8)
                    .split(":", -1);
            if (parts.length != 3) {
                throw invalid();
            }
            parsed = new ExplorerCursor(Instant.ofEpochMilli(Long.parseLong(parts[1])), UUID.fromString(parts[2]),
                    Instant.ofEpochSecond(Long.parseLong(parts[0])));
        } catch (final IllegalArgumentException | DateTimeException exception) {
            throw invalid();
        }
        if (parsed.issuedAt().isBefore(now.minus(PageCursor.LIFETIME))
                || parsed.issuedAt().isAfter(now.plus(CLOCK_SKEW))) {
            throw invalid();
        }
        return parsed;
    }

    /**
     * Returns the cursor as sent to clients.
     *
     * @return the encoded cursor
     */
    String encode() {
        final String plain = issuedAt.getEpochSecond() + ":" + receivedAt.toEpochMilli() + ":" + eventId;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
    }

    private static ValidationFailedException invalid() {
        return new ValidationFailedException(new FieldError("#/query/cursor", FieldError.INVALID_FORMAT,
                "The cursor is unknown or expired. Start again from the first page."));
    }
}
