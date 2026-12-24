package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class ClickHousePropertiesTests {

    private static ClickHouseProperties bind(final Map<String, String> extra) {
        final Map<String, String> values = new HashMap<>(Map.of("openmetrics.clickhouse.url",
                "jdbc:clickhouse://localhost:8123/openmetrics", "openmetrics.clickhouse.username", "openmetrics",
                "openmetrics.clickhouse.password", "secret"));
        values.putAll(extra);
        return new Binder(new MapConfigurationPropertySource(values))
                .bindOrCreate("openmetrics.clickhouse", ClickHouseProperties.class);
    }

    @Test
    void shouldWaitTenSecondsByDefault() {
        assertThat(bind(Map.of()).timeout()).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    void shouldBindTheTimeout() {
        assertThat(bind(Map.of("openmetrics.clickhouse.timeout", "2s")).timeout()).isEqualTo(Duration.ofSeconds(2));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0s", "-1s"})
    void shouldRejectATimeoutThatIsNotPositive(final String timeout) {
        assertThatThrownBy(() -> bind(Map.of("openmetrics.clickhouse.timeout", timeout)))
                .isInstanceOf(BindException.class)
                .rootCause().hasMessage("timeout must be positive");
    }

    @Test
    void shouldHaveRoomForTheIngestionBulkheadByDefault() {
        // The bulkhead lets 64 tracking requests in at once (openmetrics.ingest.max-concurrent-requests).
        assertThat(bind(Map.of()).maxPoolSize()).isEqualTo(80).isGreaterThan(64);
    }

    @Test
    void shouldBindTheMaxPoolSize() {
        assertThat(bind(Map.of("openmetrics.clickhouse.max-pool-size", "120")).maxPoolSize()).isEqualTo(120);
    }

    @Test
    void shouldRejectAPoolWithoutConnections() {
        assertThatThrownBy(() -> bind(Map.of("openmetrics.clickhouse.max-pool-size", "0")))
                .isInstanceOf(BindException.class)
                .rootCause().hasMessage("maxPoolSize must be positive");
    }

    @Test
    void shouldLeaveThePasswordOutOfToString() {
        assertThat(bind(Map.of()).toString()).contains("timeout=PT10S").doesNotContain("secret");
    }
}
