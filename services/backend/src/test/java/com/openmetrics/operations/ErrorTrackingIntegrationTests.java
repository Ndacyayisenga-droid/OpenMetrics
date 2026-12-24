package com.openmetrics.operations;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Issue #78's acceptance check: a test exception from {@code POST /actuator/errortracking} arrives at the
 * Sentry-compatible service, without IP addresses or headers, while the request that caused it carried both. The
 * logs do not get them either (the format of the log lines is checked in {@link StructuredLogsTests}).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class ErrorTrackingIntegrationTests extends AbstractIntegrationTest {

    private static final BlockingQueue<String> ENVELOPES = new LinkedBlockingQueue<>();

    private static final HttpServer TRACKER = start();

    private static HttpServer start() {
        try {
            final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/7/envelope/", exchange -> {
                ENVELOPES.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    @DynamicPropertySource
    static void errorTracking(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.operations.error-tracking-dsn",
                () -> "http://test-key@127.0.0.1:" + TRACKER.getAddress().getPort() + "/7");
        registry.add("openmetrics.operations.environment", () -> "integration-test");
        // As in production (docker-compose.prod-app.yml); the default exposes health only.
        registry.add("management.endpoints.web.exposure.include", () -> "health,metrics,errortracking");
        // The backend trusts X-Forwarded-For from the test client, as from Caddy in production.
        registry.add("openmetrics.ingest.trusted-proxies", () -> "127.0.0.1/32");
    }

    @AfterAll
    static void stopTracker() {
        TRACKER.stop(0);
    }

    @LocalServerPort
    private int port;

    @Test
    void shouldReportATestExceptionWithoutIpAddressesOrHeaders(final CapturedOutput output)
            throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/actuator/errortracking"))
                .header("X-Forwarded-For", "203.0.113.99")
                .header("User-Agent", "Mozilla/5.0 (secret-user-agent)")
                .header("Cookie", "session=secret-cookie")
                .header("Authorization", "Bearer secret-token")
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());

        // THEN
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"enabled\":true");
        final String envelope = ENVELOPES.poll(10, TimeUnit.SECONDS);
        assertThat(envelope).as("the test exception arrived").isNotNull();
        assertThat(envelope)
                .contains("This is a test exception from /actuator/errortracking", "IllegalStateException",
                        "\"environment\":\"integration-test\"", "\"request_id\":")
                .doesNotContain("203.0.113.99", "127.0.0.1", "secret-user-agent", "secret-cookie", "secret-token",
                        "\"user\"", "\"request\"", "headers");
        assertThat(output.getAll())
                .contains("Error tracking test")
                .doesNotContain("203.0.113.99", "secret-user-agent", "secret-cookie", "secret-token");
    }
}
