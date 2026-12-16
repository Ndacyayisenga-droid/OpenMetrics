package com.openelements.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.openelements.openmetrics.AbstractIntegrationTest;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.stream.Stream;
import java.nio.file.Path;
import java.nio.file.Files;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The ingest module's own suite (docs/ARCHITECTURE.md, section 5.3): {@code POST /t/v1/events} over HTTP, with its
 * request checks, problem details, CORS and the {@code 202} body.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class TrackingEndpointIntegrationTests extends AbstractIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final String KEY = "om_pk_test_0123456789";

    private static final String SITE_ORIGIN = "https://shop.example.com";

    @LocalServerPort
    private int port;

    private static String event(final int index) {
        return """
                {"event_id":"0193b9e2-6c1d-7c4a-9f2e-%012x","name":"pageview","url":"https://shop.example.com/"}"""
                .formatted(index);
    }

    private static String events(final int count) {
        return IntStream.range(0, count).mapToObj(TrackingEndpointIntegrationTests::event)
                .collect(Collectors.joining(",", "{\"events\":[", "]}"));
    }

    private HttpResponse<String> post(final @Nullable String query, final @Nullable String contentType,
            final BodyPublisher body, final String... headers) throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/t/v1/events" + (query == null ? "" : "?" + query)))
                .POST(body)
                .header("Origin", SITE_ORIGIN);
        if (contentType != null) {
            request.header("Content-Type", contentType);
        }
        if (headers.length > 0) {
            request.headers(headers);
        }
        return HTTP.send(request.build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> post(final String contentType, final String body)
            throws IOException, InterruptedException {
        return post("key=" + KEY, contentType, BodyPublishers.ofString(body));
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    /** Asserts a problem details response with a request code and the headers every response carries. */
    private static void assertProblem(final HttpResponse<String> response, final int status, final String code) {
        assertThat(response.statusCode()).as("status of %s", code).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).as("content type")
                .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
        final JsonNode problem = json(response);
        assertThat(problem.path("code").asString()).as("code").isEqualTo(code);
        assertThat(problem.path("status").asInt()).as("status member").isEqualTo(status);
        assertThat(problem.path("type").asString()).as("type")
                .isEqualTo("https://docs.open-metrics.com/problems/" + code);
        assertThat(problem.path("request_id").asString()).as("request_id")
                .isEqualTo(response.headers().firstValue("X-Request-Id").orElseThrow());
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).as("CORS header on errors")
                .hasValue("*");
    }

    @Nested
    class EventValidation {

        private static final String VALID =
                "{\"event_id\":\"0193b9e2-6c1d-7c4a-9f2e-000000000001\",\"name\":\"signup\"}";

        @Test
        void shouldAcceptTheValidEventsOfAMixedBatchAndListTheRejectedByIndex()
                throws IOException, InterruptedException {
            // GIVEN: valid, invalid name, valid with a long string, a UUIDv4, valid
            final String body = "{\"events\":[" + VALID + ","
                    + "{\"event_id\":\"0193b9e2-6c1d-7c4a-9f2e-000000000002\",\"name\":\"sign up\"},"
                    + "{\"event_id\":\"0193b9e2-6c1d-7c4a-9f2e-000000000003\",\"name\":\"note\","
                    + "\"properties\":{\"text\":\"" + "x".repeat(2000) + "\"}},"
                    + "{\"event_id\":\"6f1c2b3a-4d5e-4f60-8a1b-2c3d4e5f6a7b\",\"name\":\"signup\"},"
                    + VALID.replace("0001", "0005") + "]}";

            // WHEN
            final HttpResponse<String> response = post("text/plain", body);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(202);
            final JsonNode answer = json(response);
            assertThat(answer.path("accepted").asInt()).as("accepted").isEqualTo(3);
            assertThat(answer.path("rejected").valueStream().map(issue -> issue.path("index").asInt() + " "
                    + issue.path("code").asString() + " " + issue.path("pointer").asString()))
                    .as("rejected").containsExactly("1 invalid_event_name /events/1/name",
                            "3 invalid_event_id /events/3/event_id");
            assertThat(answer.path("rejected").get(1).path("event_id").asString()).as("event_id of a UUIDv4")
                    .isEqualTo("6f1c2b3a-4d5e-4f60-8a1b-2c3d4e5f6a7b");
            assertThat(answer.path("warnings").valueStream().map(issue -> issue.path("index").asInt() + " "
                    + issue.path("code").asString() + " " + issue.path("event_id").asString()))
                    .as("warnings").containsExactly("2 value_truncated 0193b9e2-6c1d-7c4a-9f2e-000000000003");
        }

        @Test
        void shouldAnswer422WhenNoEventIsAccepted() throws IOException, InterruptedException {
            // GIVEN
            final String body = "{\"events\":[{\"name\":\"signup\"},"
                    + "{\"event_id\":\"0193b9e2-6c1d-7c4a-9f2e-000000000002\",\"name\":\"pageview\"}]}";

            // WHEN
            final HttpResponse<String> response = post("application/json", body);

            // THEN
            assertProblem(response, 422, "events_rejected");
            final JsonNode problem = json(response);
            assertThat(problem.path("accepted").isInt() && problem.path("accepted").asInt() == 0).as("accepted 0")
                    .isTrue();
            assertThat(problem.path("rejected").valueStream().map(issue -> issue.path("index").asInt() + " "
                    + issue.path("code").asString())).as("rejected")
                    .containsExactly("0 invalid_event", "1 invalid_event_name");
            assertThat(problem.path("rejected").get(0).has("event_id")).as("event_id of an event without one")
                    .isFalse();
            assertThat(problem.path("warnings").isArray() && problem.path("warnings").isEmpty()).as("warnings []")
                    .isTrue();
        }

        static Stream<Path> invalidExamples() throws IOException {
            try (Stream<Path> files = Files.list(Path.of("../../contracts/examples/tracking/invalid"))) {
                return files.filter(file -> file.toString().endsWith(".json")).sorted().toList().stream();
            }
        }

        @ParameterizedTest
        @MethodSource("invalidExamples")
        void shouldAnswerEveryInvalidContractExampleWithTheCodeOfItsFileName(final Path file)
                throws IOException, InterruptedException {
            // GIVEN
            final String code = file.getFileName().toString().split("--")[0];

            // WHEN
            final HttpResponse<String> response = post("application/json", Files.readString(file));

            // THEN
            switch (code) {
                case "invalid_request" -> assertProblem(response, 400, code);
                case "batch_too_large" -> assertProblem(response, 413, code);
                default -> {
                    assertProblem(response, 422, "events_rejected");
                    assertThat(json(response).path("rejected").valueStream().map(issue -> issue.path("code")
                            .asString())).as("codes of %s", file.getFileName()).containsOnly(code);
                }
            }
        }
    }

    @Nested
    class Accepted {

        @ParameterizedTest
        @ValueSource(strings = {"text/plain;charset=UTF-8", "application/json", "Application/JSON; charset=utf-8"})
        void shouldAcceptEveryEventWith202(final String contentType) throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = post(contentType, events(3));

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(202);
            assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                    type -> assertThat(type).startsWith("application/json"));
            final JsonNode body = json(response);
            assertThat(body.path("accepted").asInt()).as("accepted").isEqualTo(3);
            assertThat(body.path("rejected").isArray() && body.path("rejected").isEmpty()).as("rejected []").isTrue();
            assertThat(body.path("warnings").isArray() && body.path("warnings").isEmpty()).as("warnings []").isTrue();
            assertThat(body.propertyNames()).as("members").containsExactlyInAnyOrder("accepted", "rejected",
                    "warnings");
        }

        @Test
        void shouldTakeTheKeyFromTheHeader() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = post(null, "application/json", BodyPublishers.ofString(events(1)),
                    "X-OM-Key", KEY);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(202);
        }

        @Test
        void shouldAllowEveryOriginWithoutCredentials() throws IOException, InterruptedException {
            // WHEN: a cross-origin request needs no CSRF token
            final HttpResponse<String> response = post("text/plain", events(1));

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(202);
            assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).hasValue("*");
            assertThat(response.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
            assertThat(response.headers().firstValue("Access-Control-Expose-Headers")).hasValueSatisfying(
                    exposed -> assertThat(exposed).contains("X-Request-Id", "Retry-After"));
            assertThat(response.headers().firstValue("Set-Cookie")).as("no cookie").isEmpty();
        }

        @Test
        void shouldAcceptABodyOfExactlyTheLimit() throws IOException, InterruptedException {
            // GIVEN: padded with spaces to 32 KB
            final String body = events(1);
            final String padded = body + " ".repeat(32 * 1024 - body.length());

            // WHEN
            final HttpResponse<String> response = post("text/plain", padded);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(202);
        }

        @Test
        void shouldAcceptOneHundredEvents() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = post("application/json", events(100));

            // THEN
            assertThat(json(response).path("accepted").asInt()).as("accepted").isEqualTo(100);
        }

        @Test
        void shouldAnswerACorsPreflight() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/t/v1/events"))
                    .method("OPTIONS", BodyPublishers.noBody())
                    .header("Origin", SITE_ORIGIN)
                    .header("Access-Control-Request-Method", "POST")
                    .header("Access-Control-Request-Headers", "content-type, x-om-key")
                    .build(), BodyHandlers.ofString());

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(200);
            assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).hasValue("*");
            assertThat(response.headers().firstValue("Access-Control-Allow-Methods")).hasValue("POST");
            assertThat(response.headers().firstValue("Access-Control-Allow-Headers")).hasValueSatisfying(
                    allowed -> assertThat(allowed.toLowerCase()).contains("content-type", "x-om-key"));
            assertThat(response.headers().firstValue("Access-Control-Max-Age")).hasValue("86400");
        }
    }

    @Nested
    class Refused {

        @Test
        void shouldRefuseARequestWithoutKey() throws IOException, InterruptedException {
            assertProblem(post(null, "text/plain", BodyPublishers.ofString(events(1))), 401, "missing_key");
            assertProblem(post("key=", "text/plain", BodyPublishers.ofString(events(1)), "X-OM-Key", " "), 401,
                    "missing_key");
        }

        @ParameterizedTest
        @ValueSource(strings = {"application/x-www-form-urlencoded", "multipart/form-data; boundary=x",
            "text/html", "not a type"})
        void shouldRefuseOtherContentTypes(final String contentType) throws IOException, InterruptedException {
            assertProblem(post(contentType, events(1)), 415, "unsupported_media_type");
        }

        @Test
        void shouldRefuseARequestWithoutContentType() throws IOException, InterruptedException {
            assertProblem(post("key=" + KEY, null, BodyPublishers.ofString(events(1))), 415,
                    "unsupported_media_type");
        }

        @Test
        void shouldRefuseABodyOverTheLimitByItsLength() throws IOException, InterruptedException {
            assertProblem(post("text/plain", events(1) + " ".repeat(32 * 1024)), 413, "payload_too_large");
        }

        @Test
        void shouldRefuseABodyOverTheLimitWithoutContentLength() throws IOException, InterruptedException {
            // GIVEN: a stream is sent chunked, without Content-Length
            final byte[] body = (events(1) + " ".repeat(32 * 1024)).getBytes(StandardCharsets.UTF_8);

            // WHEN
            final HttpResponse<String> response = post("key=" + KEY, "text/plain",
                    BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)));

            // THEN
            assertProblem(response, 413, "payload_too_large");
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "{", "{\"events\":[}", "events", "\u0000"})
        void shouldRefuseABodyThatIsNotJson(final String body) throws IOException, InterruptedException {
            assertProblem(post("text/plain", body), 400, "invalid_json");
        }

        @ParameterizedTest
        @ValueSource(strings = {"{}", "[]", "null", "42", "{\"events\":[]}", "{\"events\":{}}",
            "{\"events\":\"x\"}", "{\"Events\":[{}]}"})
        void shouldRefuseABodyThatIsNotATrackingRequest(final String body) throws IOException, InterruptedException {
            assertProblem(post("application/json", body), 400, "invalid_request");
        }

        @Test
        void shouldRefuseUnknownTopLevelMembers() throws IOException, InterruptedException {
            // GIVEN: the environment is derived from the key and never sent (tracking protocol)
            final String body = "{\"events\":[" + event(0) + "],\"environment\":\"staging\"}";

            // THEN
            assertProblem(post("application/json", body), 400, "invalid_request");
        }

        @Test
        void shouldRefuseMoreThanOneHundredEvents() throws IOException, InterruptedException {
            assertProblem(post("application/json", events(101)), 413, "batch_too_large");
        }

        @Test
        void shouldRefuseOtherMethodsAndPaths() throws IOException, InterruptedException {
            // WHEN
            final List<Integer> statuses = new ArrayList<>();
            for (final String path : List.of("/t/v1/events", "/t/v1/other")) {
                statuses.add(HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .GET().build(), BodyHandlers.discarding()).statusCode());
            }

            // THEN
            assertThat(statuses).as("GET /t/v1/events, GET /t/v1/other").containsExactly(405, 404);
        }
    }
}
