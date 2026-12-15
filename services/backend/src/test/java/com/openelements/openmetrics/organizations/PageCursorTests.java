package com.openelements.openmetrics.organizations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The opaque cursor of the organization list: round trip, expiry and malformed input. */
class PageCursorTests {

    private static final Instant NOW = Instant.parse("2026-12-15T12:00:00Z");

    private static final UUID ID = UUID.fromString("0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80");

    private static String encoded(final String plain) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void shouldReadTheCursorItIssued() {
        // GIVEN
        final String cursor = new PageCursor(ID, NOW.minus(Duration.ofHours(23))).encode();

        // WHEN
        final PageCursor parsed = PageCursor.parse(cursor, NOW);

        // THEN
        assertThat(parsed.lastId()).as("last ID").isEqualTo(ID);
        assertThat(cursor).as("cursor stays within the contract's 512 characters").hasSizeLessThanOrEqualTo(512);
    }

    @Test
    void shouldRefuseACursorOlderThanItsLifetime() {
        // GIVEN
        final String cursor = new PageCursor(ID, NOW.minus(PageCursor.LIFETIME).minusSeconds(1)).encode();

        // WHEN / THEN
        assertThatThrownBy(() -> PageCursor.parse(cursor, NOW)).as("expired cursor")
                .isInstanceOf(InvalidCursorException.class);
    }

    @Test
    void shouldRefuseACursorIssuedInTheFuture() {
        // GIVEN
        final String cursor = new PageCursor(ID, NOW.plus(Duration.ofHours(1))).encode();

        // WHEN / THEN
        assertThatThrownBy(() -> PageCursor.parse(cursor, NOW)).as("cursor from the future")
                .isInstanceOf(InvalidCursorException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not base64!", "", "a"})
    void shouldRefuseAMalformedCursor(final String cursor) {
        // WHEN / THEN
        assertThatThrownBy(() -> PageCursor.parse(cursor, NOW)).as("malformed cursor %s", cursor)
                .isInstanceOf(InvalidCursorException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1797336000", "1797336000:not-a-uuid", "soon:0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
        "1797336000:0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80:extra"})
    void shouldRefuseACursorWithInvalidContent(final String plain) {
        // WHEN / THEN
        assertThatThrownBy(() -> PageCursor.parse(encoded(plain), NOW)).as("cursor content %s", plain)
                .isInstanceOf(InvalidCursorException.class);
    }
}
