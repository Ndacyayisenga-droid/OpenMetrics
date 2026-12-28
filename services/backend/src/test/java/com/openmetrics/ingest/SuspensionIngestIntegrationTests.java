package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.sites.trackingkeys.ResolvedTrackingKey;
import com.openmetrics.sites.trackingkeys.TrackingKeyLookup;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Suspensions in ingest (feature C9): the tracking-key lookup marks the keys of a suspended site, or of every site of a
 * suspended organization, and ingest refuses their events with {@code 403 ingest_suspended}; a lifted suspension stops
 * counting.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class SuspensionIngestIntegrationTests extends AbstractIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TrackingKeyLookup lookup;

    private TestSite site;

    @BeforeEach
    void createSite() {
        site = TestSite.create(jdbc, "shop.example.com");
    }

    @AfterEach
    void deleteSite() {
        site.delete(jdbc);
    }

    @Test
    void shouldRefuseTheEventsOfASuspendedSite() throws Exception {
        // GIVEN
        suspend(site.site(), null);

        // WHEN
        final HttpResponse<String> response = send();

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(403);
        assertThat(JSON.readTree(response.body()).get("code").asString()).isEqualTo("ingest_suspended");
    }

    @Test
    void shouldMarkEverySiteOfASuspendedOrganization() {
        // GIVEN
        suspend(null, null);

        // WHEN
        final ResolvedTrackingKey resolved = lookup.resolve(site.key()).orElseThrow();

        // THEN
        assertThat(resolved.suspended()).as("suspended with its organization").isTrue();
    }

    @Test
    void shouldNotMarkASiteWhoseSuspensionWasLiftedOrThatOfAnotherSite() {
        // GIVEN
        final UUID other = jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) "
                + "VALUES (?, 'Blog', 'Europe/Berlin') RETURNING id", UUID.class, site.organization());
        suspend(other, null);
        suspend(site.site(), "Spam stopped");

        // WHEN
        final ResolvedTrackingKey resolved = lookup.resolve(site.key()).orElseThrow();

        // THEN
        assertThat(resolved.suspended()).as("only another site is suspended, this one was lifted").isFalse();
    }

    @Test
    void shouldAcceptTheEventsOfASiteThatIsNotSuspended() throws Exception {
        // WHEN
        final HttpResponse<String> response = send();

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
    }

    private void suspend(final @Nullable UUID siteId, final @Nullable String lifted) {
        jdbc.update("""
                INSERT INTO suspensions (organization_id, site_id, reason, notice, created_by, lifted_at, lifted_by,
                                         lift_reason)
                VALUES (?, ?, 'Spam', 'Your site sends spam.', 'grace@staff.test',
                        CASE WHEN ?::text IS NULL THEN NULL ELSE now() END,
                        CASE WHEN ?::text IS NULL THEN NULL ELSE 'grace@staff.test' END, ?)
                """, site.organization(), siteId, lifted, lifted, lifted);
    }

    private HttpResponse<String> send() throws IOException, InterruptedException {
        final String event = "{\"event_id\":\"0193b9e2-6c1d-7a2b-8c3d-" + UUID.randomUUID().toString().substring(24)
                + "\",\"name\":\"signup\"}";
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(
                            URI.create("http://localhost:" + port + "/t/v1/events?key=" + site.key()))
                    .POST(BodyPublishers.ofString("{\"events\":[" + event + "]}"))
                    .header("Content-Type", "text/plain")
                    .header("Origin", "https://shop.example.com")
                    .build(), BodyHandlers.ofString());
        }
    }
}
