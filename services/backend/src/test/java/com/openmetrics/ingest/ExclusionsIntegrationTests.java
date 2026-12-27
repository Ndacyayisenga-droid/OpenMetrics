package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.usage.UsageMetering;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * Exclusions over HTTP (docs/ARCHITECTURE.md features T10 and T11): events on a site's excluded paths, from its
 * excluded IP ranges and, when it honours them, from browsers sending Do-Not-Track or Global Privacy Control are
 * acknowledged, never stored, counted as excluded in {@code ingest_daily_counts} and not metered. Loopback is a trusted
 * proxy here, so {@code X-Forwarded-For} stands for the visitor's address.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "openmetrics.ingest.rate-limit-per-client=1000000", "openmetrics.ingest.rate-limit-per-key=1000000",
    "openmetrics.ingest.trusted-proxies=127.0.0.1/32,::1/128", "openmetrics.ingest.key-cache-ttl=1s"})
class ExclusionsIntegrationTests extends AbstractIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String CHROME = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private IngestCounts counts;

    @Autowired
    private UsageMetering metering;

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
    void shouldAcknowledgeButNeitherStoreNorMeterExcludedEvents() throws IOException, InterruptedException {
        // GIVEN
        exclude(new String[] {"/admin/**"}, new String[] {"203.0.113.0/24", "2001:db8:1234::/48"});
        final UUID kept = eventId();

        // WHEN
        final HttpResponse<String> mixed = browser("198.51.100.7", pageview(kept, "/pricing?plan=pro"),
                pageview(eventId(), "/admin/users/1"));
        final HttpResponse<String> office = browser("203.0.113.9", pageview(eventId(), "/pricing"));
        final HttpResponse<String> officeV6 = browser("2001:db8:1234:5::1", pageview(eventId(), "/pricing"));
        counts.flush();
        metering.closeOpenDays(site.site());

        // THEN
        assertThat(mixed.statusCode()).as("status code of %s", mixed.body()).isEqualTo(202);
        assertThat(accepted(mixed)).as("acknowledged events of the mixed batch").isEqualTo(2);
        assertThat(office.statusCode()).as("status code of %s", office.body()).isEqualTo(202);
        assertThat(accepted(office)).as("acknowledged events from the office").isEqualTo(1);
        assertThat(accepted(officeV6)).as("acknowledged events from the office's IPv6 network").isEqualTo(1);
        assertThat(storedIds()).as("stored events").containsExactly(kept.toString());
        final LocalDate today = LocalDate.now(ZoneOffset.UTC);
        assertThat(jdbc.queryForMap("""
                SELECT stored_events, bot_events, retried_events, rejected_events, excluded_events
                FROM ingest_daily_counts WHERE site_id = ? AND day = ?
                """, site.site(), Date.valueOf(today))).as("ingest counts").isEqualTo(Map.of("stored_events", 1L,
                "bot_events", 0L, "retried_events", 0L, "rejected_events", 0L, "excluded_events", 3L));
        assertThat(jdbc.queryForObject("""
                SELECT billable_events FROM usage_daily WHERE site_id = ? AND day = ?
                """, Long.class, site.site(), Date.valueOf(today))).as("billable events").isEqualTo(1L);
    }

    @Test
    void shouldStillRejectInvalidEventsNextToExcludedOnes() throws IOException, InterruptedException {
        // GIVEN
        exclude(new String[] {"/admin/**"}, new String[0]);

        // WHEN
        final HttpResponse<String> response = browser("198.51.100.8", pageview(eventId(), "/admin"),
                "{\"event_id\":\"not-an-id\",\"name\":\"pageview\"}");
        counts.flush();

        // THEN
        assertThat(response.statusCode()).as("status code of %s", response.body()).isEqualTo(202);
        assertThat(accepted(response)).as("acknowledged events").isEqualTo(1);
        assertThat(JSON.readTree(response.body()).get("rejected").size()).as("rejected events").isEqualTo(1);
        assertThat(storedIds()).as("stored events").isEmpty();
        assertThat(jdbc.queryForMap("SELECT rejected_events, excluded_events FROM ingest_daily_counts WHERE site_id = ?",
                site.site())).as("ingest counts").isEqualTo(Map.of("rejected_events", 1L, "excluded_events", 1L));
    }

    @Test
    void shouldMatchServerEventsByTheirContextAddress() throws IOException, InterruptedException {
        // GIVEN the server itself sends from an excluded address
        exclude(new String[0], new String[] {"203.0.113.0/24"});
        final String secret = apiKey("events:write");
        final UUID visitor = eventId();
        final UUID withoutContext = eventId();

        // WHEN
        final HttpResponse<String> response = server(secret, "203.0.113.50",
                serverEvent(visitor, "\"context\":{\"ip\":\"198.51.100.20\",\"user_agent\":\"" + CHROME + "\"}"),
                serverEvent(eventId(), "\"context\":{\"ip\":\"203.0.113.21\",\"user_agent\":\"" + CHROME + "\"}"),
                serverEvent(withoutContext, ""));

        // THEN only the event whose context address is in the range is excluded
        assertThat(response.statusCode()).as("status code of %s", response.body()).isEqualTo(202);
        assertThat(accepted(response)).as("acknowledged events").isEqualTo(3);
        assertThat(storedIds()).as("stored events").containsExactlyInAnyOrder(visitor.toString(),
                withoutContext.toString());
    }

    @Test
    void shouldApplyAChangeOnceTheKeyCacheExpires() throws IOException, InterruptedException {
        // GIVEN a key resolved before the site excluded anything
        final UUID before = eventId();
        assertThat(browser("198.51.100.9", pageview(before, "/admin")).statusCode()).isEqualTo(202);

        // WHEN
        exclude(new String[] {"/admin"}, new String[0]);
        Thread.sleep(1500);
        browser("198.51.100.9", pageview(eventId(), "/admin"));

        // THEN
        assertThat(storedIds()).as("stored events").containsExactly(before.toString());
    }

    @Test
    void shouldDropRequestsWithDoNotTrackOrGpcWhenTheSiteHonoursThem() throws IOException, InterruptedException {
        // GIVEN
        jdbc.update("UPDATE sites SET respect_dnt = true WHERE id = ?", site.site());
        final UUID noSignal = eventId();
        final UUID signalOff = eventId();

        // WHEN
        final HttpResponse<String> dnt = browser("198.51.100.10", Map.of("DNT", "1"), pageview(eventId(), "/"),
                pageview(eventId(), "/pricing"));
        final HttpResponse<String> gpc = browser("198.51.100.11", Map.of("Sec-GPC", "1"), pageview(eventId(), "/"));
        browser("198.51.100.12", Map.of(), pageview(noSignal, "/"));
        browser("198.51.100.13", Map.of("DNT", "0"), pageview(signalOff, "/"));
        counts.flush();
        metering.closeOpenDays(site.site());

        // THEN the signalled events are acknowledged, not stored, counted as excluded and not billed
        assertThat(dnt.statusCode()).as("status code of %s", dnt.body()).isEqualTo(202);
        assertThat(accepted(dnt)).as("acknowledged events with DNT").isEqualTo(2);
        assertThat(gpc.statusCode()).as("status code of %s", gpc.body()).isEqualTo(202);
        assertThat(accepted(gpc)).as("acknowledged events with Sec-GPC").isEqualTo(1);
        assertThat(storedIds()).as("stored events").containsExactlyInAnyOrder(noSignal.toString(),
                signalOff.toString());
        final LocalDate today = LocalDate.now(ZoneOffset.UTC);
        assertThat(jdbc.queryForObject("SELECT excluded_events FROM ingest_daily_counts WHERE site_id = ?", Long.class,
                site.site())).as("excluded events").isEqualTo(3L);
        assertThat(jdbc.queryForObject("""
                SELECT billable_events FROM usage_daily WHERE site_id = ? AND day = ?
                """, Long.class, site.site(), Date.valueOf(today))).as("billable events").isEqualTo(2L);
    }

    @Test
    void shouldStoreEventsWithDoNotTrackOrGpcWhenTheSiteDoesNotHonourThem() throws IOException, InterruptedException {
        // GIVEN a site with the default setting
        final UUID dnt = eventId();
        final UUID gpc = eventId();

        // WHEN
        browser("198.51.100.14", Map.of("DNT", "1"), pageview(dnt, "/"));
        browser("198.51.100.15", Map.of("Sec-GPC", "1"), pageview(gpc, "/"));

        // THEN
        assertThat(storedIds()).as("stored events").containsExactlyInAnyOrder(dnt.toString(), gpc.toString());
    }

    private void exclude(final String[] paths, final String[] ranges) {
        jdbc.update("UPDATE sites SET excluded_paths = ?, excluded_ip_ranges = ? WHERE id = ?", paths, ranges,
                site.site());
    }

    private List<String> storedIds() {
        return new JdbcTemplate(clickHouse).queryForList("""
                SELECT toString(event_id) FROM events WHERE site_id = toUUID(?) ORDER BY event_id
                """, String.class, site.site().toString());
    }

    private static int accepted(final HttpResponse<String> response) {
        return JSON.readTree(response.body()).get("accepted").asInt();
    }

    private static String pageview(final UUID id, final String path) {
        return "{\"event_id\":\"" + id + "\",\"name\":\"pageview\",\"url\":\"https://shop.example.com" + path + "\"}";
    }

    private static String serverEvent(final UUID id, final String members) {
        return "{\"event_id\":\"" + id + "\",\"name\":\"order_completed\",\"url\":\"https://shop.example.com/checkout\""
                + (members.isEmpty() ? "" : "," + members) + "}";
    }

    private static UUID eventId() {
        final String random = UUID.randomUUID().toString();
        return UUID.fromString("0193b9e2-6c1d-7" + random.substring(15, 18) + "-a" + random.substring(20));
    }

    private HttpResponse<String> browser(final String visitor, final String... events)
            throws IOException, InterruptedException {
        return browser(visitor, Map.of(), events);
    }

    private HttpResponse<String> browser(final String visitor, final Map<String, String> headers,
            final String... events) throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/t/v1/events?key=" + site.key()))
                .header("Origin", "https://shop.example.com")
                .header("Content-Type", "text/plain")
                .header("User-Agent", CHROME)
                .header("X-Forwarded-For", visitor);
        headers.forEach(request::header);
        return HTTP.send(request.POST(BodyPublishers.ofString("{\"events\":[" + String.join(",", events) + "]}"))
                .build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> server(final String secret, final String connection, final String... events)
            throws IOException, InterruptedException {
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/t/v1/events?key=" + site.key()))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + secret)
                .header("User-Agent", "openmetrics-node/0.1")
                .header("X-Forwarded-For", connection)
                .POST(BodyPublishers.ofString("{\"events\":[" + String.join(",", events) + "]}"))
                .build(), BodyHandlers.ofString());
    }

    private String apiKey(final String scope) {
        final StringBuilder secret = new StringBuilder("om_sk_");
        final String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        for (int i = 0; i < 40; i++) {
            secret.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        jdbc.update("INSERT INTO api_keys (organization_id, name, scopes, prefix, key_hash) VALUES (?, ?, ?, ?, ?)",
                site.organization(), "Server", new String[] {scope}, secret.substring(0, 14), sha256(secret.toString()));
        return secret.toString();
    }

    private static byte[] sha256(final String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
