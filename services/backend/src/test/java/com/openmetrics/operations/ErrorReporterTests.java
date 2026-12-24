package com.openmetrics.operations;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The reporter against a local stand-in for a Sentry-compatible service. */
class ErrorReporterTests {

    /** One request the stand-in received. */
    record Received(String path, Map<String, List<String>> headers, String body) {

        JsonNode event() {
            return JsonMapper.builder().build().readTree(body.split("\n")[2]);
        }
    }

    private final BlockingQueue<Received> received = new LinkedBlockingQueue<>();

    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            received.add(new Received(exchange.getRequestURI().getPath(), exchange.getRequestHeaders(),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private ErrorReporter reporter(final String dsn) {
        return new ErrorReporter(new OperationsProperties(dsn, "production", "abc1234", Duration.ofMinutes(5), 100, 0.01,
                0.1, 0.05, 0.85));
    }

    private String dsn() {
        return "http://public-key@127.0.0.1:" + server.getAddress().getPort() + "/42";
    }

    @Test
    void shouldSendAnErrorAsAnEnvelopeWithTheExceptionChainAndNoPersonalData() throws InterruptedException {
        // GIVEN
        final ErrorReporter reporter = reporter(dsn());
        final Exception exception = new IllegalStateException("Write for 203.0.113.7 failed",
                new java.io.UncheckedIOException(new IOException("Connection reset by ada@example.org")));

        // WHEN
        reporter.reportError("com.openmetrics.ingest.ClickHouseEventWriter", "Insert failed for 2001:db8::1", exception,
                "req-123");

        // THEN
        final Received request = received.poll(5, TimeUnit.SECONDS);
        assertThat(request).as("an envelope arrived").isNotNull();
        assertThat(request.path()).isEqualTo("/api/42/envelope/");
        assertThat(request.headers().get("X-sentry-auth").getFirst()).contains("sentry_key=public-key");
        assertThat(request.headers().get("Content-type").getFirst()).isEqualTo("application/x-sentry-envelope");
        final String[] lines = request.body().split("\n");
        assertThat(lines).hasSize(3);
        final JsonNode event = request.event();
        assertThat(lines[0]).contains(event.get("event_id").asString());
        assertThat(event.get("level").asString()).isEqualTo("error");
        assertThat(event.get("environment").asString()).isEqualTo("production");
        assertThat(event.get("release").asString()).isEqualTo("abc1234");
        assertThat(event.get("logger").asString()).isEqualTo("com.openmetrics.ingest.ClickHouseEventWriter");
        assertThat(event.get("message").get("formatted").asString()).isEqualTo("Insert failed for [ip]");
        assertThat(event.get("tags").get("request_id").asString()).isEqualTo("req-123");
        assertThat(event.get("tags").get("service").asString()).isEqualTo("backend");
        final JsonNode values = event.get("exception").get("values");
        assertThat(values).hasSize(3);
        assertThat(values.get(0).get("type").asString()).as("root cause first").isEqualTo("IOException");
        assertThat(values.get(0).get("value").asString()).isEqualTo("Connection reset by [email]");
        assertThat(values.get(2).get("type").asString()).isEqualTo("IllegalStateException");
        assertThat(values.get(2).get("value").asString()).isEqualTo("Write for [ip] failed");
        final JsonNode frames = values.get(2).get("stacktrace").get("frames");
        assertThat(frames.get(frames.size() - 1).get("function").asString())
                .as("the newest frame last").isEqualTo("shouldSendAnErrorAsAnEnvelopeWithTheExceptionChainAndNoPersonalData");
        assertThat(frames.get(frames.size() - 1).get("in_app").asBoolean()).isTrue();
        assertThat(event.has("user")).isFalse();
        assertThat(event.has("request")).isFalse();
        assertThat(event.has("server_name")).isFalse();
        assertThat(request.body()).doesNotContain("203.0.113.7", "2001:db8::1", "ada@example.org");
    }

    @Test
    void shouldGroupAnAlertByItsName() throws InterruptedException {
        // WHEN
        reporter(dsn()).reportAlert("disk_usage", "91.0 % of the disk is in use", Map.of("used", 0.91));

        // THEN
        final JsonNode event = received.poll(5, TimeUnit.SECONDS).event();
        assertThat(event.get("level").asString()).isEqualTo("warning");
        assertThat(event.get("tags").get("alert").asString()).isEqualTo("disk_usage");
        assertThat(event.get("fingerprint").toString()).isEqualTo("[\"alert\",\"disk_usage\"]");
        assertThat(event.get("extra").get("used").asDouble()).isEqualTo(0.91);
    }

    @Test
    void shouldSendNothingWithoutADsn() throws InterruptedException {
        // GIVEN
        final ErrorReporter reporter = reporter("");

        // WHEN
        reporter.reportError("logger", "message", new IllegalStateException(), null);

        // THEN
        assertThat(reporter.enabled()).isFalse();
        assertThat(received.poll(500, TimeUnit.MILLISECONDS)).isNull();
    }

    @Test
    void shouldDropEventsBeyondTheRateLimit() throws InterruptedException {
        // GIVEN
        final ErrorReporter reporter = reporter(dsn());

        // WHEN
        for (int i = 0; i < ErrorReporter.MAX_EVENTS_PER_MINUTE + 10; i++) {
            reporter.reportError("logger", "error " + i, null, null);
        }
        reporter.close();

        // THEN
        assertThat(received).hasSize(ErrorReporter.MAX_EVENTS_PER_MINUTE);
    }

    @Test
    void shouldNotFailWhenTheServiceIsUnreachable() {
        // GIVEN
        final int port = server.getAddress().getPort();
        server.stop(0);
        final ErrorReporter reporter = reporter("http://key@127.0.0.1:" + port + "/1");

        // WHEN
        reporter.reportError("logger", "message", null, null);
        reporter.close();

        // THEN
        assertThat(received).isEmpty();
    }
}
