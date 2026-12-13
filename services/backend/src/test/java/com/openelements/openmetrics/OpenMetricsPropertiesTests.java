package com.openelements.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class OpenMetricsPropertiesTests {

    private static OpenMetricsProperties bind(final Map<String, String> values) {
        final Binder binder = new Binder(new MapConfigurationPropertySource(values));
        return binder.bindOrCreate("openmetrics", OpenMetricsProperties.class);
    }

    @Test
    void shouldDefaultToRoleAll() {
        // WHEN
        final OpenMetricsProperties properties = bind(Map.of());

        // THEN
        assertThat(properties.role()).as("role without configuration").isEqualTo(Role.ALL);
    }

    @ParameterizedTest
    @CsvSource({"all, ALL", "app, APP", "ingest, INGEST", "worker, WORKER", "INGEST, INGEST"})
    void shouldBindEachRole(final String value, final Role expected) {
        // WHEN
        final OpenMetricsProperties properties = bind(Map.of("openmetrics.role", value));

        // THEN
        assertThat(properties.role()).as("role for '%s'", value).isEqualTo(expected);
    }

    @Test
    void shouldRejectAnUnknownRole() {
        // GIVEN
        final Map<String, String> values = Map.of("openmetrics.role", "dashboard");

        // WHEN / THEN
        assertThatThrownBy(() -> bind(values))
                .as("binding an unknown role")
                .isInstanceOf(BindException.class);
    }

    @Test
    void shouldRejectANullRole() {
        // WHEN / THEN
        assertThatThrownBy(() -> new OpenMetricsProperties(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("role must not be null");
    }
}
