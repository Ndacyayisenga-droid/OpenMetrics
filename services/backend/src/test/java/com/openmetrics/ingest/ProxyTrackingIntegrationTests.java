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
import tools.jackson.databind.json.JsonMapper;

/**
 * First-party proxies (docs/ARCHITECTURE.md feature T8, section 15.2) over HTTP: a site's own domain forwards the
 * browser's request to ingest, with a secret API key in {@code X-OM-Proxy-Key} and the visitor's address in
 * {@code X-OM-Client-IP}.
 *
 * <p>The tests trust the loopback address as ingest's own proxy, which sets {@code X-Forwarded-For} to the address of
 * the site's proxy. Each test has its own proxy and visitor addresses, so the limits per client of one test do not
 * reach the others.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ProxyTrackingIntegrationTests extends AbstractIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final SecureRandom RANDOM = new SecureRandom();

    /** Tracking requests per client and window in these tests (as in ServerTrackingIntegrationTests). */
    private static final int PER_CLIENT = 3;

    private static final String FIREFOX = "Mozilla/5.0 (Macintosh; Intel Mac OS X 14.7; rv:133.0) Gecko/20100101 "
            + "Firefox/133.0";

    private static final AtomicInteger ADDRESSES = new AtomicInteger();

    @DynamicPropertySource
    static void limits(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.ingest.rate-limit-per-client", () -> PER_CLIENT);
        registry.add("openmetrics.ingest.trusted-proxies", () -> "127.0.0.1/32,::1/128");
        registry.add("openmetrics.keys.rate-limit-per-key", () -> 10);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    private TestSite site;

    /** The address of this test's site proxy. */
    private String proxy;

    @BeforeEach
    void createSite() {
        site = TestSite.create(jdbc, "shop.example.com");
        proxy = "192.0.2." + ADDRESSES.incrementAndGet();
    }

    @AfterEach
    void deleteSite() {
        site.delete(jdbc);
    }

    @Test
    void shouldTellVisitorsApartBehindAProxyWithItsKey() throws Exception {
        // GIVEN
        final String secret = apiKey(site.organization(), "events:write");
        final String first = visitor();
        final String second = visitor();
        final UUID viaProxy = eventId();
        final UUID otherVisitor = eventId();
        final UUID direct = eventId();

        // WHEN: two visitors with the same browser through the proxy, and the first one without it
        final HttpResponse<String> one = send(secret, first, Map.of(), event(viaProxy));
        final HttpResponse<String> two = send(secret, second, Map.of(), event(otherVisitor));
        final HttpResponse<String> three = HTTP.send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/t/v1/events?key=" + site.key()))
                .POST(BodyPublishers.ofString("{\"events\":[" + event(direct) + "]}"))
                .header("Content-Type", "text/plain")
                .header("User-Agent", FIREFOX)
                .header("X-Forwarded-For", first)
                .build(), BodyHandlers.ofString());

        // THEN
        assertThat(one.statusCode()).as(one.body()).isEqualTo(202);
        assertThat(two.statusCode()).as(two.body()).isEqualTo(202);
        assertThat(three.statusCode()).as(three.body()).isEqualTo(202);
        assertThat(visitorId(otherVisitor)).as("another visitor through the proxy").isNotEqualTo(visitorId(viaProxy));
        assertThat(visitorId(direct)).as("the same visitor without the proxy").isEqualTo(visitorId(viaProxy));
        assertThat(browser(viaProxy)).as("browser of the forwarded User-Agent").isEqualTo("Firefox");
    }

    @Test
    void shouldMergeVisitorsBehindAProxyWithoutAKey() throws Exception {
        // GIVEN
        final UUID first = eventId();
        final UUID second = eventId();

        // WHEN
        final HttpResponse<String> one = send(null, visitor(), Map.of(), event(first));
        final HttpResponse<String> two = send(null, visitor(), Map.of(), event(second));

        // THEN: both come from the proxy's address
        assertThat(one.statusCode()).as(one.body()).isEqualTo(202);
        assertThat(two.statusCode()).as(two.body()).isEqualTo(202);
        assertThat(visitorId(second)).as("visitor of the second event").isEqualTo(visitorId(first));
    }

    @Test
    void shouldLimitEachVisitorInsteadOfTheProxy() throws Exception {
        // GIVEN
        final String secret = apiKey(site.organization(), "events:write");
        final String busy = visitor();
        for (int i = 0; i < PER_CLIENT; i++) {
            final HttpResponse<String> accepted = send(secret, busy, Map.of(), event(eventId()));
            assertThat(accepted.statusCode()).as("request %d (%s)", i + 1, accepted.body()).isEqualTo(202);
        }

        // WHEN
        final HttpResponse<String> limited = send(secret, busy, Map.of(), event(eventId()));
        final HttpResponse<String> other = send(secret, visitor(), Map.of(), event(eventId()));

        // THEN
        assertProblem(limited, 429, "rate_limited");
        assertThat(JSON.readTree(limited.body()).get("detail").asString()).contains("client");
        assertThat(other.statusCode()).as("another visitor of the same proxy (%s)", other.body()).isEqualTo(202);
    }

    @Test
    void shouldRefuseInvalidUnscopedAndForeignProxyKeys() throws Exception {
        // GIVEN
        final String revoked = apiKey(site.organization(), "events:write");
        jdbc.update("UPDATE api_keys SET revoked_at = now() WHERE prefix = ?", revoked.substring(0, 14));
        final String statsOnly = apiKey(site.organization(), "stats:read");
        final TestSite other = TestSite.create(jdbc, "other.example.com");
        try {
            final String otherOrganization = apiKey(other.organization(), "events:write");

            // WHEN / THEN
            assertProblem(send("om_sk_" + "x".repeat(40), visitor(), Map.of(), event(eventId())), 401, "invalid_key");
            assertProblem(send(revoked, visitor(), Map.of(), event(eventId())), 401, "invalid_key");
            proxy = "192.0.2." + ADDRESSES.incrementAndGet();
            assertProblem(send("", visitor(), Map.of(), event(eventId())), 401, "invalid_key");
            assertProblem(send(statsOnly, visitor(), Map.of(), event(eventId())), 403, "insufficient_scope");
            final HttpResponse<String> foreign = send(otherOrganization, visitor(), Map.of(), event(eventId()));
            assertProblem(foreign, 401, "invalid_key");
            assertThat(JSON.readTree(foreign.body()).get("detail").asString()).contains("another organization");
            assertThat(eventCount()).as("events stored").isZero();
        } finally {
            other.delete(jdbc);
        }
    }

    @Test
    void shouldCountInvalidProxyKeysAgainstTheProxyAndThenRefuseIt() throws Exception {
        // GIVEN
        final String secret = apiKey(site.organization(), "events:write");
        for (int i = 0; i < PER_CLIENT; i++) {
            assertProblem(send("om_sk_" + "y".repeat(40), visitor(), Map.of(), event(eventId())), 401,
                    "invalid_key");
        }

        // WHEN: the proxy's own address is used up, even for a working key
        final HttpResponse<String> limited = send(secret, visitor(), Map.of(), event(eventId()));

        // THEN
        assertProblem(limited, 429, "rate_limited");
    }

    @Test
    void shouldStillCheckTheOriginAndTheHostnamesOfTheEvents() throws Exception {
        // GIVEN
        final String secret = apiKey(site.organization(), "events:write");

        // WHEN
        final HttpResponse<String> otherOrigin = send(secret, visitor(),
                Map.of("Origin", "https://elsewhere.example"), event(eventId()));
        final HttpResponse<String> otherUrl = send(secret, visitor(), Map.of(),
                "{\"event_id\":\"" + eventId() + "\",\"name\":\"pageview\",\"url\":\"https://elsewhere.example/\"}");

        // THEN
        assertProblem(otherOrigin, 403, "origin_not_allowed");
        assertProblem(otherUrl, 422, "events_rejected");
        assertThat(JSON.readTree(otherUrl.body()).get("rejected").get(0).get("code").asString())
                .isEqualTo("hostname_not_allowed");
    }

    @Test
    void shouldIgnoreTheProxyKeyOfAServerRequest() throws Exception {
        // GIVEN
        final String secret = apiKey(site.organization(), "events:write");

        // WHEN: a bearer key and a proxy key that does not work
        final HttpResponse<String> response = send("om_sk_" + "z".repeat(40), visitor(),
                Map.of("Authorization", "Bearer " + secret), event(eventId()));

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
    }

    /** A new visitor address, in a /64 network of its own (the limit per client counts per /64 network). */
    private static String visitor() {
        return "2001:db8:7:" + Integer.toHexString(ADDRESSES.incrementAndGet()) + "::1";
    }

    private String apiKey(final UUID organization, final String scope) {
        final StringBuilder secret = new StringBuilder("om_sk_");
        final String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        for (int i = 0; i < 40; i++) {
            secret.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        jdbc.update("INSERT INTO api_keys (organization_id, name, scopes, prefix, key_hash) VALUES (?, ?, ?, ?, ?)",
                organization, "Proxy", new String[] {scope}, secret.substring(0, 14), sha256(secret.toString()));
        return secret.toString();
    }

    private static byte[] sha256(final String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Sends a browser's request as the site's proxy forwards it: the browser's headers, the visitor's address, and
     * the proxy key if there is one.
     */
    private HttpResponse<String> send(final @Nullable String proxyKey, final String visitor,
            final Map<String, String> headers, final String... events) throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port
                        + "/t/v1/events?key=" + site.key()))
                .POST(BodyPublishers.ofString("{\"events\":[" + String.join(",", events) + "]}"))
                .header("Content-Type", "text/plain")
                .header("User-Agent", FIREFOX)
                .header("Origin", headers.getOrDefault("Origin", "https://shop.example.com"))
                // Ingest's reverse proxy replaces an X-Forwarded-For it does not trust: the visitor is not in it.
                .header("X-Forwarded-For", proxy)
                .header("X-OM-Client-IP", visitor);
        if (proxyKey != null) {
            request.header("X-OM-Proxy-Key", proxyKey);
        }
        headers.forEach((name, value) -> {
            if (!"Origin".equals(name)) {
                request.header(name, value);
            }
        });
        return HTTP.send(request.build(), BodyHandlers.ofString());
    }

    private static String event(final UUID id) {
        return "{\"event_id\":\"" + id + "\",\"name\":\"pageview\",\"url\":\"https://shop.example.com/\"}";
    }

    private static UUID eventId() {
        final String random = UUID.randomUUID().toString();
        return UUID.fromString("0193b9e2-6c1d-7" + random.substring(15, 18) + "-a" + random.substring(20));
    }

    private String visitorId(final UUID id) {
        return column(id, "toString(visitor_id)");
    }

    private String browser(final UUID id) {
        return column(id, "browser");
    }

    private String column(final UUID id, final String column) {
        return new JdbcTemplate(clickHouse).queryForObject("SELECT " + column
                + " FROM events WHERE site_id = toUUID(?) AND event_id = toUUID(?)", String.class,
                site.site().toString(), id.toString());
    }

    private long eventCount() {
        return new JdbcTemplate(clickHouse).queryForObject("SELECT count() FROM events WHERE site_id = toUUID(?)",
                Long.class, site.site().toString());
    }

    private static void assertProblem(final HttpResponse<String> response, final int status, final String code) {
        assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(status);
        assertThat(JSON.readTree(response.body()).get("code").asString()).as("reason code").isEqualTo(code);
    }
}
