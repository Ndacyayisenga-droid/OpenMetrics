package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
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
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Server-side tracking (docs/ARCHITECTURE.md feature T5, sections 7.1 and 7.6) over HTTP: events sent with a secret
 * API key in {@code Authorization: Bearer} and the site's tracking key, with the keys in PostgreSQL and the events in
 * ClickHouse.
 *
 * <p>The tests trust the loopback address as a proxy, so each sends its own client address in
 * {@code X-Forwarded-For} and the limits per client of one test do not reach the others.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ServerTrackingIntegrationTests extends AbstractIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final SecureRandom RANDOM = new SecureRandom();

    /** Tracking requests per client and window in these tests. */
    private static final int PER_CLIENT = 3;

    /** Requests per API key and window in these tests. */
    private static final int PER_API_KEY = 10;

    private static final String CHROME = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like "
            + "Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static final AtomicInteger CLIENTS = new AtomicInteger();

    @DynamicPropertySource
    static void limits(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.ingest.rate-limit-per-client", () -> PER_CLIENT);
        registry.add("openmetrics.ingest.trusted-proxies", () -> "127.0.0.1/32,::1/128");
        registry.add("openmetrics.keys.rate-limit-per-key", () -> PER_API_KEY);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    private TestSite site;

    /** This test's client address, unique per test. */
    private String client;

    @BeforeEach
    void createSite() {
        site = TestSite.create(jdbc, "shop.example.com");
        client = "198.51.100." + CLIENTS.incrementAndGet();
    }

    @AfterEach
    void deleteSite() {
        site.delete(jdbc);
    }

    @Test
    void shouldStoreServerEventsWithTheirTimestampAndContextWithoutStoringTheContext() throws Exception {
        // GIVEN
        final String secret = apiKey(site.organization(), "events:write");
        final UUID id = eventId();
        final Instant timestamp = Instant.now().minus(Duration.ofDays(2)).truncatedTo(ChronoUnit.MILLIS);

        // WHEN: from a server, for a page of another host and with another Origin, which browsers may not use
        final HttpResponse<String> response = send(secret, site.key(), Map.of("Origin", "https://elsewhere.example"),
                event(id, "\"url\":\"https://elsewhere.example/checkout\",\"timestamp\":\"" + timestamp
                        + "\",\"context\":{\"ip\":\"203.0.113.77\",\"user_agent\":\"" + CHROME + "\"}"));

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        final Map<String, Object> row = row(id);
        assertThat(Instant.parse(row.get("ts").toString())).as("timestamp").isEqualTo(timestamp);
        assertThat(Instant.parse(row.get("received").toString())).as("received_at")
                .isCloseTo(Instant.now(), org.assertj.core.api.Assertions.within(1, ChronoUnit.MINUTES));
        assertThat(row.get("local_date").toString()).as("local date of the timestamp")
                .isEqualTo(timestamp.atZone(java.time.ZoneId.of("Europe/Berlin")).toLocalDate().toString());
        assertThat(row.get("browser")).as("browser from the context").isEqualTo("Chrome");
        assertThat(row.get("is_bot")).as("is_bot").isEqualTo(false);
        final String everything = new JdbcTemplate(clickHouse).queryForObject(
                "SELECT toString(tuple(*)) FROM events WHERE site_id = toUUID(?) AND event_id = toUUID(?)",
                String.class, site.site().toString(), id.toString());
        assertThat(everything).as("the stored event").doesNotContain("203.0.113.77").doesNotContain("Mozilla");
    }

    @Test
    void shouldGiveAServerEventTheVisitorIdOfTheBrowserWithTheSameAddressAndUserAgent() throws Exception {
        // GIVEN
        final String secret = apiKey(site.organization(), "events:write");
        final UUID browser = eventId();
        final UUID server = eventId();
        final UUID other = eventId();
        final UUID noContext = eventId();

        // WHEN
        final HttpResponse<String> fromBrowser = HTTP.send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/t/v1/events?key=" + site.key()))
                .POST(BodyPublishers.ofString("{\"events\":[" + event(browser, "") + "]}"))
                .header("Content-Type", "text/plain")
                .header("User-Agent", CHROME)
                .header("X-Forwarded-For", "203.0.113.5")
                .build(), BodyHandlers.ofString());
        final HttpResponse<String> fromServer = send(secret, site.key(), Map.of(),
                event(server, "\"context\":{\"ip\":\"203.0.113.5\",\"user_agent\":\"" + CHROME + "\"}"),
                event(other, "\"context\":{\"ip\":\"203.0.113.6\",\"user_agent\":\"" + CHROME + "\"}"),
                event(noContext, ""));

        // THEN
        assertThat(fromBrowser.statusCode()).as(fromBrowser.body()).isEqualTo(202);
        assertThat(fromServer.statusCode()).as(fromServer.body()).isEqualTo(202);
        assertThat(row(server).get("visitor")).as("visitor of the server event").isEqualTo(row(browser).get("visitor"));
        assertThat(row(other).get("visitor")).as("visitor of another address").isNotEqualTo(row(browser).get("visitor"));
        final Map<String, Object> withoutContext = row(noContext);
        assertThat(withoutContext.get("is_bot")).as("is_bot without a user agent").isEqualTo(false);
        assertThat(withoutContext.get("browser")).as("browser without a user agent").isEqualTo("");
        assertThat(withoutContext.get("country")).as("country without an address").isEqualTo("");
    }

    @Test
    void shouldRejectTimestampsOutsideTheWindowAndKeepTheContextOutOfDiagnostics() throws Exception {
        // GIVEN
        final String secret = apiKey(site.organization(), "events:write");
        final Instant now = Instant.now();

        // WHEN
        final HttpResponse<String> response = send(secret, site.key(), Map.of(),
                event(eventId(), "\"timestamp\":\"" + now.minus(Duration.ofDays(8)) + "\",\"context\":{\"ip\":"
                        + "\"203.0.113.88\",\"user_agent\":\"" + CHROME + "\"}"),
                event(eventId(), "\"timestamp\":\"" + now.plus(Duration.ofMinutes(10)) + "\""));

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(422);
        final JsonNode rejected = JSON.readTree(response.body()).get("rejected");
        assertThat(rejected.valueStream().map(issue -> issue.get("code").asString() + " "
                + issue.get("pointer").asString())).containsExactly(
                        "timestamp_out_of_range /events/0/timestamp", "timestamp_out_of_range /events/1/timestamp");
        assertThat(payloads(2)).hasSize(2).allSatisfy(payload -> assertThat(payload)
                .doesNotContain("203.0.113.88").doesNotContain("Mozilla").doesNotContain("context"));
    }

    @Test
    void shouldNeedTheTrackingKeyToChooseTheSite() throws Exception {
        // GIVEN
        final String secret = apiKey(site.organization(), "events:write");

        // WHEN
        final HttpResponse<String> response = send(secret, null, Map.of(), event(eventId(), ""));

        // THEN
        assertProblem(response, 401, "missing_key");
        assertThat(JSON.readTree(response.body()).get("detail").asString()).contains("with the API key");
    }

    @Test
    void shouldRefuseInvalidRevokedAndUnscopedKeysAndKeysOfAnotherOrganization() throws Exception {
        // GIVEN
        final String revoked = apiKey(site.organization(), "events:write");
        jdbc.update("UPDATE api_keys SET revoked_at = now() WHERE prefix = ?", revoked.substring(0, 14));
        final String statsOnly = apiKey(site.organization(), "stats:read");
        final TestSite other = TestSite.create(jdbc, "other.example.com");
        try {
            final String otherOrganization = apiKey(other.organization(), "events:write");

            // WHEN / THEN
            assertProblem(send("om_sk_" + "x".repeat(40), site.key(), Map.of(), event(eventId(), "")), 401,
                    "invalid_key");
            client = "198.51.100." + CLIENTS.incrementAndGet();
            assertProblem(send(revoked, site.key(), Map.of(), event(eventId(), "")), 401, "invalid_key");
            client = "198.51.100." + CLIENTS.incrementAndGet();
            assertProblem(send(statsOnly, site.key(), Map.of(), event(eventId(), "")), 403, "insufficient_scope");
            assertProblem(send(otherOrganization, site.key(), Map.of(), event(eventId(), "")), 401, "invalid_key");
            assertProblem(send("", site.key(), Map.of(), event(eventId(), "")), 401, "invalid_key");
            assertThat(eventCount()).as("events stored").isZero();
        } finally {
            other.delete(jdbc);
        }
    }

    @Test
    void shouldLimitServersPerApiKeyInsteadOfPerClient() throws Exception {
        // GIVEN
        final String secret = apiKey(site.organization(), "events:write");

        // WHEN
        for (int i = 0; i < PER_API_KEY; i++) {
            final HttpResponse<String> accepted = send(secret, site.key(), Map.of(), event(eventId(), ""));
            assertThat(accepted.statusCode()).as("request %d (%s)", i + 1, accepted.body()).isEqualTo(202);
        }
        final HttpResponse<String> limited = send(secret, site.key(), Map.of(), event(eventId(), ""));

        // THEN
        assertProblem(limited, 429, "rate_limited");
        assertThat(limited.headers().firstValue("RateLimit-Limit")).as("RateLimit-Limit")
                .hasValue(Integer.toString(PER_API_KEY));
        assertThat(limited.headers().firstValue("Retry-After")).as("Retry-After").isPresent();
        assertThat(JSON.readTree(limited.body()).get("detail").asString()).contains("API key");
    }

    @Test
    void shouldCountRefusedApiKeysAgainstTheClientAndThenRefuseTheClient() throws Exception {
        // GIVEN
        final String secret = apiKey(site.organization(), "events:write");
        for (int i = 0; i < PER_CLIENT; i++) {
            assertProblem(send("om_sk_" + "y".repeat(40), site.key(), Map.of(), event(eventId(), "")), 401,
                    "invalid_key");
        }

        // WHEN
        final HttpResponse<String> limited = send(secret, site.key(), Map.of(), event(eventId(), ""));

        // THEN
        assertProblem(limited, 429, "rate_limited");
        assertThat(JSON.readTree(limited.body()).get("detail").asString()).contains("client");
    }

    @Test
    void shouldAcceptLargerBodiesFromServersThanFromBrowsers() throws Exception {
        // GIVEN: about 40 KB, over the browser limit (32 KB) and under the server limit (512 KB)
        final String secret = apiKey(site.organization(), "events:write");
        final String padding = "a".repeat(1_000);
        final StringBuilder properties = new StringBuilder("\"properties\":{");
        for (int i = 0; i < 40; i++) {
            properties.append(i == 0 ? "" : ",").append("\"p").append(i).append("\":\"").append(padding).append('"');
        }
        properties.append('}');
        final String large = event(eventId(), properties.toString());

        // WHEN
        final HttpResponse<String> fromServer = send(secret, site.key(), Map.of(), large);
        final HttpResponse<String> fromBrowser = HTTP.send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/t/v1/events?key=" + site.key()))
                .POST(BodyPublishers.ofString("{\"events\":[" + large + "]}"))
                .header("Content-Type", "text/plain")
                .header("X-Forwarded-For", client)
                .build(), BodyHandlers.ofString());

        // THEN
        assertThat(fromServer.statusCode()).as(fromServer.body()).isEqualTo(202);
        assertProblem(fromBrowser, 413, "payload_too_large");
    }

    /** Stores an API key of the organization with the scope and returns its secret. */
    private String apiKey(final UUID organization, final String scope) {
        final StringBuilder secret = new StringBuilder("om_sk_");
        final String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        for (int i = 0; i < 40; i++) {
            secret.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        jdbc.update("INSERT INTO api_keys (organization_id, name, scopes, prefix, key_hash) VALUES (?, ?, ?, ?, ?)",
                organization, "Server", new String[] {scope}, secret.substring(0, 14), sha256(secret.toString()));
        return secret.toString();
    }

    private static byte[] sha256(final String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private HttpResponse<String> send(final String secret, final @Nullable String key,
            final Map<String, String> headers, final String... events) throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port
                        + "/t/v1/events" + (key == null ? "" : "?key=" + key)))
                .POST(BodyPublishers.ofString("{\"events\":[" + String.join(",", events) + "]}"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + secret)
                .header("User-Agent", "openmetrics-node/0.1")
                .header("X-Forwarded-For", client);
        headers.forEach(request::header);
        return HTTP.send(request.build(), BodyHandlers.ofString());
    }

    private static String event(final UUID id, final String members) {
        return "{\"event_id\":\"" + id + "\",\"name\":\"order_completed\"" + (members.isEmpty() ? "" : "," + members)
                + "}";
    }

    private static UUID eventId() {
        final String random = UUID.randomUUID().toString();
        return UUID.fromString("0193b9e2-6c1d-7" + random.substring(15, 18) + "-a" + random.substring(20));
    }

    private Map<String, Object> row(final UUID id) {
        return new JdbcTemplate(clickHouse).queryForMap("""
                SELECT formatDateTime(timestamp, '%Y-%m-%dT%H:%i:%S.%fZ', 'UTC') AS ts,
                       formatDateTime(received_at, '%Y-%m-%dT%H:%i:%S.%fZ', 'UTC') AS received,
                       toString(local_date) AS local_date, toString(visitor_id) AS visitor, browser, is_bot,
                       country_code AS country
                FROM events WHERE site_id = toUUID(?) AND event_id = toUUID(?)
                """, site.site().toString(), id.toString());
    }

    private long eventCount() {
        return new JdbcTemplate(clickHouse).queryForObject("SELECT count() FROM events WHERE site_id = toUUID(?)",
                Long.class, site.site().toString());
    }

    /** The diagnostics payloads of the site, read until {@code count} are there, for at most ten seconds. */
    private List<String> payloads(final int count) throws InterruptedException {
        final Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
        while (true) {
            final List<String> payloads = new JdbcTemplate(clickHouse).queryForList(
                    "SELECT payload FROM ingest_diagnostics WHERE site_id = toUUID(?)", String.class,
                    site.site().toString());
            if (payloads.size() >= count || Instant.now().isAfter(deadline)) {
                return payloads;
            }
            Thread.sleep(200);
        }
    }

    private static void assertProblem(final HttpResponse<String> response, final int status, final String code) {
        assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(status);
        assertThat(JSON.readTree(response.body()).get("code").asString()).as("reason code").isEqualTo(code);
    }
}
