package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
 * The query limits hold for custom reports: their numbers come from the Stats API queries, which ClickHouse stops
 * when they read more rows than allowed ({@code openmetrics.stats.max-rows-to-read}, here 1), and a stopped query
 * answers {@code 422 query_too_expensive} for a saved report and a preview alike.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "openmetrics.stats.max-rows-to-read=1")
class ReportQueryLimitsIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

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

    @BeforeEach
    void signUpOwnerWithASiteAndEvents() throws IOException, InterruptedException {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", "Ada Lovelace"));
        owner = IDP.token(subject);
        final String organization = json(send("GET", "/api/v1/organizations", null)).get("data").get(0).get("id")
                .asString();
        site = json(send("POST", "/api/v1/organizations/" + organization + "/sites", JSON.writeValueAsString(Map.of(
                "name", "Shop", "timezone", "Europe/Berlin", "hostnames",
                List.of("limits-" + UUID.randomUUID().toString().substring(0, 8) + ".example.com"))))).get("id")
                .asString();
        final LocalDate yesterday = LocalDate.now(StatsDataset.BERLIN).minusDays(1);
        for (int visitor = 1; visitor <= 5; visitor++) {
            new JdbcTemplate(clickHouse).update("""
                    INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,
                        visitor_id, hostname, pathname, country_code, validation_status, ingest_version)
                    VALUES (?, 'production', ?, now64(3), now64(3), ?, 'pageview', ?, 'shop.example.com', '/', 'DE',
                        'unvalidated', 'test')
                    """, site, yesterday.toString(), UUID.randomUUID().toString(), visitor);
        }
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        new JdbcTemplate(clickHouse).update("DELETE FROM events WHERE site_id = ?", site);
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

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"type\":\"totals\",\"metrics\":[\"visitors\"],\"range\":{\"preset\":\"7d\"},\"chart\":\"number\"}",
        "{\"type\":\"timeseries\",\"metrics\":[\"pageviews\"],\"range\":{\"preset\":\"7d\"},\"chart\":\"line\"}",
        "{\"type\":\"breakdown\",\"dimension\":\"page\",\"metrics\":[\"visitors\"],\"range\":{\"preset\":\"7d\"},"
                + "\"chart\":\"bar\"}"
    })
    void shouldStopAReportThatReadsTooManyRows(final String definition) throws IOException, InterruptedException {
        // GIVEN
        final HttpResponse<String> created = send("POST", "/api/v1/sites/" + site + "/reports",
                "{\"name\":\"Too big\",\"definition\":" + definition + "}");
        assertThat(created.statusCode()).as("status code of saving (%s)", created.body()).isEqualTo(201);

        // WHEN
        final HttpResponse<String> results = send("GET", "/api/v1/sites/" + site + "/stats/reports/"
                + json(created).get("id").asString(), null);
        final HttpResponse<String> preview = send("POST", "/api/v1/sites/" + site + "/stats/report-preview",
                definition);

        // THEN
        assertThat(List.of(results.statusCode(), preview.statusCode())).as("status codes (%s)", results.body())
                .containsExactly(422, 422);
        assertThat(List.of(json(results).get("code").asString(), json(preview).get("code").asString()))
                .as("codes").containsExactly("query_too_expensive", "query_too_expensive");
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
