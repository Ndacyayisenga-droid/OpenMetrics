package com.openmetrics.operations;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import com.openmetrics.RequestIds;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.logging.logback.StructuredLogEncoder;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Production's log lines (LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs in docker-compose.prod-app.yml, docs/operations.md,
 * "Logs"): Spring Boot's ECS encoder, as the console appender uses it, writes one JSON object per line with the
 * level, the service, the request ID and the stack trace.
 *
 * <p>A unit test because Spring Boot sets up Logback once per JVM: in the integration tests the first application
 * context decides the format for all of them.
 */
class StructuredLogsTests {

    @Test
    void shouldWriteOneJsonObjectPerLineWithTheRequestIdAndTheStackTrace() {
        // GIVEN
        final LoggerContext context = new LoggerContext();
        context.putObject(Environment.class.getName(),
                new MockEnvironment().withProperty("spring.application.name", "openmetrics-backend"));
        final StructuredLogEncoder encoder = new StructuredLogEncoder();
        encoder.setFormat("ecs");
        encoder.setContext(context);
        encoder.start();
        final Logger logger = context.getLogger("com.openmetrics.Example");
        final LoggingEvent event = new LoggingEvent(Logger.class.getName(), logger, Level.ERROR, "Loading failed",
                new IllegalStateException("broken"), null);
        event.setMDCPropertyMap(Map.of(RequestIds.MDC_KEY, "req-123"));

        // WHEN
        final String line = new String(encoder.encode(event), StandardCharsets.UTF_8);

        // THEN
        assertThat(line.lines().toList()).as("one line").hasSize(1);
        final JsonNode json = JsonMapper.builder().build().readTree(line);
        assertThat(json.path("message").asString()).isEqualTo("Loading failed");
        assertThat(json.path("log").path("level").asString()).isEqualTo("ERROR");
        assertThat(json.path("log").path("logger").asString()).isEqualTo("com.openmetrics.Example");
        assertThat(json.path("service").path("name").asString()).isEqualTo("openmetrics-backend");
        assertThat(json.path(RequestIds.MDC_KEY).asString()).isEqualTo("req-123");
        assertThat(json.path("error").path("type").asString()).isEqualTo(IllegalStateException.class.getName());
        assertThat(json.path("error").path("stack_trace").asString()).contains("IllegalStateException: broken");
        assertThat(List.of("@timestamp", "ecs")).allSatisfy(field -> assertThat(json.has(field)).as(field).isTrue());
    }
}
