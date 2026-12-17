package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Rate limits of {@code POST /t/v1/events} over HTTP (docs/ARCHITECTURE.md, sections 7.7 and 15.2): 3 requests per
 * client and 5 per key in a minute. The test client is a trusted proxy (127.0.0.1), so each test can send as
 * several clients with {@code X-Forwarded-For}; every test uses its own addresses and its own key, since the counts
 * last for the whole minute.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "openmetrics.ingest.trusted-proxies=127.0.0.1,::1",
    "openmetrics.ingest.rate-limit-window=60s",
    "openmetrics.ingest.rate-limit-per-client=3",
    "openmetrics.ingest.rate-limit-per-key=5"})
class RateLimitIntegrationTests extends AbstractIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final String BODY = "{\"events\":[{\"event_id\":\"0193b9e2-6c1d-7c4a-9f2e-000000000001\","
            + "\"name\":\"pageview\",\"url\":\"https://shop.example.com/\"}]}";

    /** Hands out client addresses no other test uses (198.18.0.0/15, the benchmarking range). */
    private static final AtomicInteger NEXT_CLIENT = new AtomicInteger();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private TestSite site;

    @BeforeEach
    void createSite() {
        site = TestSite.create(jdbc, "shop.example.com");
    }

    @AfterEach
    void deleteSite() {
        site.delete(jdbc);
    }

    private static String newClient() {
        final int n = NEXT_CLIENT.incrementAndGet();
        return "198.18." + (n / 256) + "." + (n % 256);
    }

    private HttpResponse<String> send(final String forwardedFor) throws IOException, InterruptedException {
        final URI uri = URI.create("http://localhost:" + port + "/t/v1/events?key=" + site.key());
        return HTTP.send(HttpRequest.newBuilder(uri)
                .POST(BodyPublishers.ofString(BODY))
                .header("Content-Type", "text/plain")
                .header("Origin", "https://shop.example.com")
                .header("X-Forwarded-For", forwardedFor)
                .build(), BodyHandlers.ofString());
    }

    private List<Integer> statuses(final List<String> forwardedFor) throws IOException, InterruptedException {
        final List<Integer> statuses = new ArrayList<>();
        for (final String header : forwardedFor) {
            statuses.add(send(header).statusCode());
        }
        return statuses;
    }

    @Test
    void shouldAnswer429WithRetryAfterAndRateLimitHeadersOverTheClientLimit()
            throws IOException, InterruptedException {
        // GIVEN
        final String client = newClient();
        assertThat(statuses(List.of(client, client, client))).as("within the limit").containsExactly(202, 202, 202);

        // WHEN
        final HttpResponse<String> response = send(client);

        // THEN
        assertThat(response.statusCode()).as("status").isEqualTo(429);
        final JsonNode problem = JSON.readTree(response.body());
        assertThat(problem.path("code").asString()).as("code").isEqualTo("rate_limited");
        assertThat(problem.path("type").asString()).as("type")
                .isEqualTo("https://docs.open-metrics.com/problems/rate_limited");
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        final long retryAfter = Long.parseLong(response.headers().firstValue("Retry-After").orElseThrow());
        assertThat(retryAfter).as("Retry-After").isBetween(1L, 60L);
        assertThat(response.headers().firstValue("RateLimit-Limit")).as("RateLimit-Limit").hasValue("3");
        assertThat(response.headers().firstValue("RateLimit-Remaining")).as("RateLimit-Remaining").hasValue("0");
        assertThat(response.headers().firstValue("RateLimit-Reset")).as("RateLimit-Reset")
                .hasValue(Long.toString(retryAfter));
        assertThat(response.headers().firstValue("Access-Control-Expose-Headers")).as("exposed to scripts")
                .hasValueSatisfying(exposed -> assertThat(exposed).contains("Retry-After", "RateLimit-Limit",
                        "RateLimit-Remaining", "RateLimit-Reset"));
    }

    @Test
    void shouldCountTheClientsBehindTheProxySeparately() throws IOException, InterruptedException {
        // GIVEN
        final String first = newClient();
        final String second = newClient();

        // WHEN
        final List<Integer> statuses = statuses(List.of(first, first, first, first, second));

        // THEN
        assertThat(statuses).containsExactly(202, 202, 202, 429, 202);
    }

    @Test
    void shouldNotLetAClientChooseItsAddress() throws IOException, InterruptedException {
        // GIVEN: the client writes a new address each time; the proxy appends the real one
        final String client = newClient();
        final List<String> headers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            headers.add(newClient() + ", " + client);
        }

        // WHEN
        final List<Integer> statuses = statuses(headers);

        // THEN
        assertThat(statuses).containsExactly(202, 202, 202, 429);
    }

    @Test
    void shouldLimitAKeyOverAllClients() throws IOException, InterruptedException {
        // GIVEN: six clients, one request each
        final List<String> clients = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            clients.add(newClient());
        }

        // WHEN
        final List<Integer> statuses = statuses(clients);

        // THEN
        assertThat(statuses).containsExactly(202, 202, 202, 202, 202, 429);
        final HttpResponse<String> response = send(newClient());
        assertThat(response.headers().firstValue("RateLimit-Limit")).as("RateLimit-Limit of the key").hasValue("5");
    }
}
