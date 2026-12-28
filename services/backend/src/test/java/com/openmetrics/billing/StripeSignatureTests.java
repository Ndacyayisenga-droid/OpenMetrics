package com.openmetrics.billing;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** {@link StripeSignature}: the scheme Stripe documents, rolled secrets, the tolerance and malformed headers. */
class StripeSignatureTests {

    private static final String SECRET = "whsec_test_secret";

    private static final byte[] BODY = "{\"id\":\"evt_1\",\"type\":\"ping\"}\n".getBytes(StandardCharsets.UTF_8);

    private static final Instant NOW = Instant.ofEpochSecond(1_767_225_600L);

    private static final Duration TOLERANCE = Duration.ofMinutes(5);

    @Test
    void shouldMatchTheSignatureStripeDocuments() {
        // GIVEN Stripe's scheme: HMAC-SHA256 of "<t>.<body>", hex (computed independently with openssl)
        final byte[] body = "{}".getBytes(StandardCharsets.UTF_8);

        // WHEN
        final String header = StripeSignature.header(1_767_225_600L, body, "whsec_abc");

        // THEN
        assertThat(header).isEqualTo("t=1767225600,v1=" + OpensslReference.SIGNATURE);
    }

    @Test
    void shouldAcceptARecentSignatureAndAnyOfSeveral() {
        // GIVEN
        final String valid = StripeSignature.header(NOW.getEpochSecond() - 299, BODY, SECRET);

        // THEN
        assertThat(StripeSignature.valid(BODY, valid, SECRET, NOW, TOLERANCE)).as("recent").isTrue();
        assertThat(StripeSignature.valid(BODY, valid.replace("v1=", "v1=00ff,v0=abc,v1="), SECRET, NOW, TOLERANCE))
                .as("one of several, while a secret is rolled").isTrue();
    }

    @Test
    void shouldRefuseOldFutureAndOtherSignatures() {
        assertThat(StripeSignature.valid(BODY, StripeSignature.header(NOW.getEpochSecond() - 301, BODY, SECRET),
                SECRET, NOW, TOLERANCE)).as("too old").isFalse();
        assertThat(StripeSignature.valid(BODY, StripeSignature.header(NOW.getEpochSecond() + 301, BODY, SECRET),
                SECRET, NOW, TOLERANCE)).as("too far ahead").isFalse();
        assertThat(StripeSignature.valid(BODY, StripeSignature.header(NOW.getEpochSecond(), BODY, "whsec_other"),
                SECRET, NOW, TOLERANCE)).as("another secret").isFalse();
        assertThat(StripeSignature.valid("{}".getBytes(StandardCharsets.UTF_8),
                StripeSignature.header(NOW.getEpochSecond(), BODY, SECRET), SECRET, NOW, TOLERANCE))
                .as("another body").isFalse();
        assertThat(StripeSignature.valid(BODY, null, SECRET, NOW, TOLERANCE)).as("no header").isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "t=", "v1=abc", "t=abc,v1=00", "t=1767225600", "t=1767225600,v1=xyz", "garbage"})
    void shouldRefuseMalformedHeaders(final String header) {
        assertThat(StripeSignature.valid(BODY, header, SECRET, NOW, TOLERANCE)).isFalse();
    }

    /** The reference value, from {@code printf '1767225600.{}' | openssl dgst -sha256 -hmac whsec_abc}. */
    private static final class OpensslReference {

        static final String SIGNATURE = "9a06e00b673039327ad82c632f6e4ec15026651cd1f9ed4d3ef55fcc3fa38d0e";
    }
}
