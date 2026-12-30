package com.openmetrics.explorer;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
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
 * The Event Explorer (docs/ARCHITECTURE.md feature D1, #118) over HTTP: events sent through the tracking endpoint and
 * written to ClickHouse are listed, newest first, and streamed as server-sent events within seconds.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ExplorerIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    /** Streams per user in these tests. */
    private static final int STREAMS_PER_USER = 2;

    private static final String FIREFOX = "Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0";

    @DynamicPropertySource
    static void properties(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
        registry.add("openmetrics.explorer.poll-interval", () -> "200ms");
        registry.add("openmetrics.explorer.heartbeat-interval", () -> "1s");
        registry.add("openmetrics.explorer.streams-per-user", () -> STREAMS_PER_USER);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private EventFeed feed;

    private final List<UUID> sites = new ArrayList<>();

    private final List<CompletableFuture<?>> streams = new ArrayList<>();

    private String user;

    private UUID site;

    private String trackingKey;

    @BeforeEach
    void signUpWithASite() throws IOException, InterruptedException {
        user = signedUp();
        site = site(user);
        trackingKey = json(get("/api/v1/sites/" + site + "/tracking-keys", user)).get("data").get(0).get("key")
                .asString();
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        streams.forEach(stream -> stream.cancel(true));
        for (final UUID id : sites) {
            new JdbcTemplate(clickHouse).update("DELETE FROM events WHERE site_id = ?", id.toString());
        }
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID id : users) {
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, id);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    @Test
    void shouldListTrackedEventsWithTheirEnrichmentAndProperties() throws IOException, InterruptedException {
        // GIVEN
        final UUID id = eventId();
        track("{\"event_id\":\"" + id + "\",\"name\":\"signup\",\"url\":\"https://shop.example.com/signup?ref=x\","
                + "\"referrer\":\"https://www.google.com/search?q=shop\",\"properties\":{\"plan\":\"pro\","
                + "\"seats\":3,\"trial\":false,\"tags\":[\"a\",\"b\"],\"coupon\":null,\"cart\":{\"value\":49.5}},"
                + "\"revenue\":{\"amount\":\"49.99\",\"currency\":\"EUR\"}}");

        // WHEN
        final HttpResponse<String> response = get("/api/v1/sites/" + site + "/events", user);

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        final JsonNode event = json(response).get("data").get(0);
        assertThat(event.get("event_id").asString()).isEqualTo(id.toString());
        assertThat(event.get("name").asString()).isEqualTo("signup");
        assertThat(event.get("environment").asString()).isEqualTo("production");
        assertThat(event.get("page")).as("page without the query").isEqualTo(JSON.readTree(
                "{\"hostname\":\"shop.example.com\",\"path\":\"/signup\"}"));
        assertThat(event.get("referrer").get("hostname").asString()).isEqualTo("www.google.com");
        assertThat(event.get("channel").asString()).isEqualTo("organic_search");
        assertThat(event.get("browser").asString()).isEqualTo("Firefox");
        assertThat(event.get("device_type").asString()).isEqualTo("desktop");
        assertThat(event.get("is_bot").asBoolean()).isFalse();
        assertThat(event.get("properties")).as("properties").isEqualTo(JSON.readTree(
                "{\"plan\":\"pro\",\"seats\":3,\"cart.value\":49.5,\"trial\":false,\"tags\":[\"a\",\"b\"],"
                        + "\"coupon\":null}"));
        assertThat(event.get("revenue").get("currency").asString()).isEqualTo("EUR");
        assertThat(Double.parseDouble(event.get("revenue").get("amount").asString())).isEqualTo(49.99);
        assertThat(event.get("schema_version").isNull()).as("schema_version").isTrue();
        assertThat(event.get("validation_status").asString()).isEqualTo("unvalidated");
        assertThat(Instant.parse(event.get("received_at").asString())).isCloseTo(Instant.now(),
                org.assertj.core.api.Assertions.within(1, ChronoUnit.MINUTES));
        assertThat(response.body()).as("no hashes or addresses").doesNotContain("visitor", "127.0.0.1", "Mozilla");
    }

    @Test
    void shouldListTheLastSevenDaysNewestFirstInPagesAndByName() throws IOException, InterruptedException {
        // GIVEN: events received over time, one 8 days ago and one in another environment
        final Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        final UUID old = insert("pageview", "production", now.minus(Duration.ofDays(8)));
        final UUID first = insert("pageview", "production", now.minus(Duration.ofDays(6)));
        final UUID second = insert("signup", "production", now.minus(Duration.ofHours(1)));
        final UUID third = insert("pageview", "production", now.minus(Duration.ofMinutes(1)));
        final UUID staging = insert("pageview", "staging", now.minus(Duration.ofMinutes(2)));

        // WHEN
        final JsonNode page1 = json(get("/api/v1/sites/" + site + "/events?limit=2", user));
        final JsonNode page2 = json(get("/api/v1/sites/" + site + "/events?limit=2&cursor="
                + page1.get("next_cursor").asString(), user));
        final JsonNode signups = json(get("/api/v1/sites/" + site + "/events?event_name=signup", user));

        // THEN
        assertThat(ids(page1)).as("newest first").containsExactly(third.toString(), second.toString());
        assertThat(ids(page2)).as("second page").containsExactly(first.toString());
        assertThat(page2.get("next_cursor").isNull()).as("last page").isTrue();
        assertThat(ids(signups)).as("by name").containsExactly(second.toString());
        assertThat(Stream.of(page1, page2).flatMap(page -> ids(page).stream()))
                .doesNotContain(old.toString(), staging.toString());
    }

    @Test
    void shouldListOnlyTheEventsOfTheWindowAndFilters() throws IOException, InterruptedException {
        // GIVEN: events on several pages, countries and properties, one received two hours ago
        final Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        final UUID pricing = enriched(now.minus(Duration.ofMinutes(1)), "/Pricing/Teams", "DE",
                "map('plan', 'pro')", "map()", "map()", "map()");
        final UUID docs = enriched(now.minus(Duration.ofMinutes(2)), "/docs", "FR", "map()",
                "map('seats', toFloat64(5))", "map('trial', true)", "map('tags', ['a', 'b'])");
        final UUID earlier = enriched(now.minus(Duration.ofHours(2)), "/pricing", "DE", "map()", "map()", "map()",
                "map()");
        final String events = "/api/v1/sites/" + site + "/events?";

        // WHEN / THEN
        assertThat(ids(json(get(events + "path=pricing", user)))).as("path, ignoring case")
                .containsExactly(pricing.toString(), earlier.toString());
        assertThat(ids(json(get(events + "path=pricing&window=1h", user)))).as("in the last hour")
                .containsExactly(pricing.toString());
        assertThat(ids(json(get(events + "window=24h", user)))).as("in the last day")
                .containsExactly(pricing.toString(), docs.toString(), earlier.toString());
        assertThat(ids(json(get(events + "country=FR", user)))).as("country").containsExactly(docs.toString());
        assertThat(ids(json(get(events + "country=DE&property=plan:pro", user)))).as("string property")
                .containsExactly(pricing.toString());
        assertThat(ids(json(get(events + "property=seats:5.0", user)))).as("number property")
                .containsExactly(docs.toString());
        assertThat(ids(json(get(events + "property=trial:true", user)))).as("boolean property")
                .containsExactly(docs.toString());
        assertThat(ids(json(get(events + "property=tags:b", user)))).as("array property")
                .containsExactly(docs.toString());
        assertThat(ids(json(get(events + "property=plan:free", user)))).as("another value").isEmpty();
        assertProblem(get(events + "window=30d", user), 422, "validation_failed");
        assertProblem(get(events + "country=de", user), 422, "validation_failed");
        assertProblem(get(events + "property=plan", user), 422, "validation_failed");
    }

    /** A pageview with a path, country and properties (ClickHouse map expressions), received at a time. */
    private UUID enriched(final Instant received, final String path, final String country, final String strings,
            final String numbers, final String booleans, final String arrays) {
        final UUID id = eventId();
        new JdbcTemplate(clickHouse).update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,
                    pathname, country_code, props_string, props_number, props_bool, props_array)
                SELECT toUUID(?), 'production', toDate(?), fromUnixTimestamp64Milli(?), fromUnixTimestamp64Milli(?),
                    toUUID(?), 'pageview', ?, ?, %s, %s, %s, %s
                """.formatted(strings, numbers, booleans, arrays), site.toString(),
                received.atOffset(ZoneOffset.UTC).toLocalDate().toString(), received.toEpochMilli(),
                received.toEpochMilli(), id.toString(), path, country);
        return id;
    }

    @Test
    void shouldPageThroughEventsReceivedAtTheSameTimeAndWithEarlierLocalDates()
            throws IOException, InterruptedException {
        // GIVEN: three events received in the same millisecond, and one whose local date lies a day before its
        // receive date (a visitor west of UTC) near the start of the window
        final Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        // IDs that differ in the last digit only, so their order is the same however ClickHouse compares UUIDs
        final String prefix = eventId().toString().substring(0, 35);
        final List<String> same = Stream.of("1", "3", "2").map(last -> insert("tie", "production", now,
                now.atOffset(ZoneOffset.UTC).toLocalDate(), UUID.fromString(prefix + last))).map(UUID::toString)
                .sorted(Comparator.reverseOrder()).toList();
        final Instant early = now.minus(Duration.ofDays(7)).plus(Duration.ofHours(1));
        final UUID west = insert("west", "production", early, early.atOffset(ZoneOffset.UTC).toLocalDate()
                .minusDays(1));

        // WHEN
        final List<String> paged = new ArrayList<>();
        String cursor = "";
        for (int page = 0; page < 3; page++) {
            final JsonNode body = json(get("/api/v1/sites/" + site + "/events?event_name=tie&limit=1" + cursor,
                    user));
            paged.addAll(ids(body));
            cursor = body.get("next_cursor").isNull() ? "" : "&cursor=" + body.get("next_cursor").asString();
        }
        final JsonNode wests = json(get("/api/v1/sites/" + site + "/events?event_name=west", user));

        // THEN
        assertThat(paged).as("each tied event once, by event ID").containsExactlyElementsOf(same);
        assertThat(ids(wests)).as("found despite its earlier local date").containsExactly(west.toString());
    }

    @Test
    void shouldRefuseOtherSitesUnknownEnvironmentsAndInvalidQueries() throws IOException, InterruptedException {
        // GIVEN
        final UUID other = site(signedUp());

        // WHEN / THEN
        assertProblem(get("/api/v1/sites/" + other + "/events", user), 404, "not_found");
        assertProblem(get("/api/v1/sites/" + site + "/events?environment=staging", user), 404, "not_found");
        assertProblem(get("/api/v1/sites/" + site + "/events?cursor=bm9wZQ", user), 422, "validation_failed");
        assertProblem(get("/api/v1/sites/" + site + "/events?limit=101", user), 422, "validation_failed");
        assertProblem(get("/api/v1/sites/" + site + "/events?event_name=no%20spaces", user), 422,
                "validation_failed");
        assertProblem(stream(other, "", user, line -> { }).join(), 404, "not_found");
        assertProblem(stream(site, "?event_name=no%20spaces", user, line -> { }).join(), 422,
                "validation_failed");
        assertProblem(stream(site, "?property=no-colon", user, line -> { }).join(), 422, "validation_failed");
    }

    @Test
    void shouldStreamNewEventsWithinSeconds() throws Exception {
        // GIVEN: a stream that already got its first line, and an event from before it
        final UUID before = eventId();
        track("{\"event_id\":\"" + before + "\",\"name\":\"signup\"}");
        final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        final CompletableFuture<HttpResponse<Void>> response = stream(site, "", user, lines::add);
        assertThat(lines.poll(10, TimeUnit.SECONDS)).as("first line").isEqualTo(":connected");

        // WHEN
        final UUID id = eventId();
        final Instant sent = Instant.now();
        track("{\"event_id\":\"" + id + "\",\"name\":\"signup\",\"properties\":{\"plan\":\"pro\"}}");

        // THEN
        final List<String> message = nextEvent(lines);
        assertThat(Duration.between(sent, Instant.now())).as("delay").isLessThan(Duration.ofSeconds(5));
        assertThat(message).contains("event:event", "id:" + id);
        final JsonNode data = JSON.readTree(message.stream().filter(line -> line.startsWith("data:")).findFirst()
                .orElseThrow().substring("data:".length()));
        assertThat(data.get("event_id").asString()).isEqualTo(id.toString());
        assertThat(data.get("properties").get("plan").asString()).isEqualTo("pro");
        assertThat(String.join("\n", lines)).as("the older event is not sent").doesNotContain(before.toString());
        assertThat(response.isDone()).as("the stream stays open").isFalse();
    }

    @Test
    void shouldStreamOnlyTheEventsOfTheNameAndKeepIdleStreamsAlive() throws Exception {
        // GIVEN
        final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        stream(site, "?event_name=signup", user, lines::add);
        assertThat(lines.poll(10, TimeUnit.SECONDS)).isEqualTo(":connected");

        // WHEN
        final UUID other = eventId();
        final UUID signup = eventId();
        track("{\"event_id\":\"" + other + "\",\"name\":\"checkout\"}",
                "{\"event_id\":\"" + signup + "\",\"name\":\"signup\"}");

        // THEN
        final List<String> message = nextEvent(lines);
        assertThat(message).contains("id:" + signup);
        assertThat(String.join("\n", lines)).doesNotContain(other.toString());
        final List<String> later = new ArrayList<>();
        final long until = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        while (System.nanoTime() < until) {
            final @Nullable String line = lines.poll(100, TimeUnit.MILLISECONDS);
            if (line != null) {
                later.add(line);
            }
        }
        assertThat(later).as("heartbeats while idle").contains(":heartbeat");
    }

    @Test
    void shouldLimitTheStreamsOfAUserAndFreeThemWhenTheyClose() throws Exception {
        // GIVEN
        final List<CompletableFuture<HttpResponse<Void>>> open = new ArrayList<>();
        for (int i = 0; i < STREAMS_PER_USER; i++) {
            final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
            open.add(stream(site, "", user, lines::add));
            assertThat(lines.poll(10, TimeUnit.SECONDS)).isEqualTo(":connected");
        }

        // WHEN
        final HttpResponse<Void> refused = stream(site, "", user, line -> { }).join();
        open.forEach(stream -> stream.cancel(true));
        streams.clear();

        // THEN
        assertThat(refused.statusCode()).isEqualTo(429);
        assertThat(refused.headers().firstValue("Retry-After")).isPresent();
        final long until = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (feed.streams() > 0 && System.nanoTime() < until) {
            Thread.sleep(100);
        }
        assertThat(feed.streams()).as("closed streams are freed").isZero();
        assertThat(feed.watched()).as("unwatched sites are dropped").isZero();
    }

    private List<String> nextEvent(final BlockingQueue<String> lines) throws InterruptedException {
        final List<String> message = new ArrayList<>();
        final long until = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < until) {
            final @Nullable String line = lines.poll(100, TimeUnit.MILLISECONDS);
            if (line == null) {
                continue;
            }
            if (line.isEmpty()) {
                if (message.stream().anyMatch(part -> part.startsWith("event:"))) {
                    return message;
                }
                message.clear();
            } else {
                message.add(line);
            }
        }
        throw new AssertionError("no event within 10 seconds, got " + message);
    }

    /** Opens a stream; its lines go to the consumer while it is open. Problems are read whole. */
    private CompletableFuture<HttpResponse<Void>> stream(final UUID siteId, final String query, final String token,
            final java.util.function.Consumer<String> consumer) {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/sites/"
                        + siteId + "/events/stream" + query))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "text/event-stream")
                .GET()
                .build();
        final List<String> body = new ArrayList<>();
        final CompletableFuture<HttpResponse<Void>> response = HTTP.sendAsync(request,
                HttpResponse.BodyHandlers.fromLineSubscriber(new java.util.concurrent.Flow.Subscriber<String>() {
                    @Override
                    public void onSubscribe(final java.util.concurrent.Flow.Subscription subscription) {
                        subscription.request(Long.MAX_VALUE);
                    }

                    @Override
                    public void onNext(final String line) {
                        body.add(line);
                        consumer.accept(line.replace(": ", ":"));
                    }

                    @Override
                    public void onError(final Throwable throwable) {
                    }

                    @Override
                    public void onComplete() {
                    }
                }));
        streams.add(response);
        return response.thenApply(done -> {
            problems.put(done, String.join("\n", body));
            return done;
        });
    }

    private final Map<HttpResponse<?>, String> problems = new java.util.concurrent.ConcurrentHashMap<>();

    private void assertProblem(final HttpResponse<?> response, final int status, final String code) {
        final String body = response.body() instanceof final String text ? text : problems.get(response);
        assertThat(response.statusCode()).as(body).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).as("content type")
                .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(JSON.readTree(body).get("code").asString()).as("code").isEqualTo(code);
    }

    private void track(final String... events) throws IOException, InterruptedException {
        final HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/t/v1/events?key=" + trackingKey))
                .POST(HttpRequest.BodyPublishers.ofString("{\"events\":[" + String.join(",", events) + "]}"))
                .header("Content-Type", "text/plain")
                .header("User-Agent", FIREFOX)
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
    }

    private UUID insert(final String name, final String environment, final Instant received) {
        return insert(name, environment, received, received.atOffset(ZoneOffset.UTC).toLocalDate(), eventId());
    }

    private UUID insert(final String name, final String environment, final Instant received,
            final LocalDate localDate) {
        return insert(name, environment, received, localDate, eventId());
    }

    private UUID insert(final String name, final String environment, final Instant received,
            final LocalDate localDate, final UUID id) {
        new JdbcTemplate(clickHouse).update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name)
                VALUES (toUUID(?), ?, toDate(?), fromUnixTimestamp64Milli(?), fromUnixTimestamp64Milli(?), toUUID(?), ?)
                """, site.toString(), environment, localDate.toString(),
                received.toEpochMilli(), received.toEpochMilli(), id.toString(), name);
        return id;
    }

    private static List<String> ids(final JsonNode page) {
        final List<String> ids = new ArrayList<>();
        page.get("data").forEach(event -> ids.add(event.get("event_id").asString()));
        return ids;
    }

    private static UUID eventId() {
        final String random = UUID.randomUUID().toString();
        return UUID.fromString("0193b9e2-6c1d-7" + random.substring(15, 18) + "-a" + random.substring(20));
    }

    private static String signedUp() {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", "Ada Lovelace"));
        return IDP.token(subject);
    }

    private UUID site(final String token) throws IOException, InterruptedException {
        final String organization = json(get("/api/v1/organizations", token)).get("data").get(0).get("id").asString();
        final HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/v1/organizations/" + organization + "/sites"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("name", "Shop",
                        "timezone", "Europe/Berlin", "hostnames", List.of("shop.example.com")))))
                .build();
        final UUID id = UUID.fromString(json(HTTP.send(request, HttpResponse.BodyHandlers.ofString())).get("id")
                .asString());
        sites.add(id);
        return id;
    }

    private HttpResponse<String> get(final String path, final String token) throws IOException, InterruptedException {
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
