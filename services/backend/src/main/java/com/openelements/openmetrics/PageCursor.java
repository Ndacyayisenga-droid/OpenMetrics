package com.openelements.openmetrics;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

/**
 * The opaque {@code cursor} of paged lists (contracts/openapi.yaml, "Pagination"): the ID of the last item of the
 * previous page and when the cursor was issued. Cursors expire after {@link #LIFETIME}. The list looks up the
 * sort position of that item, scoped to what the caller may see.
 *
 * @param lastId the ID of the last item on the previous page
 * @param issuedAt when the cursor was issued
 */
public record PageCursor(UUID lastId, Instant issuedAt) {

    /** How long a cursor can be used. */
    public static final Duration LIFETIME = Duration.ofHours(24);

    /** Tolerated clock difference for cursors issued by another instance. */
    private static final Duration CLOCK_SKEW = Duration.ofMinutes(5);

    /**
     * Creates a cursor.
     *
     * @param lastId the ID of the last item on the previous page
     * @param issuedAt when the cursor is issued
     */
    public PageCursor {
        Objects.requireNonNull(lastId, "lastId must not be null");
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
    public static PageCursor parse(final String cursor, final Instant now) {
        Objects.requireNonNull(cursor, "cursor must not be null");
        Objects.requireNonNull(now, "now must not be null");
        final PageCursor parsed;
        try {
            final String[] parts = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split(":", -1);
            if (parts.length != 2) {
                throw invalid();
            }
            parsed = new PageCursor(UUID.fromString(parts[1]), Instant.ofEpochSecond(Long.parseLong(parts[0])));
        } catch (final IllegalArgumentException | DateTimeException exception) {
            throw invalid();
        }
        if (parsed.issuedAt().isBefore(now.minus(LIFETIME)) || parsed.issuedAt().isAfter(now.plus(CLOCK_SKEW))) {
            throw invalid();
        }
        return parsed;
    }

    /**
     * Returns the cursor as sent to clients.
     *
     * @return the encoded cursor
     */
    public String encode() {
        final String plain = issuedAt.getEpochSecond() + ":" + lastId;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
    }

    private static ValidationFailedException invalid() {
        return new ValidationFailedException(new FieldError("#/query/cursor", FieldError.INVALID_FORMAT,
                "The cursor is unknown or expired. Start again from the first page."));
    }
}
