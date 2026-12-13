package com.openelements.openmetrics.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import com.openelements.openmetrics.AbstractIntegrationTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;

class MeControllerTests {

    private static HttpResponse<String> send(final HttpRequest request) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
    class InRoleAll extends AbstractIntegrationTest {

        @LocalServerPort
        private int port;

        private URI me() {
            return URI.create("http://localhost:" + port + "/api/v1/me");
        }

        @Test
        void shouldAnswerGetMeWithNotImplementedProblemDetails() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send(HttpRequest.newBuilder(me()).GET().build());

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(501);
            assertThat(response.headers().firstValue("Content-Type")).as("content type")
                    .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
            assertThat(response.body()).as("problem details")
                    .contains("\"status\":501")
                    .contains("GET /api/v1/me is not implemented yet.");
        }

        @Test
        void shouldAnswerDeleteMeWithNotImplemented() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send(HttpRequest.newBuilder(me())
                    .DELETE()
                    .header("Idempotency-Key", "9b3c7f0e-delete-me")
                    .build());

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(501);
        }

        @Test
        void shouldRejectParametersThatViolateTheContract() throws IOException, InterruptedException {
            // GIVEN: the contract allows only visible ASCII characters in Idempotency-Key.
            final HttpRequest request = HttpRequest.newBuilder(me())
                    .DELETE()
                    .header("Idempotency-Key", "not valid")
                    .build();

            // WHEN
            final HttpResponse<String> response = send(request);

            // THEN
            assertThat(response.statusCode()).as("status code for an invalid Idempotency-Key").isEqualTo(422);
            assertThat(response.headers().firstValue("Content-Type")).as("content type")
                    .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
            assertThat(response.body()).as("problem details")
                    .contains("\"type\":\"https://docs.open-metrics.com/problems/validation_failed\"")
                    .contains("\"code\":\"validation_failed\"");
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "openmetrics.role=ingest")
    class InRoleIngest extends AbstractIntegrationTest {

        @LocalServerPort
        private int port;

        @Test
        void shouldNotServeTheMeEndpoints() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/api/v1/me")).GET().build());

            // THEN
            assertThat(response.statusCode()).as("status code of /api/v1/me in role ingest").isEqualTo(404);
        }
    }
}
