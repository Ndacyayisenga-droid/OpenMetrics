package com.openmetrics.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SentryDsnTests {

    @Test
    void shouldNameTheEnvelopeEndpointAndTheKey() {
        // WHEN
        final SentryDsn dsn = SentryDsn.parse("https://abc123@o1.ingest.de.sentry.io/4507");

        // THEN
        assertThat(dsn.envelopeEndpoint()).isEqualTo(URI.create("https://o1.ingest.de.sentry.io/api/4507/envelope/"));
        assertThat(dsn.publicKey()).isEqualTo("abc123");
    }

    @Test
    void shouldKeepPortAndPathAndDropALegacySecret() {
        // WHEN
        final SentryDsn dsn = SentryDsn.parse("http://key:secret@errors.example.com:8000/glitchtip/7/");

        // THEN
        assertThat(dsn.envelopeEndpoint()).isEqualTo(URI.create("http://errors.example.com:8000/glitchtip/api/7/envelope/"));
        assertThat(dsn.publicKey()).isEqualTo("key");
        assertThat(dsn.toString()).as("no key in logs").doesNotContain("key@").doesNotContain("secret");
    }

    @ParameterizedTest
    @ValueSource(strings = {"errors.example.com/1", "https://errors.example.com/1", "https://key@errors.example.com",
        "ftp://key@errors.example.com/1"})
    void shouldRejectWhatIsNotADsn(final String dsn) {
        assertThatIllegalArgumentException().isThrownBy(() -> SentryDsn.parse(dsn));
    }
}
