package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The grants of passwords of shared links; the rest of {@link SharedLinks} is tested end to end. */
class SharedLinksTests {

    private static final UUID LINK = UUID.fromString("0193be10-4a5b-7c6d-8e7f-9a0b1c2d3e4f");

    private static final String HASH = "{pbkdf2@SpringSecurity_v5_8}abc";

    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private static final Instant EXPIRES = Instant.parse("2026-12-28T00:00:00Z");

    @Test
    void shouldAcceptItsOwnGrantUntilItExpires() {
        // GIVEN
        final String grant = SharedLinks.grant(LINK, HASH, EXPIRES);

        // THEN
        assertThat(grant).startsWith(EXPIRES.getEpochSecond() + ".");
        assertThat(SharedLinks.grantExpiry(LINK, HASH, grant, NOW)).isEqualTo(EXPIRES);
        assertThat(SharedLinks.grantExpiry(LINK, HASH, grant, EXPIRES)).as("at its expiry").isNull();
    }

    @Test
    void shouldRefuseAGrantOfAnotherLinkOrPasswordOrWithAnotherExpiry() {
        // GIVEN
        final String grant = SharedLinks.grant(LINK, HASH, EXPIRES);
        final String later = (EXPIRES.getEpochSecond() + 3600) + grant.substring(grant.indexOf('.'));

        // THEN
        assertThat(SharedLinks.grantExpiry(UUID.randomUUID(), HASH, grant, NOW)).as("another link").isNull();
        assertThat(SharedLinks.grantExpiry(LINK, HASH + "x", grant, NOW)).as("another password").isNull();
        assertThat(SharedLinks.grantExpiry(LINK, HASH, later, NOW)).as("a later expiry").isNull();
    }

    @Test
    void shouldRefuseMalformedGrants() {
        for (final String grant : new String[] {"", ".", "abc", "1.", "x.abc", "99999999999.%%%", ".abc"}) {
            assertThat(SharedLinks.grantExpiry(LINK, HASH, grant, NOW)).as(grant).isNull();
        }
    }
}
