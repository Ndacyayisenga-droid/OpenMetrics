package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * An exception that no handler takes is answered with {@code 500 internal_error} as problem details and reported
 * (logged at ERROR), and errors that Spring or a handler resolve keep their answers ({@link UnhandledExceptionResolver}).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class UnhandledExceptionIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** A value of the request that must never reach the answer. */
    private static final String SECRET = "4111-1111-1111-1111";

    @DynamicPropertySource
    static void identityProvider(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
    }

    /** Endpoints that fail, for these tests only. */
    @TestConfiguration(proxyBeanMethods = false)
    static class FailingEndpoints {

        @RestController
        static class FailingController {

            @GetMapping("/api/v1/test-failures/unexpected")
            String unexpected() {
                throw new IllegalStateException("broken with " + SECRET);
            }

            @GetMapping("/api/v1/test-failures/conflict")
            String conflict() {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void deleteUsers() {
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    @Test
    void shouldAnswerAnUnhandledExceptionWithInternalErrorAndReportIt(final CapturedOutput output)
            throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = get("/api/v1/test-failures/unexpected", signedUp());

        // THEN
        assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(500);
        assertThat(response.headers().firstValue("Content-Type")).as("content type")
                .hasValue("application/problem+json");
        final JsonNode problem = JSON.readTree(response.body());
        assertThat(problem.get("code").asString()).as("code").isEqualTo("internal_error");
        assertThat(problem.get("type").asString()).as("type")
                .isEqualTo("https://docs.open-metrics.com/problems/internal_error");
        assertThat(problem.get("title").asString()).as("title").isEqualTo("Internal error");
        assertThat(problem.get("status").asInt()).as("status").isEqualTo(500);
        final String requestId = response.headers().firstValue(RequestIds.HEADER).orElseThrow();
        assertThat(problem.get("request_id").asString()).as("request_id").isEqualTo(requestId);
        assertThat(response.body()).as("the exception's message is not in the answer").doesNotContain(SECRET)
                .doesNotContain("IllegalStateException");
        assertThat(output.getOut() + output.getErr()).as("the error is logged, which reports it to error tracking")
                .contains("Unhandled exception in a request").contains("IllegalStateException");
    }

    @Test
    void shouldKeepTheAnswerOfAnExceptionWithAStatus() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = get("/api/v1/test-failures/conflict", signedUp());

        // THEN
        assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(409);
    }

    @Test
    void shouldKeepSpringsAnswerToAnUnsupportedMethod() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = send("PUT", "/api/v1/test-failures/unexpected", signedUp());

        // THEN
        assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(405);
    }

    @Test
    void shouldStillAnswerAnUnknownPathWithUnknownEndpoint() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = get("/api/v1/no-such-endpoint", signedUp());

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(404);
        assertThat(JSON.readTree(response.body()).get("code").asString()).as("code").isEqualTo("unknown_endpoint");
    }

    @Test
    void shouldStillRefuseARequestWithoutASession() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = get("/api/v1/test-failures/unexpected", null);

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(401);
    }

    /** Registers a verified user with the test provider and returns an access token for them. */
    private static String signedUp() {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", "Ada Lovelace"));
        return IDP.token(subject);
    }

    private HttpResponse<String> get(final String path, final @Nullable String token) throws IOException, InterruptedException {
        return send("GET", path, token);
    }

    private HttpResponse<String> send(final String method, final String path, final @Nullable String token)
            throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
