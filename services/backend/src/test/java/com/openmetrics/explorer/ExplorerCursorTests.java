package com.openmetrics.explorer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.ValidationFailedException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ExplorerCursorTests {

    private static final Instant NOW = Instant.parse("2026-12-25T10:00:00Z");

    private static final ExplorerCursor CURSOR = new ExplorerCursor(Instant.parse("2026-12-24T08:30:00.123Z"),
            UUID.fromString("0193f1c2-8e0a-7c3d-9b1e-1a2b3c4d5e6f"), NOW.minusSeconds(60));

    @Test
    void readsWhatItEncodes() {
        //WHEN
        final ExplorerCursor parsed = ExplorerCursor.parse(CURSOR.encode(), NOW);
        //THEN
        assertThat(parsed).isEqualTo(CURSOR);
        assertThat(CURSOR.encode()).as("URL-safe, no padding").matches("[A-Za-z0-9_-]+");
    }

    @Test
    void acceptsCursorsUpToADayOldAndFromSlightlyFastClocks() {
        //GIVEN
        final ExplorerCursor dayOld = new ExplorerCursor(CURSOR.receivedAt(), CURSOR.eventId(),
                NOW.minus(Duration.ofHours(24)));
        final ExplorerCursor ahead = new ExplorerCursor(CURSOR.receivedAt(), CURSOR.eventId(),
                NOW.plus(Duration.ofMinutes(5)));
        //WHEN / THEN
        assertThat(ExplorerCursor.parse(dayOld.encode(), NOW)).isEqualTo(dayOld);
        assertThat(ExplorerCursor.parse(ahead.encode(), NOW)).isEqualTo(ahead);
    }

    @Test
    void refusesExpiredCursors() {
        //GIVEN
        final ExplorerCursor expired = new ExplorerCursor(CURSOR.receivedAt(), CURSOR.eventId(),
                NOW.minus(Duration.ofHours(24)).minusSeconds(1));
        //WHEN / THEN
        assertThatThrownBy(() -> ExplorerCursor.parse(expired.encode(), NOW))
                .isInstanceOfSatisfying(ValidationFailedException.class, exception ->
                        assertThat(exception.errors()).singleElement()
                                .satisfies(error -> assertThat(error.pointer()).isEqualTo("#/query/cursor")));
    }

    @Test
    void refusesCursorsFromTheFuture() {
        //GIVEN
        final ExplorerCursor future = new ExplorerCursor(CURSOR.receivedAt(), CURSOR.eventId(),
                NOW.plus(Duration.ofMinutes(5)).plusSeconds(1));
        //WHEN / THEN
        assertThatThrownBy(() -> ExplorerCursor.parse(future.encode(), NOW))
                .isInstanceOf(ValidationFailedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not base64!", "1798192740:1735029000123", "x:1735029000123:"
            + "0193f1c2-8e0a-7c3d-9b1e-1a2b3c4d5e6f", "1798192740:x:0193f1c2-8e0a-7c3d-9b1e-1a2b3c4d5e6f",
            "1798192740:1735029000123:not-a-uuid", "1798192740:1735029000123:0193f1c2-8e0a-7c3d-9b1e-1a2b3c4d5e6f:x",
            "99999999999999999:1735029000123:0193f1c2-8e0a-7c3d-9b1e-1a2b3c4d5e6f"})
    void refusesMalformedCursors(final String plain) {
        //GIVEN
        final String cursor = "not base64!".equals(plain) ? plain
                : Base64.getUrlEncoder().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
        //WHEN / THEN
        assertThatThrownBy(() -> ExplorerCursor.parse(cursor, NOW)).isInstanceOf(ValidationFailedException.class);
    }
}
