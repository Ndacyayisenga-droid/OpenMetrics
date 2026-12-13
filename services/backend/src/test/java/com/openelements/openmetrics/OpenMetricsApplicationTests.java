package com.openelements.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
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

    @Test
    void shouldExposeOnlyTheHealthEndpoint() throws IOException, InterruptedException {
        // GIVEN
        final HttpRequest request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/env")).build();

        // WHEN
        final HttpResponse<Void> response;
        try (HttpClient client = HttpClient.newHttpClient()) {
            response = client.send(request, HttpResponse.BodyHandlers.discarding());
        }

        // THEN
        assertThat(response.statusCode()).as("status code of /actuator/env").isEqualTo(404);
    }
}
