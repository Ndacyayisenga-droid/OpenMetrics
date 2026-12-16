package com.openelements.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.util.unit.DataSize;

class IngestPropertiesTests {

    private static IngestProperties bind(final Map<String, String> values) {
        final Binder binder = new Binder(new MapConfigurationPropertySource(values));
        return binder.bindOrCreate("openmetrics.ingest", IngestProperties.class);
    }

    @Test
    void shouldDefaultToTheProtocolLimits() {
        // WHEN
        final IngestProperties properties = bind(Map.of());

        // THEN
        assertThat(properties.browserBodyMaxSize()).as("browser body limit").isEqualTo(DataSize.ofBytes(32_768));
        assertThat(properties.maxConcurrentRequests()).as("bulkhead").isEqualTo(64);
        assertThat(properties.retryAfter()).as("Retry-After").isEqualTo(Duration.ofSeconds(1));
        assertThat(properties.corsMaxAge()).as("preflight cache").isEqualTo(Duration.ofDays(1));
    }

    @Test
    void shouldBindEverySetting() {
        // WHEN
        final IngestProperties properties = bind(Map.of(
                "openmetrics.ingest.browser-body-max-size", "16KB",
                "openmetrics.ingest.max-concurrent-requests", "8",
                "openmetrics.ingest.retry-after", "5s",
                "openmetrics.ingest.cors-max-age", "10m"));

        // THEN
        assertThat(properties).isEqualTo(new IngestProperties(DataSize.ofKilobytes(16), 8, Duration.ofSeconds(5),
                Duration.ofMinutes(10)));
    }

    @ParameterizedTest
    @CsvSource({
        "browser-body-max-size, 0B",
        "browser-body-max-size, 4GB",
        "max-concurrent-requests, 0",
        "retry-after, 500ms",
        "cors-max-age, -1s"
    })
    void shouldRejectInvalidSettings(final String name, final String value) {
        // GIVEN
        final Map<String, String> values = Map.of("openmetrics.ingest." + name, value);

        // WHEN / THEN
        assertThatThrownBy(() -> bind(values)).as("%s=%s", name, value).isInstanceOf(BindException.class);
    }
}
