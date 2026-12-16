package com.openelements.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.util.unit.DataSize;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link TrackingController} without HTTP: the bulkhead refuses requests over the limit instead of queueing them, and
 * only valid events reach the {@link EventWriter}.
 */
class TrackingControllerTests {

    private static final String BODY = """
            {"events":[{"event_id":"0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e","name":"signup"}]}""";

    /** A writer that holds every request until released, so requests stay in flight. */
    private static final class BlockingWriter implements EventWriter {

        private final CountDownLatch entered = new CountDownLatch(1);

        private final CountDownLatch release = new CountDownLatch(1);

        @Override
        public void write(final List<ValidatedEvent> events) {
            entered.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static MockHttpServletRequest request() {
        final MockHttpServletRequest request = new MockHttpServletRequest("POST", TrackingController.PATH);
        request.setContentType("text/plain");
        request.setContent(BODY.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    @Test
    void shouldRefuseRequestsOverTheConcurrencyLimitWith503AndRetryAfter() throws Exception {
        // GIVEN: one request at a time, and one in flight
        final BlockingWriter writer = new BlockingWriter();
        final TrackingController controller = new TrackingController(writer, JsonMapper.builder().build(),
                new IngestProperties(DataSize.ofKilobytes(32), 1, Duration.ofSeconds(2), Duration.ofDays(1)));
        final CompletableFuture<ResponseEntity<?>> first =
                CompletableFuture.supplyAsync(() -> call(controller));
        assertThat(writer.entered.await(10, TimeUnit.SECONDS)).as("first request in flight").isTrue();

        // WHEN
        final ResponseEntity<?> second = call(controller);
        writer.release.countDown();

        // THEN
        assertThat(second.getStatusCode().value()).as("second request").isEqualTo(503);
        assertThat(second.getHeaders().getFirst("Retry-After")).as("Retry-After").isEqualTo("2");
        assertThat(((ProblemDetail) second.getBody()).getProperties()).containsEntry("code", "service_unavailable");
        assertThat(first.get(10, TimeUnit.SECONDS).getStatusCode().value()).as("first request").isEqualTo(202);
        assertThat(call(controller).getStatusCode().value()).as("a request after the first finished")
                .isEqualTo(202);
    }

    @Test
    void shouldFreeTheSlotWhenARequestIsRefused() {
        // GIVEN
        final TrackingController controller = new TrackingController(events -> { }, JsonMapper.builder().build(),
                new IngestProperties(DataSize.ofKilobytes(32), 1, Duration.ofSeconds(1), Duration.ofDays(1)));
        final MockHttpServletRequest invalid = request();
        invalid.setContent("{".getBytes(StandardCharsets.UTF_8));

        // WHEN
        final int refused = call(controller, invalid).getStatusCode().value();
        final int next = call(controller).getStatusCode().value();

        // THEN
        assertThat(refused).as("invalid JSON").isEqualTo(400);
        assertThat(next).as("the next request").isEqualTo(202);
    }

    @Test
    void shouldPassOnlyTheValidEventsToTheWriterTyped() {
        // GIVEN
        final List<ValidatedEvent> written = new ArrayList<>();
        final TrackingController controller = new TrackingController(written::addAll, JsonMapper.builder().build(),
                new IngestProperties(DataSize.ofKilobytes(32), 1, Duration.ofSeconds(1), Duration.ofDays(1)));
        final MockHttpServletRequest request = request();
        request.setContent("""
                {"events":[
                 {"event_id":"0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e","name":"purchase","url":"https://shop.example.com/",
                  "revenue":{"amount":"49.90","currency":"EUR"},"properties":{"cart":{"items":3,"coupon":"WINTER"}}},
                 {"event_id":"0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5f","name":"bad name"}]}"""
                .getBytes(StandardCharsets.UTF_8));

        // WHEN
        final int status = call(controller, request).getStatusCode().value();

        // THEN
        assertThat(status).as("status").isEqualTo(202);
        assertThat(written).as("written events").singleElement().satisfies(event -> {
            assertThat(event.eventId()).as("event_id")
                    .isEqualTo(UUID.fromString("0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e"));
            assertThat(event.revenue()).as("revenue")
                    .isEqualTo(new ValidatedEvent.Revenue(new BigDecimal("49.90"), "EUR"));
            assertThat(event.properties().numbers()).as("numbers").containsExactly(Map.entry("cart.items", 3.0));
            assertThat(event.properties().strings()).as("strings")
                    .containsExactly(Map.entry("cart.coupon", "WINTER"));
        });
    }

    @Test
    void shouldWriteNothingWhenNoEventIsValid() {
        // GIVEN
        final List<ValidatedEvent> written = new ArrayList<>();
        final TrackingController controller = new TrackingController(written::addAll, JsonMapper.builder().build(),
                new IngestProperties(DataSize.ofKilobytes(32), 1, Duration.ofSeconds(1), Duration.ofDays(1)));
        final MockHttpServletRequest request = request();
        request.setContent("{\"events\":[{\"name\":\"signup\"}]}".getBytes(StandardCharsets.UTF_8));

        // WHEN
        final int status = call(controller, request).getStatusCode().value();

        // THEN
        assertThat(status).as("status").isEqualTo(422);
        assertThat(written).as("written events").isEmpty();
    }

    private static ResponseEntity<?> call(final TrackingController controller) {
        return call(controller, request());
    }

    private static ResponseEntity<?> call(final TrackingController controller, final MockHttpServletRequest request) {
        try {
            return controller.events(request, "om_pk_test", null);
        } catch (final IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
