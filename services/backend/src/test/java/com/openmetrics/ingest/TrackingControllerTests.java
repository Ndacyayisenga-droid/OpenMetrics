package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.github.benmanes.caffeine.cache.Ticker;
import com.openmetrics.keys.ApiKeyAuthenticator;
import com.openmetrics.sites.trackingkeys.ResolvedTrackingKey;
import com.openmetrics.sites.trackingkeys.PersonalDataGuard;
import com.openmetrics.sites.trackingkeys.ValidationMode;
import com.openmetrics.usage.quotas.QuotaLookup;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.ProblemDetail;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.util.unit.DataSize;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link TrackingController} without HTTP: the bulkhead refuses requests over the limit instead of queueing them, only
 * valid events reach the {@link EventWriter}, with the site and environment of the key, and a failed key lookup is
 * answered with {@code 503}. Keys, origins and hostnames over HTTP: {@code TrackingEndpointIntegrationTests}.
 */
class TrackingControllerTests {

    private static final String KEY = "om_pk_0123456789abcdef";

    private static final ResolvedTrackingKey SITE = new ResolvedTrackingKey(
            UUID.fromString("0193b9e2-0000-7000-8000-000000000001"),
            UUID.fromString("0193b9e2-0000-7000-8000-000000000002"),
            UUID.fromString("0193b9e2-0000-7000-8000-000000000003"), "production", Set.of("shop.example.com"),
            "Europe/Berlin", ValidationMode.OFF, PersonalDataGuard.WARN);

    private static IngestProperties properties(final int maxConcurrentRequests, final Duration retryAfter) {
        return TestIngestProperties.of("max-concurrent-requests", Integer.toString(maxConcurrentRequests),
                "retry-after", retryAfter.toSeconds() + "s");
    }

    private static TrackingController controller(final EventWriter writer, final IngestProperties properties,
            final Function<String, Optional<ResolvedTrackingKey>> lookup, final VisitorIds.Salts salts,
            final ObservedProperties catalogue) {
        return new TrackingController(writer, new TrackingKeyCache(lookup, properties, Ticker.systemTicker()),
                new RateLimiter(properties), new ClientAddresses(properties),
                new EventEnricher(UserAgentsTests.USER_AGENTS, new Locations(""), new VisitorIds(salts)),
                new RecentEvents(new SimpleMeterRegistry()), catalogue,
                new SchemaValidation(key -> Optional.empty(), properties, Ticker.systemTicker()),
                (source, receivedAt, diagnostics) -> { }, new IngestCounts(new JdbcTemplate(), new SimpleMeterRegistry()),
                JsonMapper.builder().build(), properties,
                // Browser requests only: the API key checks are covered by ServerTrackingIntegrationTests and
                // ProxyTrackingIntegrationTests.
                Mockito.mock(ApiKeyAuthenticator.class),
                new ProxyKeyCache(secret -> Optional.empty(), properties, Ticker.systemTicker()), Clock.systemUTC(),
                Mockito.mock(QuotaLookup.class));
    }

    private static TrackingController controller(final EventWriter writer, final IngestProperties properties,
            final Function<String, Optional<ResolvedTrackingKey>> lookup, final VisitorIds.Salts salts) {
        return controller(writer, properties, lookup, salts, ObservedPropertiesTests.catalogue(Set.of(), Set.of()));
    }

    private static TrackingController controller(final EventWriter writer, final IngestProperties properties,
            final Function<String, Optional<ResolvedTrackingKey>> lookup) {
        return controller(writer, properties, lookup, VisitorIdsTests::salt);
    }

    private static TrackingController controller(final EventWriter writer, final IngestProperties properties) {
        return controller(writer, properties, key -> KEY.equals(key) ? Optional.of(SITE) : Optional.empty());
    }

    private static TrackingController controller(final EventWriter writer) {
        return controller(writer, properties(1, Duration.ofSeconds(1)));
    }

    private static final String BODY = """
            {"events":[{"event_id":"0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e","name":"signup"}]}""";

    /** A writer that holds every request until released, so requests stay in flight. */
    private static final class BlockingWriter implements EventWriter {

        private final CountDownLatch entered = new CountDownLatch(1);

        private final CountDownLatch release = new CountDownLatch(1);

        @Override
        public void write(final EventSource source, final List<EnrichedEvent> events) {
            entered.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            DNT,     1,   true
            Sec-GPC, 1,   true
            DNT,     ' 1', true
            DNT,     0,   false
            Sec-GPC, 0,   false
            DNT,     yes, false
            X-Other, 1,   false
            """)
    void shouldRecognizeDoNotTrackAndGpcHeaders(final String header, final String value, final boolean signal) {
        // GIVEN
        final MockHttpServletRequest request = request();
        request.addHeader(header, value);

        // WHEN
        final boolean recognized = TrackingController.privacySignal(request);

        // THEN
        assertThat(recognized).as("signal of %s: '%s'", header, value).isEqualTo(signal);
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
        final TrackingController controller = controller(writer, properties(1, Duration.ofSeconds(2)));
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
        final TrackingController controller = controller((source, events) -> { });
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
        final TrackingController controller = controller(
                (source, events) -> events.forEach(enriched -> written.add(enriched.event())));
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
        final TrackingController controller = controller(
                (source, events) -> events.forEach(enriched -> written.add(enriched.event())));
        final MockHttpServletRequest request = request();
        request.setContent("{\"events\":[{\"name\":\"signup\"}]}".getBytes(StandardCharsets.UTF_8));

        // WHEN
        final int status = call(controller, request).getStatusCode().value();

        // THEN
        assertThat(status).as("status").isEqualTo(422);
        assertThat(written).as("written events").isEmpty();
    }

    @Test
    void shouldWriteTheEventsWithTheSiteAndEnvironmentOfTheKey() {
        // GIVEN
        final List<EventSource> sources = new ArrayList<>();
        final TrackingController controller = controller((source, events) -> sources.add(source));

        // WHEN
        final int status = call(controller).getStatusCode().value();

        // THEN
        assertThat(status).as("status").isEqualTo(202);
        assertThat(sources).as("sources").containsExactly(new EventSource(SITE.organizationId(), SITE.siteId(),
                SITE.environmentId(), "production", "Europe/Berlin"));
    }

    @Test
    void shouldRefuseAKeyThatDoesNotWorkWithoutWriting() throws IOException {
        // GIVEN
        final List<ValidatedEvent> written = new ArrayList<>();
        final TrackingController controller = controller(
                (source, events) -> events.forEach(enriched -> written.add(enriched.event())));

        // WHEN
        final ResponseEntity<?> response = controller.events(request(), "om_pk_ffffffffffffffff", null);

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(401);
        assertThat(((ProblemDetail) response.getBody()).getProperties()).containsEntry("code", "invalid_key");
        assertThat(written).as("written events").isEmpty();
    }

    @Test
    void shouldAnswer503WithRetryAfterWhenTheKeyCannotBeResolved() {
        // GIVEN: PostgreSQL is unreachable
        final TrackingController controller = controller((source, events) -> { }, properties(1, Duration.ofSeconds(3)),
                key -> {
                    throw new DataAccessResourceFailureException("connection refused");
                });

        // WHEN
        final ResponseEntity<?> response = call(controller);

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(503);
        assertThat(response.getHeaders().getFirst("Retry-After")).as("Retry-After").isEqualTo("3");
        assertThat(((ProblemDetail) response.getBody()).getProperties()).containsEntry("code", "service_unavailable");
    }

    @Test
    void shouldAnswer503WithRetryAfterAndWriteNothingWhenTheVisitorSaltCannotBeRead() {
        // GIVEN: the key is cached, but PostgreSQL fails when the salt of the day is needed
        final List<ValidatedEvent> written = new ArrayList<>();
        final TrackingController controller = controller(
                (source, events) -> events.forEach(enriched -> written.add(enriched.event())),
                properties(1, Duration.ofSeconds(3)), key -> Optional.of(SITE), (siteId, localDate) -> {
                    throw new DataAccessResourceFailureException("connection refused");
                });

        // WHEN
        final ResponseEntity<?> response = call(controller);

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(503);
        assertThat(response.getHeaders().getFirst("Retry-After")).as("Retry-After").isEqualTo("3");
        assertThat(((ProblemDetail) response.getBody()).getProperties()).containsEntry("code", "service_unavailable");
        assertThat(written).as("written events").isEmpty();
    }

    @Test
    void shouldRejectOnlyTheEventsOnOtherHostnames() {
        // GIVEN
        final List<ValidatedEvent> written = new ArrayList<>();
        final TrackingController controller = controller(
                (source, events) -> events.forEach(enriched -> written.add(enriched.event())));
        final MockHttpServletRequest request = request();
        request.setContent("""
                {"events":[
                {"event_id":"0193b9e2-6c1d-7c4a-9f2e-000000000001","name":"pageview","url":"https://shop.example.com/"},
                {"event_id":"0193b9e2-6c1d-7c4a-9f2e-000000000002","name":"pageview","url":"https://evil.example.net/"},
                {"event_id":"0193b9e2-6c1d-7c4a-9f2e-000000000003","name":"signup"}]}"""
                .getBytes(StandardCharsets.UTF_8));

        // WHEN
        final ResponseEntity<?> response = call(controller, request);

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(202);
        assertThat(((TrackingController.TrackingAcceptedDTO) response.getBody()).rejected()).as("rejected")
                .containsExactly(new EventIssueDTO(1, "0193b9e2-6c1d-7c4a-9f2e-000000000002", "hostname_not_allowed",
                        "/events/1/url", "The hostname of url is not an allowed hostname of the site."));
        assertThat(written).extracting(ValidatedEvent::name).as("written events").containsExactly("pageview",
                "signup");
    }

    @Test
    void shouldReportTheEventIdOfAnEventOnAnotherHostnameAsSent() {
        // GIVEN: an upper-case UUIDv7
        final TrackingController controller = controller((source, events) -> { });
        final MockHttpServletRequest request = request();
        request.setContent("""
                {"events":[{"event_id":"0193B9E2-6C1D-7C4A-9F2E-00000000000A","name":"pageview",
                "url":"https://evil.example.net/"}]}""".getBytes(StandardCharsets.UTF_8));

        // WHEN
        final ResponseEntity<?> response = call(controller, request);

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(422);
        assertThat(((ProblemDetail) response.getBody()).getProperties().get("rejected"))
                .asInstanceOf(InstanceOfAssertFactories.LIST).singleElement()
                .extracting("eventId").isEqualTo("0193B9E2-6C1D-7C4A-9F2E-00000000000A");
    }

    @Test
    void shouldRefuseAnUnsupportedContentTypeWithoutLookingUpTheKey() throws IOException {
        // GIVEN
        final List<String> lookups = new ArrayList<>();
        final TrackingController controller = controller((source, events) -> { }, properties(1, Duration.ofSeconds(1)),
                key -> {
                    lookups.add(key);
                    return Optional.of(SITE);
                });
        final MockHttpServletRequest request = request();
        request.setContentType("text/html");

        // WHEN
        final int status = controller.events(request, KEY, null).getStatusCode().value();

        // THEN
        assertThat(status).as("status").isEqualTo(415);
        assertThat(lookups).as("lookups").isEmpty();
    }

    @Test
    void shouldAnswer429WithRetryAfterAndRateLimitHeadersOverTheClientLimit() {
        // GIVEN
        final List<ValidatedEvent> written = new ArrayList<>();
        final TrackingController controller = controller(
                (source, events) -> events.forEach(enriched -> written.add(enriched.event())),
                TestIngestProperties.of("rate-limit-per-client", "2", "rate-limit-window", "30s"));
        final List<Integer> allowed = List.of(call(controller).getStatusCode().value(),
                call(controller, request(BODY.replace("4d5e", "4d5f"))).getStatusCode().value());

        // WHEN
        final ResponseEntity<?> response = call(controller);

        // THEN
        assertThat(allowed).as("the first two requests").containsExactly(202, 202);
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(429);
        assertThat(response.getHeaders().getFirst("Retry-After")).as("Retry-After").isEqualTo("30");
        assertThat(response.getHeaders().getFirst("RateLimit-Limit")).as("RateLimit-Limit").isEqualTo("2");
        assertThat(response.getHeaders().getFirst("RateLimit-Remaining")).as("RateLimit-Remaining").isEqualTo("0");
        assertThat(response.getHeaders().getFirst("RateLimit-Reset")).as("RateLimit-Reset").isEqualTo("30");
        assertThat(((ProblemDetail) response.getBody()).getProperties()).containsEntry("code", "rate_limited");
        assertThat(written).as("written events of the first two requests").hasSize(2);
    }

    @Test
    void shouldAnswer429OverTheKeyLimitFromManyClients() {
        // GIVEN
        final TrackingController controller = controller((source, events) -> { },
                TestIngestProperties.of("rate-limit-per-key", "2"));
        final List<Integer> statuses = new ArrayList<>();

        // WHEN: three clients
        for (final String address : List.of("203.0.113.1", "203.0.113.2", "203.0.113.3")) {
            final MockHttpServletRequest request = request();
            request.setRemoteAddr(address);
            statuses.add(call(controller, request).getStatusCode().value());
        }

        // THEN
        assertThat(statuses).containsExactly(202, 202, 429);
    }

    @Test
    void shouldNotCountTheKeyOfARequestRefusedForItsClient() {
        // GIVEN: one client is over its limit
        final TrackingController controller = controller((source, events) -> { },
                TestIngestProperties.of("rate-limit-per-client", "1", "rate-limit-per-key", "2"));
        call(controller);
        call(controller);
        call(controller);

        // WHEN
        final MockHttpServletRequest other = request();
        other.setRemoteAddr("203.0.113.1");
        final int status = call(controller, other).getStatusCode().value();

        // THEN: the key counted only the first request
        assertThat(status).as("another client").isEqualTo(202);
    }

    private static MockHttpServletRequest request(final String body) {
        final MockHttpServletRequest request = request();
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    @Test
    void shouldAnswer503AndAcknowledgeNothingWhenStorageFails() {
        // GIVEN: ClickHouse fails once, then works
        final List<ValidatedEvent> written = new ArrayList<>();
        final List<Boolean> failing = new ArrayList<>(List.of(true));
        final TrackingController controller = controller((source, events) -> {
            if (failing.remove(true)) {
                throw new DataAccessResourceFailureException("ClickHouse is down");
            }
            events.forEach(enriched -> written.add(enriched.event()));
        }, properties(1, Duration.ofSeconds(4)));

        // WHEN
        final ResponseEntity<?> failed = call(controller);
        final ResponseEntity<?> retried = call(controller);

        // THEN: the retry is stored, because the failed attempt was not remembered as stored
        assertThat(failed.getStatusCode().value()).as("status").isEqualTo(503);
        assertThat(failed.getHeaders().getFirst("Retry-After")).as("Retry-After").isEqualTo("4");
        assertThat(((ProblemDetail) failed.getBody()).getProperties()).containsEntry("code", "service_unavailable");
        assertThat(retried.getStatusCode().value()).as("retry").isEqualTo(202);
        assertThat(written).as("written events").hasSize(1);
    }

    @Test
    void shouldAcknowledgeARetryOfAStoredEventWithoutStoringItAgain() {
        // GIVEN
        final List<ValidatedEvent> written = new ArrayList<>();
        final TrackingController controller = controller(
                (source, events) -> events.forEach(enriched -> written.add(enriched.event())));

        // WHEN
        final ResponseEntity<?> first = call(controller);
        final ResponseEntity<?> retry = call(controller);

        // THEN
        assertThat(first.getBody()).isEqualTo(new TrackingController.TrackingAcceptedDTO(1, List.of(), List.of()));
        assertThat(retry.getStatusCode().value()).as("retry").isEqualTo(202);
        assertThat(retry.getBody()).as("retry").isEqualTo(first.getBody());
        assertThat(written).as("written events").hasSize(1);
    }

    @Test
    void shouldStoreAnEventSentTwiceInOneRequestOnce() {
        // GIVEN
        final List<ValidatedEvent> written = new ArrayList<>();
        final TrackingController controller = controller(
                (source, events) -> events.forEach(enriched -> written.add(enriched.event())));

        // WHEN
        final ResponseEntity<?> response = call(controller, request("""
                {"events":[{"event_id":"0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e","name":"signup"},
                           {"event_id":"0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e","name":"signup"}]}"""));

        // THEN
        assertThat(response.getBody()).isEqualTo(new TrackingController.TrackingAcceptedDTO(2, List.of(), List.of()));
        assertThat(written).as("written events").hasSize(1);
    }

    @Test
    void shouldRejectEventsBeyondTheSiteLimitsAndStoreTheOthers() {
        // GIVEN: the site is at both limits (1 name, 1 path)
        final List<ValidatedEvent> written = new ArrayList<>();
        final TrackingController controller = controller(
                (source, events) -> events.forEach(enriched -> written.add(enriched.event())),
                properties(1, Duration.ofSeconds(1)), key -> Optional.of(SITE), VisitorIdsTests::salt,
                ObservedPropertiesTests.catalogue(Set.of("signup"), Set.of("plan"), 1, 1));

        // WHEN
        final ResponseEntity<?> response = call(controller, request("""
                {"events":[
                 {"event_id":"0193b9e2-6c1d-7c4a-9f2e-000000000001","name":"signup","properties":{"plan":"pro"}},
                 {"event_id":"0193b9e2-6c1d-7c4a-9f2e-000000000002","name":"purchase"},
                 {"event_id":"0193b9e2-6c1d-7c4a-9f2e-000000000003","name":"signup","properties":{"coupon":"X"}}]}"""));

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(202);
        assertThat(response.getBody()).asInstanceOf(InstanceOfAssertFactories.type(
                TrackingController.TrackingAcceptedDTO.class)).satisfies(body -> {
                    assertThat(body.accepted()).as("accepted").isEqualTo(1);
                    assertThat(body.rejected()).extracting(EventIssueDTO::index, EventIssueDTO::code,
                            EventIssueDTO::pointer).containsExactly(
                                    tuple(1, "event_name_limit", "/events/1/name"),
                                    tuple(2, "property_limit_site", "/events/2/properties"));
                });
        assertThat(written).extracting(ValidatedEvent::name).containsExactly("signup");
    }

    @Test
    void shouldAnswer503WhenTheCatalogueCannotBeRead() {
        // GIVEN
        final TrackingController controller = controller((source, events) -> { },
                properties(1, Duration.ofSeconds(2)), key -> Optional.of(SITE), VisitorIdsTests::salt,
                new ObservedProperties(new JdbcTemplate(), siteId -> {
                    throw new DataAccessResourceFailureException("PostgreSQL is down");
                }, 500, 2000));

        // WHEN
        final ResponseEntity<?> response = call(controller);

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(503);
        assertThat(response.getHeaders().getFirst("Retry-After")).as("Retry-After").isEqualTo("2");
    }

    private static ResponseEntity<?> call(final TrackingController controller) {
        return call(controller, request());
    }

    private static ResponseEntity<?> call(final TrackingController controller, final MockHttpServletRequest request) {
        try {
            return controller.events(request, KEY, null);
        } catch (final IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
