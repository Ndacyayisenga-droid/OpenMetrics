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
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Enrichment over HTTP (docs/ARCHITECTURE.md, sections 7.3 and 8.2): what reaches the {@link EventWriter} for a
 * request through a trusted proxy, with MaxMind's test database as the country database. The unit tests of each step
 * cover the cases; this test checks that the controller feeds them the request's client address, user agent and
 * site.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "openmetrics.ingest.trusted-proxies=127.0.0.1,::1",
    "openmetrics.ingest.geoip-database=src/test/resources/geoip/GeoIP2-Country-Test.mmdb"})
class EnrichmentIntegrationTests extends AbstractIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final String CHROME = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    /** Keeps what the endpoint writes instead of discarding it. */
    @TestConfiguration
    static class RecordingWriterConfiguration {

        @Bean
        @Primary
        RecordingWriter recordingWriter() {
            return new RecordingWriter();
        }
    }

    /** The events written, in order. */
    static final class RecordingWriter implements EventWriter {

        private final List<EnrichedEvent> events = new CopyOnWriteArrayList<>();

        @Override
        public void write(final EventSource source, final List<EnrichedEvent> written) {
            events.addAll(written);
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RecordingWriter writer;

    private TestSite site;

    @BeforeEach
    void createSite() {
        site = TestSite.create(jdbc, "shop.example.com");
        writer.events.clear();
    }

    @AfterEach
    void deleteSite() {
        site.delete(jdbc);
    }

    private HttpResponse<String> send(final String body, final String userAgent)
            throws IOException, InterruptedException {
        return send(body, userAgent, "81.2.69.142");
    }

    private HttpResponse<String> send(final String body, final String userAgent, final String forwardedFor)
            throws IOException, InterruptedException {
        final URI uri = URI.create("http://localhost:" + port + "/t/v1/events?key=" + site.key());
        return HTTP.send(HttpRequest.newBuilder(uri)
                .POST(BodyPublishers.ofString(body))
                .header("Content-Type", "text/plain")
                .header("Origin", "https://shop.example.com")
                .header("User-Agent", userAgent)
                .header("X-Forwarded-For", forwardedFor)
                .build(), BodyHandlers.ofString());
    }

    private static String pageview(final int n) {
        return "{\"events\":[{\"event_id\":\"0193b9e2-6c1d-7c4a-9f2e-00000000010" + n + "\","
                + "\"name\":\"pageview\",\"url\":\"https://shop.example.com/\"}]}";
    }

    @Test
    void shouldWriteEnrichedEventsWithoutTheQueryString() throws Exception {
        // GIVEN
        final String body = """
            {"events":[{"event_id":"0193b9e2-6c1d-7c4a-9f2e-000000000001","name":"pageview",
              "url":"https://shop.example.com/pricing?email=ada%40example.com&utm_source=newsletter&utm_medium=email&token=s3cret#top",
              "referrer":"https://www.google.com/search?q=private+words"}]}""";

        // WHEN
        final HttpResponse<String> response = send(body, CHROME);

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        assertThat(writer.events).hasSize(1);
        final EnrichedEvent event = writer.events.getFirst();
        assertThat(event.page()).isEqualTo(new PageUrls.Page("shop.example.com", "/pricing",
                new PageUrls.Utm("newsletter", "email", "", "", "")));
        assertThat(event.referrer()).isEqualTo(new PageUrls.Referrer("www.google.com", "/search"));
        assertThat(event.channel()).as("channel: utm_medium wins over the search referrer").isEqualTo("email");
        assertThat(event.countryCode()).as("country of the forwarded client").isEqualTo("GB");
        assertThat(event.agent()).as("Windows NT 10.0 is Windows 10 or 11, so no OS version")
                .isEqualTo(new UserAgents.Agent("Chrome", "131", "Windows", "", "desktop", false));
        assertThat(event.localDate()).as("local date in the site's timezone")
                .isEqualTo(LocalDate.ofInstant(event.timestamp(), ZoneId.of("Europe/Berlin")));
        assertThat(event.toString().replace(event.event().toString(), ""))
                .as("what is stored besides the validated event")
                .doesNotContain("ada", "s3cret", "private", "81.2.69.142", "#top");
    }

    @Test
    void shouldWriteBotEventsMarked() throws Exception {
        // GIVEN
        final String body = "{\"events\":[{\"event_id\":\"0193b9e2-6c1d-7c4a-9f2e-000000000002\","
                + "\"name\":\"pageview\",\"url\":\"https://shop.example.com/\"}]}";

        // WHEN
        final HttpResponse<String> response = send(body,
                "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)");

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        assertThat(writer.events).singleElement().satisfies(event -> {
            assertThat(event.agent().bot()).as("bot").isTrue();
            assertThat(event.channel()).isEqualTo("direct");
        });
    }

    @Test
    void shouldHashVisitorsWithTheSiteSaltOfTheLocalDate() throws Exception {
        // WHEN: the same client twice, then another address, then another browser
        send(pageview(1), CHROME, "81.2.69.142");
        send(pageview(2), CHROME, "81.2.69.142");
        send(pageview(3), CHROME, "89.160.20.112");
        send(pageview(4), CHROME + " Edg/131.0.0.0", "81.2.69.142");

        // THEN
        assertThat(writer.events).hasSize(4);
        final List<Long> visitors = writer.events.stream().map(EnrichedEvent::visitorId).toList();
        assertThat(visitors.get(1)).as("the same client").isEqualTo(visitors.get(0));
        assertThat(visitors.get(2)).as("another address").isNotEqualTo(visitors.get(0));
        assertThat(visitors.get(3)).as("another user agent").isNotEqualTo(visitors.get(0));
        final LocalDate localDate = writer.events.getFirst().localDate();
        assertThat(jdbc.queryForList("SELECT local_date FROM daily_salts WHERE site_id = ?", LocalDate.class,
                site.site())).as("one salt for the site's local date").containsExactly(localDate);
    }
}
