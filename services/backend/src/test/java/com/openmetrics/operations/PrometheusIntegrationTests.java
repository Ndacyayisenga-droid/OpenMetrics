package com.openmetrics.operations;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * The actuator as production on Coolify runs it (docker-compose.coolify-production.yml): on its own port, which only
 * the Docker network reaches, with the Prometheus endpoint that deploy/monitoring scrapes; the public port serves no
 * actuator endpoint.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        "management.endpoints.web.exposure.include=health,prometheus"})
class PrometheusIntegrationTests extends AbstractIntegrationTest {

    @LocalServerPort
    private int port;

    @LocalManagementPort
    private int managementPort;

    @Test
    void shouldServeTheMetricsTheAlertsAndDashboardsUseOnTheManagementPortWithoutSignIn()
            throws IOException, InterruptedException {
        // GIVEN: a request, refused without a token, so the request histogram exists
        assertThat(get(port, "/api/v1/sites").statusCode()).as("request without a token").isEqualTo(401);

        // WHEN
        final HttpResponse<String> response = get(managementPort, "/actuator/prometheus");

        // THEN: the names in deploy/monitoring/alerts.yml and the Grafana dashboards
        assertThat(response.statusCode()).as("status code").isEqualTo(200);
        assertThat(response.body()).contains("http_server_requests_seconds_bucket{", "le=\"0.25\"",
                "jvm_memory_used_bytes", "disk_free_bytes", "disk_total_bytes", "hikaricp_connections_active");
        assertThat(get(managementPort, "/actuator/health/readiness").statusCode()).as("readiness").isEqualTo(200);
    }

    @Test
    void shouldServeNoActuatorEndpointOnThePublicPort() throws IOException, InterruptedException {
        assertThat(get(port, "/actuator/prometheus").statusCode()).as("prometheus").isIn(401, 403, 404);
        assertThat(get(port, "/actuator/health").statusCode()).as("health").isIn(401, 403, 404);
    }

    private static HttpResponse<String> get(final int port, final String path) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }
}
