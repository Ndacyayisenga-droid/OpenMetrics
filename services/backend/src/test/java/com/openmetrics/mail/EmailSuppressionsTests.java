package com.openmetrics.mail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EmailSuppressionsTests {

    @Test
    void shouldHashTheAddressWithSha256AsHex() {
        // WHEN
        final String hash = EmailSuppressions.hash("ada@example.com");

        // THEN the same as encode(sha256('ada@example.com'), 'hex') in PostgreSQL
        assertThat(hash).isEqualTo("b5fc85e55755f9e0d030a10ab4429b6b2944855f9a0d60077fe832becbc41d72");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Ada@Example.com", " ada@example.com ", "ADA@EXAMPLE.COM"})
    void shouldHashEveryFormOfAnAddressAlike(final String address) {
        // WHEN / THEN
        assertThat(EmailSuppressions.hash(address)).as("hash of '%s'", address)
                .isEqualTo(EmailSuppressions.hash("ada@example.com"));
    }

    @Test
    void shouldHashDifferentAddressesDifferently() {
        // WHEN / THEN
        assertThat(EmailSuppressions.hash("ada@example.com")).isNotEqualTo(EmailSuppressions.hash("bob@example.com"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"hard_bounce", "invalid_email", "blocked", "spam"})
    void shouldSuppressOnlyForUndeliverableAddressesAndComplaints(final String event) {
        // WHEN / THEN
        assertThat(EmailSuppressions.SUPPRESSING_EVENTS).contains(event);
        assertThat(EmailSuppressions.SUPPRESSING_EVENTS).doesNotContain("soft_bounce", "delivered", "deferred",
                "unsubscribed", "opened", "click");
    }
}
