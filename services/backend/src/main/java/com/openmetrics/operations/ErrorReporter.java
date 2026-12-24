package com.openmetrics.operations;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Sends errors and alerts to a Sentry-compatible service (Sentry, GlitchTip, ...) as envelopes
 * ({@code POST <dsn host>/api/<project>/envelope/}), when {@link OperationsProperties#errorTrackingDsn()} is set.
 *
 * <p>An event holds the logger, the scrubbed message ({@link Scrubber}), the exception chain with its stack frames,
 * the request ID, the environment and the release. It never holds a request, headers, cookies, a user or an IP
 * address (docs/ARCHITECTURE.md section 15.2); the service sees only this server's address.
 *
 * <p>Sending never blocks the caller: events wait in a queue of {@value #QUEUE_SIZE} for one sender thread, and are
 * dropped when it is full or when more than {@value #MAX_EVENTS_PER_MINUTE} were sent in the last minute, so an error
 * storm cannot slow the service down or flood the error tracker. A failed send is logged as a warning (which is not
 * reported again) and not retried.
 */
@Component
class ErrorReporter implements AutoCloseable {

    static final int QUEUE_SIZE = 100;

    static final int MAX_EVENTS_PER_MINUTE = 30;

    private static final int MAX_FRAMES = 50;

    private static final Logger LOG = LoggerFactory.getLogger(ErrorReporter.class);

    private final @Nullable SentryDsn dsn;

    private final OperationsProperties properties;

    private final Consumer<HttpRequest> transport;

    private final Clock clock;

    private final ThreadPoolExecutor sender;

    private final JsonMapper json = JsonMapper.builder().build();

    private final List<Instant> recent = new ArrayList<>();

    @Autowired
    ErrorReporter(final OperationsProperties properties) {
        this(properties, httpTransport(), Clock.systemUTC());
    }

    ErrorReporter(final OperationsProperties properties, final Consumer<HttpRequest> transport, final Clock clock) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.transport = Objects.requireNonNull(transport, "transport must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.dsn = properties.errorTrackingDsn().isBlank() ? null : SentryDsn.parse(properties.errorTrackingDsn());
        this.sender = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(QUEUE_SIZE),
                runnable -> {
                    final Thread thread = new Thread(runnable, "error-tracking");
                    thread.setDaemon(true);
                    return thread;
                }, new ThreadPoolExecutor.DiscardPolicy());
    }

    /**
     * Returns whether a DSN is set.
     *
     * @return whether events are sent
     */
    boolean enabled() {
        return dsn != null;
    }

    /**
     * Reports an error.
     *
     * @param logger the logger that logged it
     * @param message the log message
     * @param throwable the exception, if any
     * @param requestId the request it happened in, if any
     */
    void reportError(final String logger, final String message, final @Nullable Throwable throwable,
            final @Nullable String requestId) {
        Objects.requireNonNull(logger, "logger must not be null");
        Objects.requireNonNull(message, "message must not be null");
        final ObjectNode event = event("error", logger, message);
        if (throwable != null) {
            event.putObject("exception").set("values", exceptions(throwable));
        }
        if (requestId != null) {
            tags(event).put("request_id", requestId);
        }
        send(event);
    }

    /**
     * Reports an alert: a warning grouped by its name, so the error tracker notifies once per alert and counts the
     * repeats.
     *
     * @param name the alert, for example {@code tracking_unavailable}
     * @param message what is wrong, with the measured value and the threshold
     * @param data the measured values
     */
    void reportAlert(final String name, final String message, final Map<String, Object> data) {
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(message, "message must not be null");
        Objects.requireNonNull(data, "data must not be null");
        final ObjectNode event = event("warning", OperationalAlerts.class.getName(), message);
        tags(event).put("alert", name);
        event.putArray("fingerprint").add("alert").add(name);
        final ObjectNode extra = event.putObject("extra");
        data.forEach((key, value) -> extra.putPOJO(key, value));
        send(event);
    }

    private ObjectNode event(final String level, final String logger, final String message) {
        final ObjectNode event = json.createObjectNode();
        event.put("event_id", UUID.randomUUID().toString().replace("-", ""));
        event.put("timestamp", clock.instant().toString());
        event.put("platform", "java");
        event.put("level", level);
        event.put("logger", logger);
        event.putObject("message").put("formatted", Scrubber.scrub(message));
        event.put("environment", properties.environment());
        if (!properties.release().isBlank()) {
            event.put("release", properties.release());
        }
        event.putObject("sdk").put("name", "openmetrics.backend").put("version", "1");
        // The web app reports to the same project with service=web.
        event.putObject("tags").put("service", "backend");
        return event;
    }

    private static ObjectNode tags(final ObjectNode event) {
        return (ObjectNode) event.get("tags");
    }

    /** The exception chain, the root cause first, as Sentry expects. */
    private ArrayNode exceptions(final Throwable throwable) {
        final List<Throwable> chain = new ArrayList<>();
        for (Throwable cause = throwable; cause != null && !chain.contains(cause) && chain.size() < 10;
                cause = cause.getCause()) {
            chain.add(cause);
        }
        Collections.reverse(chain);
        final ArrayNode values = json.createArrayNode();
        for (final Throwable cause : chain) {
            final ObjectNode value = values.addObject();
            value.put("type", cause.getClass().getSimpleName());
            value.put("module", cause.getClass().getPackageName());
            value.put("value", Scrubber.scrub(Objects.requireNonNullElse(cause.getMessage(), "")));
            final ArrayNode frames = value.putObject("stacktrace").putArray("frames");
            final StackTraceElement[] trace = cause.getStackTrace();
            // Sentry wants the oldest frame first; the newest MAX_FRAMES are kept.
            for (int index = Math.min(trace.length, MAX_FRAMES) - 1; index >= 0; index--) {
                final StackTraceElement element = trace[index];
                frames.addObject()
                        .put("module", element.getClassName())
                        .put("function", element.getMethodName())
                        .put("filename", Objects.requireNonNullElse(element.getFileName(), "?"))
                        .put("lineno", Math.max(element.getLineNumber(), 0))
                        .put("in_app", element.getClassName().startsWith("com.openmetrics."));
            }
        }
        return values;
    }

    private void send(final ObjectNode event) {
        if (dsn == null || !withinRateLimit()) {
            return;
        }
        final byte[] payload = json.writeValueAsBytes(event);
        final String envelope = json.createObjectNode()
                .put("event_id", event.get("event_id").asString())
                .put("sent_at", clock.instant().toString()) + "\n"
                + json.createObjectNode().put("type", "event").put("length", payload.length) + "\n"
                + new String(payload, StandardCharsets.UTF_8) + "\n";
        final HttpRequest request = HttpRequest.newBuilder(dsn.envelopeEndpoint())
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/x-sentry-envelope")
                .header("X-Sentry-Auth", "Sentry sentry_version=7, sentry_client=openmetrics.backend/1, sentry_key="
                        + dsn.publicKey())
                .POST(HttpRequest.BodyPublishers.ofString(envelope, StandardCharsets.UTF_8))
                .build();
        sender.execute(() -> transport.accept(request));
    }

    private boolean withinRateLimit() {
        final Instant now = clock.instant();
        synchronized (recent) {
            recent.removeIf(sent -> sent.isBefore(now.minus(Duration.ofMinutes(1))));
            if (recent.size() >= MAX_EVENTS_PER_MINUTE) {
                return false;
            }
            recent.add(now);
            return true;
        }
    }

    private static Consumer<HttpRequest> httpTransport() {
        final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        return request -> {
            try {
                final HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
                if (response.statusCode() >= 300) {
                    LOG.warn("Error tracking answered {}; the event was dropped", response.statusCode());
                }
            } catch (final IOException exception) {
                LOG.warn("Error tracking could not be reached; the event was dropped: {}", exception.toString());
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        };
    }

    /**
     * Waits up to five seconds for queued events to be sent.
     */
    @Override
    public void close() {
        sender.shutdown();
        try {
            if (!sender.awaitTermination(5, TimeUnit.SECONDS)) {
                sender.shutdownNow();
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            sender.shutdownNow();
        }
    }
}
