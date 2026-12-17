package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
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
 * The delivery guarantees of docs/ARCHITECTURE.md sections 7.3 and 7.4, over HTTP with ClickHouse: {@code 202} only
 * once the events are stored and readable, never while ClickHouse is unavailable ({@code 503} with
 * {@code Retry-After} instead), a retried event stored once, and a partly valid batch stored without the rejected
 * events. ClickHouse waits at most two seconds here, so a paused ClickHouse fails requests quickly.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "openmetrics.clickhouse.timeout=2s", "openmetrics.ingest.retry-after=7s"})
class DeliveryGuaranteeIntegrationTests extends AbstractIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    private TestSite site;

    @BeforeEach
    void createSite() {
        site = TestSite.create(jdbc, "shop.example.com");
    }

    @AfterEach
    void deleteSite() {
        site.delete(jdbc);
    }

    private HttpResponse<String> send(final String body) throws IOException, InterruptedException {
        return HTTP.send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/t/v1/events?key=" + site.key()))
                .POST(BodyPublishers.ofString(body))
                .header("Content-Type", "text/plain")
                .header("Origin", "https://shop.example.com")
                // A stalled ClickHouse must fail the request well before this; a hang fails the test instead.
                .timeout(Duration.ofSeconds(20))
                .build(), BodyHandlers.ofString());
    }

    private static String pageview(final UUID eventId) {
        return "{\"event_id\":\"" + eventId + "\",\"name\":\"pageview\",\"url\":\"https://shop.example.com/\"}";
    }

    private static String batch(final String... events) {
        return "{\"events\":[" + String.join(",", events) + "]}";
    }

    private static UUID eventId() {
        // A UUIDv7 as the tracker sends it: version 7 and variant bits, random otherwise.
        final String random = UUID.randomUUID().toString();
        return UUID.fromString("0193b9e2-6c1d-7" + random.substring(15, 18) + "-a" + random.substring(20));
    }

    /** Rows and distinct event ids stored for the site, as ClickHouse answers right now. */
    private List<Long> stored() {
        return new JdbcTemplate(clickHouse).queryForObject(
                "SELECT count(), uniqExact(event_id) FROM events WHERE site_id = ?",
                (row, rowNumber) -> List.of(row.getLong(1), row.getLong(2)), site.site().toString());
    }

    @Test
    void shouldStoreEventsBeforeAnswering202() throws Exception {
        // WHEN
        final HttpResponse<String> response = send(batch(pageview(eventId()), pageview(eventId())));

        // THEN: readable as soon as the answer arrives
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        assertThat(JSON.readTree(response.body()).get("accepted").asInt()).isEqualTo(2);
        assertThat(stored()).as("rows, distinct ids").containsExactly(2L, 2L);
    }

    @Test
    void shouldAcknowledgeARetriedEventAndStoreItOnce() throws Exception {
        // GIVEN
        final String body = batch(pageview(eventId()));

        // WHEN: the tracker retries, for example because the first answer was lost
        final HttpResponse<String> first = send(body);
        final HttpResponse<String> retry = send(body);

        // THEN
        assertThat(first.statusCode()).isEqualTo(202);
        assertThat(retry.statusCode()).as(retry.body()).isEqualTo(202);
        assertThat(JSON.readTree(retry.body()).get("accepted").asInt()).as("retry acknowledged").isEqualTo(1);
        assertThat(stored()).as("rows, distinct ids").containsExactly(1L, 1L);
    }

    @Test
    void shouldStoreOnlyTheValidEventsOfABatchAndNameTheOthers() throws Exception {
        // GIVEN
        final UUID first = eventId();
        final UUID last = eventId();
        final String body = batch(pageview(first),
                "{\"event_id\":\"" + eventId() + "\",\"name\":\"bad name\"}",
                "{\"event_id\":\"" + eventId() + "\",\"name\":\"pageview\",\"url\":\"https://other.example.com/\"}",
                pageview(last));

        // WHEN
        final HttpResponse<String> response = send(body);

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        final JsonNode answer = JSON.readTree(response.body());
        assertThat(answer.get("accepted").asInt()).isEqualTo(2);
        assertThat(answer.get("rejected").valueStream()
                .map(issue -> tuple(issue.get("index").asInt(), issue.get("code").asString(),
                        issue.get("pointer").asString())).toList())
                .containsExactly(tuple(1, "invalid_event_name", "/events/1/name"),
                        tuple(2, "hostname_not_allowed", "/events/2/url"));
        assertThat(new JdbcTemplate(clickHouse).queryForList(
                "SELECT toString(event_id) FROM events WHERE site_id = ? ORDER BY event_id", String.class,
                site.site().toString())).containsExactlyInAnyOrder(first.toString(), last.toString());
    }

    @Test
    void shouldNeverAnswer202WhileClickHouseIsPausedAndStoreTheRetryOnce() throws Exception {
        // GIVEN
        final String body = batch(pageview(eventId()));
        final HttpResponse<String> unavailable;

        // WHEN: ClickHouse stops answering
        CLICKHOUSE.getDockerClient().pauseContainerCmd(CLICKHOUSE.getContainerId()).exec();
        final long start = System.nanoTime();
        try {
            unavailable = send(body);
        } finally {
            CLICKHOUSE.getDockerClient().unpauseContainerCmd(CLICKHOUSE.getContainerId()).exec();
        }
        final HttpResponse<String> retry = send(body);

        // THEN: 503 with Retry-After, then the retry is stored. An insert that reached ClickHouse before the pause
        // may still be written after it; the event id is then stored twice and counted once (section 7.4).
        assertThat(Duration.ofNanos(System.nanoTime() - start)).as("answered within the timeout")
                .isLessThan(Duration.ofSeconds(10));
        assertThat(unavailable.statusCode()).as(unavailable.body()).isEqualTo(503);
        assertThat(unavailable.headers().firstValue("Retry-After")).hasValue("7");
        assertThat(JSON.readTree(unavailable.body()).get("code").asString()).isEqualTo("service_unavailable");
        assertThat(retry.statusCode()).as(retry.body()).isEqualTo(202);
        assertThat(stored().get(1)).as("distinct ids").isEqualTo(1L);
    }
}
