package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.jspecify.annotations.Nullable;

/**
 * The opaque {@code cursor} of the stats rows (breakdowns, custom events by name): the number of rows before the
 * page. Rows are sorted completely (by count, then by value), so the same query gives the same pages while its
 * numbers do not change. A page reads every row before it, so pages end after {@value #MAX_OFFSET} rows.
 */
final class RowCursor {

    /** Rows before the last page that can be asked for. */
    static final long MAX_OFFSET = 10_000;

    private static final String PREFIX = "o:";

    private RowCursor() {
    }

    /**
     * Reads a cursor.
     *
     * @param cursor the cursor from the request, or {@code null} for the first page
     * @return the rows before the page
     * @throws ValidationFailedException if the cursor was not issued by {@link #next}
     */
    static long offset(final @Nullable String cursor) {
        if (cursor == null) {
            return 0;
        }
        try {
            final String plain = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            if (plain.startsWith(PREFIX)) {
                final long offset = Long.parseLong(plain.substring(PREFIX.length()));
                if (offset > 0 && offset <= MAX_OFFSET) {
                    return offset;
                }
            }
        } catch (final IllegalArgumentException exception) {
            // Not Base64 or not a number: answered below.
        }
        throw new ValidationFailedException(new FieldError("#/query/cursor", FieldError.INVALID_FORMAT,
                "The cursor is unknown. Start again from the first page."));
    }

    /**
     * The cursor of the page after this one.
     *
     * @param offset the rows before this page
     * @param rows the rows on this page
     * @param more whether there are rows after this page
     * @return the cursor, or {@code null} if this is the last page, also when the next one would start after
     *     {@value #MAX_OFFSET} rows
     */
    static @Nullable String next(final long offset, final int rows, final boolean more) {
        final long next = offset + rows;
        if (!more || next > MAX_OFFSET) {
            return null;
        }
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((PREFIX + next).getBytes(StandardCharsets.UTF_8));
    }
}
