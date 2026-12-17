package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.usage.UsageMetering;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@link IngestCounts} over HTTP and on into the usage ledger: stored, bot, retried and rejected events of tracking
 * requests are added to {@code ingest_daily_counts}, and closing the day gives the ledger row the same numbers, with
 * nothing to reconcile.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "openmetrics.ingest.rate-limit-per-client=1000000", "openmetrics.ingest.rate-limit-per-key=1000000"})
class IngestCountsIntegrationTests extends AbstractIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final String CHROME = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static final String GOOGLEBOT = "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)";

    private static final String INVALID = "{\"event_id\":\"not-an-id\",\"name\":\"pageview\"}";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private IngestCounts counts;

    @Autowired
    private UsageMetering metering;

    @Autowired
    private MeterRegistry meters;

    private TestSite site;

    @BeforeEach
    void createSite() {
        site = TestSite.create(jdbc, "shop.example.com");
    }

    @AfterEach
    void deleteSite() {
        site.delete(jdbc);
    }

    /** A pageview with a new UUIDv7 event id, as the protocol requires. */
    private static String event() {
        return "{\"event_id\":\"0193b9e2-6c1d-7c4a-9f2e-%012x\",\"name\":\"pageview\",\"url\":\"https://shop.example.com/\"}"
                .formatted(ThreadLocalRandom.current().nextLong(1L << 48));
    }

    private int post(final String userAgent, final String... events) throws IOException, InterruptedException {
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/t/v1/events?key=" + site.key()))
                .header("Origin", "https://shop.example.com")
                .header("Content-Type", "text/plain")
                .header("User-Agent", userAgent)
                .POST(BodyPublishers.ofString("{\"events\":[" + String.join(",", events) + "]}"))
                .build(), BodyHandlers.ofString()).statusCode();
    }

    @Test
    void shouldCountStoredBotRetriedAndRejectedEventsAndMeterTheSameNumbers() throws IOException, InterruptedException {
        // GIVEN
        final String first = event();
        final String second = event();
        assertThat(post(CHROME, first, second, INVALID)).as("mixed batch").isEqualTo(202);
        assertThat(post(CHROME, first, second, INVALID)).as("its retry").isEqualTo(202);
        assertThat(post(GOOGLEBOT, event())).as("a bot").isEqualTo(202);
        assertThat(post(CHROME, INVALID)).as("nothing accepted").isEqualTo(422);
        final double deviations = meters.counter("openmetrics.usage.reconciliation.deviations").count();

        // WHEN
        counts.flush();
        metering.closeOpenDays(site.site());

        // THEN
        final LocalDate today = LocalDate.now(ZoneOffset.UTC);
        assertThat(jdbc.queryForMap("""
                SELECT organization_id, stored_events, bot_events, retried_events, rejected_events
                FROM ingest_daily_counts WHERE site_id = ? AND environment = 'production' AND day = ?
                """, site.site(), Date.valueOf(today))).as("ingest counts").isEqualTo(Map.of(
                "organization_id", site.organization(), "stored_events", 2L, "bot_events", 1L, "retried_events", 2L,
                "rejected_events", 3L));
        assertThat(jdbc.query("""
                SELECT kind, billable_events, duplicate_events, rejected_events FROM usage_daily
                WHERE site_id = ? AND environment = 'production' AND day = ?
                """, (row, number) -> List.of(row.getString(1), row.getLong(2), row.getLong(3), row.getLong(4)),
                site.site(), Date.valueOf(today))).as("ledger").containsExactly(List.of("metered", 2L, 2L, 3L));
        assertThat(meters.counter("openmetrics.usage.reconciliation.deviations").count()).as("deviations")
                .isEqualTo(deviations);
    }

    @Test
    void shouldAddToTheCountsOfEarlierFlushes() throws IOException, InterruptedException {
        // GIVEN
        assertThat(post(CHROME, event())).isEqualTo(202);
        counts.flush();

        // WHEN
        assertThat(post(CHROME, event(), INVALID)).isEqualTo(202);
        counts.flush();

        // THEN
        assertThat(jdbc.queryForMap("SELECT stored_events, rejected_events FROM ingest_daily_counts WHERE site_id = ?",
                site.site())).as("one row with both flushes").isEqualTo(Map.of("stored_events", 2L, "rejected_events", 1L));
    }
}
