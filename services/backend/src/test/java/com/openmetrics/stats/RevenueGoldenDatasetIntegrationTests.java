package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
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
 * Revenue against the golden dataset {@code tools/golden/revenue.json} (docs/ARCHITECTURE.md section 8.5,
 * tools/golden/README.md): several currencies, refunds, a retry, a bot, a currency without rates, days without rates
 * and a weekend, reported in euros, US dollars and yen through {@code stats/revenue}, after setting the site's
 * reporting currency through the Sites API.
 *
 * <p>Day 1 is the Monday at least 100 days back, inside the retention period. The rates are inserted into
 * {@code fx_rates}, which is emptied after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class RevenueGoldenDatasetIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Path DATASET = Path.of("../../tools/golden/revenue.json");

    private static final JsonNode GOLDEN = JSON.readTree(DATASET.toFile());

    private final LocalDate dayOne = LocalDate.now(StatsDataset.BERLIN).minusDays(100)
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

    @DynamicPropertySource
    static void identityProvider(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    private String owner;

    private String site;

    static Stream<JsonNode> expected() {
        final List<JsonNode> cases = new ArrayList<>();
        GOLDEN.get("expected").forEach(cases::add);
        return cases.stream();
    }

    @BeforeEach
    void createSiteWithTheDataset() throws IOException, InterruptedException {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", "Ada Lovelace"));
        owner = IDP.token(subject);
        final String organization = json(send("GET", "/api/v1/organizations", null)).get("data").get(0).get("id")
                .asString();
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites",
                JSON.writeValueAsString(Map.of("name", "Shop", "timezone", GOLDEN.get("timezone").asString(),
                        "hostnames", List.of("revenue-" + UUID.randomUUID().toString().substring(0, 8)
                                + ".example.com"))));
        assertThat(created.statusCode()).as("status code of creating the site (%s)", created.body()).isEqualTo(201);
        assertThat(json(created).get("reporting_currency").asString()).as("default reporting currency")
                .isEqualTo("EUR");
        site = json(created).get("id").asString();
        final JdbcTemplate events = new JdbcTemplate(clickHouse);
        GOLDEN.get("rates").forEach(rate -> events.update(
                "INSERT INTO fx_rates (date, currency, rate, loaded_at) VALUES (?, ?, ?, now64(3))",
                day(rate).toString(), rate.get("currency").asString(), new BigDecimal(rate.get("rate").asString())));
        final Map<String, UUID> ids = new HashMap<>();
        GOLDEN.get("events").forEach(event -> {
            final LocalDate date = day(event);
            final String at = date.atTime(LocalTime.parse(event.get("time").asString())).atZone(StatsDataset.BERLIN)
                    .toInstant().toString().replace("T", " ").replace("Z", "");
            events.update("""
                    INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,
                        visitor_id, hostname, pathname, country_code, revenue_amount, revenue_currency, is_bot,
                        validation_status, ingest_version)
                    VALUES (?, 'production', ?, ?, ?, ?, ?, 1, 'shop.example.com', '/', ?, ?, ?, ?, 'unvalidated',
                        'test')
                    """, site, date.toString(), at, at,
                    ids.computeIfAbsent(event.get("id").asString(), id -> UUID.randomUUID()).toString(),
                    event.get("name").asString(), event.get("country").asString(),
                    event.has("amount") ? new BigDecimal(event.get("amount").asString()) : null,
                    event.has("currency") ? event.get("currency").asString() : "",
                    event.has("bot") && event.get("bot").asBoolean());
        });
    }

    @AfterEach
    void deleteTheDataset() {
        final JdbcTemplate events = new JdbcTemplate(clickHouse);
        events.update("DELETE FROM events WHERE site_id = ?", site);
        events.update("TRUNCATE TABLE fx_rates");
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID user : users) {
            jdbc.update("DELETE FROM audit_log WHERE actor_id = ?", user);
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, user);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("expected")
    void shouldMatchTheHandCountedRevenue(final JsonNode expected) throws IOException, InterruptedException {
        // GIVEN
        final String currency = expected.get("reporting_currency").asString();
        final HttpResponse<String> updated = send("PATCH", "/api/v1/sites/" + site,
                JSON.writeValueAsString(Map.of("reporting_currency", currency)));
        assertThat(updated.statusCode()).as("status code of setting the currency (%s)", updated.body())
                .isEqualTo(200);
        final StringBuilder query = new StringBuilder("?range=custom&from=" + dayOne + "&to=" + dayOne.plusDays(5));
        expected.get("filters").forEach(filter -> query.append("&filter=")
                .append(URLEncoder.encode(filter.asString(), StandardCharsets.UTF_8)));

        // WHEN
        final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site + "/stats/revenue" + query, null);

        // THEN
        assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
        final JsonNode revenue = json(response);
        assertThat(revenue.get("reporting_currency").asString()).as("reporting currency").isEqualTo(currency);
        assertThat(amounts(revenue)).as("gross, refunds and net").isEqualTo(amounts(expected));
        assertThat(revenue.get("revenue_events").asLong()).as("revenue events")
                .isEqualTo(expected.get("revenue_events").asLong());
        assertThat(revenue.get("refund_events").asLong()).as("refund events")
                .isEqualTo(expected.get("refund_events").asLong());
        assertThat(revenue.get("rates").get("source").asString()).as("rates source").isEqualTo("ecb");
        assertThat(revenue.get("rates").get("first_date").asString()).as("first rate date")
                .isEqualTo(dayOne.plusDays(expected.get("rates").get("first_day").asLong() - 1).toString());
        assertThat(revenue.get("rates").get("last_date").asString()).as("last rate date")
                .isEqualTo(dayOne.plusDays(expected.get("rates").get("last_day").asLong() - 1).toString());
        assertThat(currencies(revenue)).as("totals by original currency").isEqualTo(currencies(expected));
        final List<String> days = new ArrayList<>();
        expected.get("days").forEach(day -> days.add(day(day) + " " + amounts(day)));
        final List<String> actual = new ArrayList<>();
        revenue.get("days").forEach(day -> actual.add(day.get("date").asString() + " " + amounts(day)));
        assertThat(actual).as("days").isEqualTo(days);
    }

    @Test
    void shouldReportTheComparisonsTotalsTheSameWay() throws IOException, InterruptedException {
        // GIVEN: the dataset's six days compared with themselves, and with the six days before, which have no revenue
        final String range = "?range=custom&from=" + dayOne + "&to=" + dayOne.plusDays(5);

        // WHEN
        final JsonNode same = json(send("GET", "/api/v1/sites/" + site + "/stats/revenue" + range
                + "&compare=custom&compare_from=" + dayOne + "&compare_to=" + dayOne.plusDays(5), null));
        final JsonNode before = json(send("GET", "/api/v1/sites/" + site + "/stats/revenue" + range
                + "&compare=previous_period", null));

        // THEN
        final JsonNode comparison = same.get("comparison");
        assertThat(amounts(comparison)).as("the same totals").isEqualTo(amounts(same));
        assertThat(List.of(comparison.get("revenue_events").asLong(), comparison.get("refund_events").asLong()))
                .as("the same events").containsExactly(same.get("revenue_events").asLong(),
                        same.get("refund_events").asLong());
        assertThat(before.get("comparison").get("range").get("to").asString()).as("previous period")
                .isEqualTo(dayOne.minusDays(1).toString());
        assertThat(new BigDecimal(before.get("comparison").get("net").asString())).as("nothing before")
                .isEqualByComparingTo("0");
    }

    private LocalDate day(final JsonNode node) {
        return dayOne.plusDays(node.get("day").asLong() - 1);
    }

    private static String amounts(final JsonNode node) {
        return node.get("gross").asString() + " " + node.get("refunds").asString() + " " + node.get("net").asString();
    }

    private static List<String> currencies(final JsonNode node) {
        final List<String> currencies = new ArrayList<>();
        node.get("currencies").forEach(currency -> currencies.add(currency.get("currency").asString() + " "
                + amounts(currency) + " " + currency.get("revenue_events").asLong() + " "
                + currency.get("refund_events").asLong() + " " + currency.get("unconverted_events").asLong()));
        return currencies;
    }

    private HttpResponse<String> send(final String method, final String path, final @Nullable String body)
            throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + owner)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
