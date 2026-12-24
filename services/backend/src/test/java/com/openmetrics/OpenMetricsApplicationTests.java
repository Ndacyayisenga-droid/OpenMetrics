package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class OpenMetricsApplicationTests extends AbstractIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private OpenMetricsProperties properties;

    @Test
    void shouldRunInRoleAllByDefault() {
        // THEN
        assertThat(properties.role()).as("default role").isEqualTo(Role.ALL);
    }

    @Test
    void shouldReportHealthUp() throws IOException, InterruptedException {
        // GIVEN
        final HttpRequest request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/health")).build();

        // WHEN
        final HttpResponse<String> response;
        try (HttpClient client = HttpClient.newHttpClient()) {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        }

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(200);
        assertThat(response.body()).as("health body").contains("\"status\":\"UP\"");
    }

    /** Staging serves the backend publicly; production adds metrics and errortracking (docker-compose.prod-app.yml). */
    @ParameterizedTest
    @ValueSource(strings = {"/actuator/env", "/actuator/metrics", "/actuator/errortracking", "/actuator/prometheus"})
    void shouldExposeOnlyTheHealthEndpoint(final String path) throws IOException, InterruptedException {
        // GIVEN
        final HttpRequest post = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .POST(HttpRequest.BodyPublishers.noBody()).build();
        final HttpRequest get = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build();

        // WHEN
        final HttpResponse<Void> postResponse;
        final HttpResponse<Void> getResponse;
        try (HttpClient client = HttpClient.newHttpClient()) {
            postResponse = client.send(post, HttpResponse.BodyHandlers.discarding());
            getResponse = client.send(get, HttpResponse.BodyHandlers.discarding());
        }

        // THEN
        assertThat(getResponse.statusCode()).as("status code of GET %s", path).isEqualTo(404);
        assertThat(postResponse.statusCode()).as("status code of POST %s", path).isIn(403, 404);
    }
}
