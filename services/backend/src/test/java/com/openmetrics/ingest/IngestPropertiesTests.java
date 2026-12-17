package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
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
        assertThat(properties.keyCacheTtl()).as("key cache lifetime").isEqualTo(Duration.ofMinutes(1));
        assertThat(properties.keyCacheMaxSize()).as("key cache size").isEqualTo(10_000);
        assertThat(properties.trustedProxies()).as("trusted proxies").isEmpty();
        assertThat(properties.rateLimitWindow()).as("rate-limit window").isEqualTo(Duration.ofSeconds(10));
        assertThat(properties.rateLimitPerClient()).as("per client").isEqualTo(50);
        assertThat(properties.rateLimitPerKey()).as("per key").isEqualTo(1000);
        assertThat(properties.rateLimitMaxEntries()).as("tracked clients and keys").isEqualTo(100_000);
    }

    @Test
    void shouldBindEverySetting() {
        // WHEN
        final IngestProperties properties = bind(Map.of(
                "openmetrics.ingest.browser-body-max-size", "16KB",
                "openmetrics.ingest.max-concurrent-requests", "8",
                "openmetrics.ingest.retry-after", "5s",
                "openmetrics.ingest.cors-max-age", "10m",
                "openmetrics.ingest.key-cache-ttl", "30s",
                "openmetrics.ingest.key-cache-max-size", "500",
                "openmetrics.ingest.trusted-proxies", "10.0.0.0/8, fc00::/7",
                "openmetrics.ingest.rate-limit-window", "1m",
                "openmetrics.ingest.rate-limit-per-client", "20",
                "openmetrics.ingest.rate-limit-per-key", "200"));

        // THEN
        assertThat(properties).isEqualTo(new IngestProperties(DataSize.ofKilobytes(16), 8, Duration.ofSeconds(5),
                Duration.ofMinutes(10), Duration.ofSeconds(30), 500, List.of("10.0.0.0/8", "fc00::/7"),
                Duration.ofMinutes(1), 20, 200, 100_000));
    }

    @ParameterizedTest
    @CsvSource({
        "browser-body-max-size, 0B",
        "browser-body-max-size, 4GB",
        "max-concurrent-requests, 0",
        "retry-after, 500ms",
        "cors-max-age, -1s",
        "key-cache-ttl, 0s",
        "key-cache-ttl, 2h",
        "key-cache-max-size, 0",
        "trusted-proxies, proxy.example.com",
        "trusted-proxies, 10.0.0.0/33",
        "trusted-proxies, 10.0.0.0/x",
        "rate-limit-window, 0s",
        "rate-limit-window, 2h",
        "rate-limit-per-client, 0",
        "rate-limit-per-key, 0",
        "rate-limit-max-entries, 0"
    })
    void shouldRejectInvalidSettings(final String name, final String value) {
        // GIVEN
        final Map<String, String> values = Map.of("openmetrics.ingest." + name, value);

        // WHEN / THEN
        assertThatThrownBy(() -> bind(values)).as("%s=%s", name, value).isInstanceOf(BindException.class);
    }
}
