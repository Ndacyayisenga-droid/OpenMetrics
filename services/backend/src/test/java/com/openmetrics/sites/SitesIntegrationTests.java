package com.openmetrics.sites;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ValidationFailedAssertions;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.sites.trackingkeys.Exclusions;
import com.openmetrics.sites.trackingkeys.LocationPrecision;
import com.openmetrics.sites.trackingkeys.PersonalDataGuard;
import com.openmetrics.sites.trackingkeys.TrackingKeyLookup;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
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
 * The Sites and Hostnames endpoints end to end: signed-in users of a {@link TestIdentityProvider}, their personal
 * organizations and PostgreSQL. Covers creation (with the production environment and its tracking key), listing,
 * changes, the audit records of creations, timezone changes and deletion requests, hostname rules and the role each
 * endpoint needs.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider and everything they created are
 * deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class SitesIntegrationTests extends AbstractIntegrationTest {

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
    private TrackingKeyLookup lookup;

    /** The owner of {@link #organization}. */
    private String owner;

    private UUID organization;

    @BeforeEach
    void signUpOwner() throws IOException, InterruptedException {
        owner = signedUp("Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID user : users) {
            jdbc.update("""
                    DELETE FROM deletion_tasks WHERE request_id IN (SELECT id FROM deletion_requests WHERE requested_by = ?)
                    """, user);
            jdbc.update("DELETE FROM deletion_requests WHERE requested_by = ?", user);
            jdbc.update("DELETE FROM audit_log WHERE actor_id = ?", user);
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, user);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    /** Registers a verified user with the test provider and returns an access token for them. */
    private static String signedUp(final String name) {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", name));
        return IDP.token(subject);
    }

    /** Signs up another user and makes them a member of {@link #organization} with the role. */
    private String member(final String role) throws IOException, InterruptedException {
        final String token = signedUp("Grace Hopper");
        final UUID user = UUID.fromString(json(send("GET", "/api/v1/me", token, null)).get("id").asString());
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, user, role);
        return token;
    }

    private HttpResponse<String> send(final String method, final String path, final String token,
            final @Nullable String body, final String... headers) throws IOException, InterruptedException {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        final HttpRequest request = headers.length == 0 ? builder.build() : builder.headers(headers).build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private HttpResponse<String> createSite(final String token, final String name, final String timezone,
            final String... hostnames) throws IOException, InterruptedException {
        return send("POST", "/api/v1/organizations/" + organization + "/sites", token, JSON.writeValueAsString(
                Map.of("name", name, "timezone", timezone, "hostnames", List.of(hostnames))));
    }

    private String createdSite(final String name, final String... hostnames) throws IOException, InterruptedException {
        final HttpResponse<String> response = createSite(owner, name, "Europe/Berlin", hostnames);
        assertThat(response.statusCode()).as("status code of creating %s", name).isEqualTo(201);
        return json(response).get("id").asString();
    }

    private static void assertProblem(final HttpResponse<String> response, final int status, final String code) {
        assertThat(response.statusCode()).as("status code").isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).as("content type").hasValue("application/problem+json");
        assertThat(json(response).get("code").asString()).as("reason code").isEqualTo(code);
        if ("validation_failed".equals(code)) {
            ValidationFailedAssertions.assertValidationFailed(response.body());
        }
    }

    @Nested
    class Create {

        @Test
        void shouldCreateTheSiteWithItsProductionEnvironmentAndTrackingKey() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = createSite(owner, "Shop", "Europe/Berlin",
                    "WWW.Shop.Example.com", "shop.example.com");

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(201);
            final JsonNode site = json(response);
            final String id = site.get("id").asString();
            assertThat(response.headers().firstValue("Location")).as("location").hasValue("/api/v1/sites/" + id);
            assertThat(site.get("organization_id").asString()).as("organization").isEqualTo(organization.toString());
            assertThat(site.get("name").asString()).as("name").isEqualTo("Shop");
            assertThat(site.get("timezone").asString()).as("timezone").isEqualTo("Europe/Berlin");
            assertThat(site.get("reporting_currency").asString()).as("reporting currency, by default")
                    .isEqualTo("EUR");
            assertThat(site.get("hostnames").valueStream().map(JsonNode::asString)).as("hostnames, lowercase and sorted")
                    .containsExactly("shop.example.com", "www.shop.example.com");
            assertThat(site.get("environments").valueStream().map(JsonNode::asString)).as("environments of the response")
                    .containsExactly("production");
            assertThat(jdbc.queryForList("SELECT name FROM environments WHERE site_id = ?::uuid", String.class, id))
                    .as("environments").containsExactly("production");
            assertThat(jdbc.queryForList("""
                    SELECT k.key FROM tracking_keys k JOIN environments e ON e.id = k.environment_id
                    WHERE e.site_id = ?::uuid AND k.expires_at IS NULL
                    """, String.class, id)).as("current tracking key").singleElement().asString().matches("om_pk_[A-Za-z0-9]{32}");
            assertThat(jdbc.queryForMap("""
                    SELECT actor_type, actor_id, organization_id, details::text AS details FROM audit_log
                    WHERE action = 'site.created' AND target_type = 'site' AND target_id = ?::uuid
                    """, id)).as("audit record")
                    .containsEntry("actor_type", "user")
                    .containsEntry("organization_id", organization)
                    .containsEntry("details", "{\"timezone\": \"Europe/Berlin\"}");
        }

        @Test
        void shouldNotRecordARefusedSite() throws IOException, InterruptedException {
            // GIVEN
            createdSite("Shop", "shop.example.com");

            // WHEN
            final HttpResponse<String> response = createSite(owner, "Other shop", "UTC", "shop.example.com");

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(409);
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM audit_log WHERE organization_id = ? AND action = 'site.created'",
                    Integer.class, organization)).as("site.created records").isOne();
        }

        @Test
        void shouldRejectAnUnknownTimezone() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = createSite(owner, "Shop", "Europe/Atlantis", "shop.example.com");

            // THEN
            assertProblem(response, 422, "validation_failed");
            assertThat(json(response).get("errors").get(0).get("pointer").asString()).as("pointer").isEqualTo("/timezone");
        }

        @Test
        void shouldRejectAHostnameListedTwice() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = createSite(owner, "Shop", "UTC", "shop.example.com", "SHOP.example.com");

            // THEN
            assertProblem(response, 422, "validation_failed");
            assertThat(json(response).get("errors").get(0).get("pointer").asString()).as("pointer").startsWith("/hostnames/");
        }

        @Test
        void shouldRejectAnInvalidHostname() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response =
                    createSite(owner, "Shop", "UTC", "shop.example.com", "https://shop.example.com/");

            // THEN
            assertProblem(response, 422, "validation_failed");
            assertThat(json(response).get("errors")).as("errors").containsExactly(JSON.readTree("""
                    {"pointer": "/hostnames/1", "code": "invalid_format", "detail": "hostnames[1] has an invalid format."}
                    """));
        }

        @Test
        void shouldPointToEveryInvalidMemberWithoutRepeatingItsValue() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send("POST", "/api/v1/organizations/" + organization + "/sites",
                    owner, "{\"name\":\"" + "x".repeat(101) + "\",\"timezone\":\"not a zone!\",\"hostnames\":[]}");

            // THEN
            assertProblem(response, 422, "validation_failed");
            assertThat(json(response).get("errors").valueStream().map(error -> error.get("pointer").asString()))
                    .as("pointers").containsExactly("/hostnames", "/name", "/timezone");
            assertThat(response.body()).as("body").doesNotContain("xxxxx").doesNotContain("not a zone!");
        }

        @Test
        void shouldPointToAnInvalidHeader() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send("POST", "/api/v1/organizations/" + organization + "/sites",
                    owner, JSON.writeValueAsString(Map.of("name", "Shop", "timezone", "UTC",
                            "hostnames", List.of("shop.example.com"))),
                    "Idempotency-Key", "k".repeat(256));

            // THEN: the idempotency filter checks the header before the API's own validation, with its own detail.
            assertProblem(response, 422, "validation_failed");
            assertThat(json(response).get("errors")).as("errors").containsExactly(JSON.readTree("""
                    {"pointer": "#/header/Idempotency-Key", "code": "invalid_format",
                     "detail": "Must be 1 to 255 visible ASCII characters, for example a UUID."}
                    """));
        }

        @Test
        void shouldRefuseAHostnameUsedByAnotherSiteOfTheOrganization() throws IOException, InterruptedException {
            // GIVEN
            createdSite("Shop", "shop.example.com");

            // WHEN
            final HttpResponse<String> response = createSite(owner, "Shop copy", "UTC", "Shop.example.com");

            // THEN
            assertProblem(response, 409, "conflict");
            assertThat(json(response).get("detail").asString()).as("detail").contains("shop.example.com");
        }

        @Test
        void shouldAllowTheSameHostnameInAnotherOrganization() throws IOException, InterruptedException {
            // GIVEN
            createdSite("Shop", "shop.example.com");
            final String other = signedUp("Grace Hopper");
            final String otherOrganization = json(send("GET", "/api/v1/organizations", other, null))
                    .get("data").get(0).get("id").asString();

            // WHEN
            final HttpResponse<String> response = send("POST", "/api/v1/organizations/" + otherOrganization + "/sites",
                    other, "{\"name\":\"Shop\",\"timezone\":\"UTC\",\"hostnames\":[\"shop.example.com\"]}");

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(201);
        }
    }

    @Nested
    class ListAndGet {

        @Test
        void shouldListTheSitesSortedByNameCaseInsensitivelyInPages() throws IOException, InterruptedException {
            // GIVEN
            createdSite("shop", "shop.example.com");
            createdSite("Blog", "blog.example.com");
            createdSite("docs", "docs.example.com");

            // WHEN
            final JsonNode first = json(send("GET", "/api/v1/organizations/" + organization + "/sites?limit=2", owner, null));
            final JsonNode second = json(send("GET", "/api/v1/organizations/" + organization + "/sites?limit=2&cursor="
                    + first.get("next_cursor").asString(), owner, null));

            // THEN
            assertThat(first.get("data").valueStream().map(site -> site.get("name").asString()))
                    .as("first page").containsExactly("Blog", "docs");
            assertThat(second.get("data").valueStream().map(site -> site.get("name").asString()))
                    .as("second page").containsExactly("shop");
            assertThat(second.get("next_cursor").isNull()).as("no page after the second").isTrue();
        }

        @Test
        void shouldGetASite() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");

            // WHEN
            final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site, owner, null);

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
            assertThat(json(response).get("name").asString()).as("name").isEqualTo("Shop");
        }

        @Test
        void shouldHideSitesOfOtherOrganizations() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");
            final String stranger = signedUp("Grace Hopper");

            // WHEN / THEN
            assertProblem(send("GET", "/api/v1/sites/" + site, stranger, null), 404, "not_found");
            assertProblem(send("GET", "/api/v1/sites/" + site + "/hostnames", stranger, null), 404, "not_found");
            assertProblem(send("GET", "/api/v1/organizations/" + organization + "/sites", stranger, null), 404, "not_found");
            assertProblem(send("GET", "/api/v1/sites/" + UUID.randomUUID(), owner, null), 404, "not_found");
        }
    }

    @Nested
    class Update {

        @Test
        void shouldChangeTheNameOnly() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");

            // WHEN
            final HttpResponse<String> response = send("PATCH", "/api/v1/sites/" + site, owner, "{\"name\":\"Store\"}");

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
            assertThat(json(response).get("name").asString()).as("name").isEqualTo("Store");
            assertThat(json(response).get("timezone").asString()).as("timezone unchanged").isEqualTo("Europe/Berlin");
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM audit_log WHERE target_id = ?::uuid AND action <> 'site.created'",
                    Integer.class, site)).as("audit records besides the creation").isZero();
        }

        @Test
        void shouldRecordATimezoneChangeWithItsEffectiveTime() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");

            // WHEN
            final HttpResponse<String> response = send("PATCH", "/api/v1/sites/" + site, owner,
                    "{\"timezone\":\"Europe/Lisbon\"}");

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
            assertThat(json(response).get("timezone").asString()).as("timezone").isEqualTo("Europe/Lisbon");
            final Map<String, Object> record = jdbc.queryForMap("""
                    SELECT a.action, a.actor_type, a.organization_id, a.occurred_at, a.details->>'from' AS old_timezone,
                           a.details->>'to' AS new_timezone, (a.details->>'effective_at')::timestamptz AS effective_at,
                           s.updated_at
                    FROM audit_log a JOIN sites s ON s.id = a.target_id
                    WHERE a.target_type = 'site' AND a.target_id = ?::uuid AND a.action = 'site.timezone_changed'
                    """, site);
            assertThat(record.get("action")).as("action").isEqualTo("site.timezone_changed");
            assertThat(record.get("actor_type")).as("actor").isEqualTo("user");
            assertThat(record.get("organization_id")).as("organization").isEqualTo(organization);
            assertThat(record.get("old_timezone")).as("from").isEqualTo("Europe/Berlin");
            assertThat(record.get("new_timezone")).as("to").isEqualTo("Europe/Lisbon");
            assertThat(((Timestamp) record.get("effective_at")).toInstant()).as("effective time = the site's update")
                    .isEqualTo(((Timestamp) record.get("updated_at")).toInstant())
                    .isEqualTo(((Timestamp) record.get("occurred_at")).toInstant());
        }

        @Test
        void shouldChangeTheReportingCurrencyAndRecordTheChange() throws IOException, InterruptedException {
            // GIVEN
            final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites",
                    owner, "{\"name\":\"Shop\",\"timezone\":\"Europe/Berlin\",\"reporting_currency\":\"GBP\","
                            + "\"hostnames\":[\"shop.example.com\"]}");
            assertThat(created.statusCode()).as("status code of creating the site").isEqualTo(201);
            assertThat(json(created).get("reporting_currency").asString()).as("currency sent at creation")
                    .isEqualTo("GBP");
            final String site = json(created).get("id").asString();

            // WHEN
            final HttpResponse<String> response = send("PATCH", "/api/v1/sites/" + site, owner,
                    "{\"reporting_currency\":\"USD\"}");

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
            assertThat(json(response).get("reporting_currency").asString()).as("currency").isEqualTo("USD");
            assertThat(json(response).get("timezone").asString()).as("timezone, unchanged").isEqualTo("Europe/Berlin");
            assertThat(json(send("GET", "/api/v1/sites/" + site, owner, null)).get("reporting_currency").asString())
                    .as("currency read back").isEqualTo("USD");
            assertThat(jdbc.queryForMap("""
                    SELECT actor_type, details->>'from' AS old_currency, details->>'to' AS new_currency FROM audit_log
                    WHERE target_type = 'site' AND target_id = ?::uuid AND action = 'site.reporting_currency_changed'
                    """, site)).as("audit record")
                    .containsEntry("actor_type", "user")
                    .containsEntry("old_currency", "GBP")
                    .containsEntry("new_currency", "USD");
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM audit_log WHERE target_id = ?::uuid AND action = 'site.timezone_changed'
                    """, Integer.class, site)).as("timezone changes").isZero();
        }

        @Test
        void shouldWarnAboutPersonalDataByDefaultAndChangeTheGuardToBlock() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");
            assertThat(json(send("GET", "/api/v1/sites/" + site, owner, null)).get("personal_data_guard").asString())
                    .as("guard by default").isEqualTo("warn");

            // WHEN
            final HttpResponse<String> response = send("PATCH", "/api/v1/sites/" + site, owner,
                    "{\"personal_data_guard\":\"block\"}");

            // THEN
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            assertThat(json(response).get("personal_data_guard").asString()).isEqualTo("block");
            assertThat(json(response).get("reporting_currency").asString()).as("currency, unchanged").isEqualTo("EUR");
            final String key = json(send("GET", "/api/v1/sites/" + site + "/tracking-keys", owner, null)).get("data")
                    .get(0).get("key").asString();
            assertThat(lookup.resolve(key).orElseThrow().personalDataGuard()).as("guard of the resolved key")
                    .isEqualTo(PersonalDataGuard.BLOCK);
            assertThat(jdbc.queryForMap("""
                    SELECT details->>'from' AS old_guard, details->>'to' AS new_guard FROM audit_log
                    WHERE target_type = 'site' AND target_id = ?::uuid AND action = 'site.personal_data_guard_changed'
                    """, site)).as("audit record").containsEntry("old_guard", "warn").containsEntry("new_guard", "block");
            assertProblem(send("PATCH", "/api/v1/sites/" + site, owner, "{\"personal_data_guard\":\"strict\"}"), 422,
                    "validation_failed");
        }

        @Test
        void shouldKeepTwentyFourMonthsByDefaultAndChangeTheRetention() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");
            assertThat(json(send("GET", "/api/v1/sites/" + site, owner, null)).get("retention_months").asInt())
                    .as("retention by default").isEqualTo(24);

            // WHEN
            final HttpResponse<String> response = send("PATCH", "/api/v1/sites/" + site, owner,
                    "{\"retention_months\":3}");

            // THEN
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            assertThat(json(response).get("retention_months").asInt()).isEqualTo(3);
            assertThat(json(response).get("personal_data_guard").asString()).as("guard, unchanged").isEqualTo("warn");
            assertThat(json(send("GET", "/api/v1/sites/" + site, owner, null)).get("retention_months").asInt())
                    .as("read back").isEqualTo(3);
            assertThat(jdbc.queryForMap("""
                    SELECT actor_type, details->>'from_months' AS old_months, details->>'to_months' AS new_months,
                           details->>'effective_at' IS NOT NULL AS has_time
                    FROM audit_log
                    WHERE target_type = 'site' AND target_id = ?::uuid AND action = 'site.retention_changed'
                    """, site)).as("audit record")
                    .containsEntry("actor_type", "user")
                    .containsEntry("old_months", "24")
                    .containsEntry("new_months", "3")
                    .containsEntry("has_time", true);
        }

        @Test
        void shouldRefuseARetentionThatIsNotOffered() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");

            // WHEN / THEN
            for (final String value : List.of("0", "2", "36", "-1")) {
                assertProblem(send("PATCH", "/api/v1/sites/" + site, owner, "{\"retention_months\":" + value + "}"),
                        422, "validation_failed");
            }
            assertThat(json(send("GET", "/api/v1/sites/" + site, owner, null)).get("retention_months").asInt())
                    .as("unchanged").isEqualTo(24);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM audit_log WHERE target_id = ?::uuid AND action = 'site.retention_changed'
                    """, Integer.class, site)).as("no audit record").isZero();
        }

        @Test
        void shouldNotRecordAnUnchangedTimezone() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");

            // WHEN
            send("PATCH", "/api/v1/sites/" + site, owner,
                    "{\"timezone\":\"Europe/Berlin\",\"reporting_currency\":\"EUR\"}");

            // THEN
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM audit_log WHERE target_id = ?::uuid AND action <> 'site.created'",
                    Integer.class, site)).as("audit records besides the creation").isZero();
        }

        @Test
        void shouldRejectAnEmptyChange() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");

            // WHEN / THEN
            assertProblem(send("PATCH", "/api/v1/sites/" + site, owner, "{}"), 422, "validation_failed");
            assertProblem(send("PATCH", "/api/v1/sites/" + site, owner, "{\"timezone\":\"Mars/Olympus\"}"), 422,
                    "validation_failed");
            assertProblem(send("PATCH", "/api/v1/sites/" + site, owner, "{\"name\":\"  \"}"), 422, "validation_failed");
            // Not a currency of the reference rates (the Bulgarian lev has none since 2026), and lowercase.
            assertProblem(send("PATCH", "/api/v1/sites/" + site, owner, "{\"reporting_currency\":\"BGN\"}"), 422,
                    "validation_failed");
            assertProblem(send("PATCH", "/api/v1/sites/" + site, owner, "{\"reporting_currency\":\"usd\"}"), 422,
                    "validation_failed");
            assertThat(json(send("PATCH", "/api/v1/sites/" + site, owner, "{\"reporting_currency\":\"BGN\"}"))
                    .get("errors").get(0).get("pointer").asString()).as("pointer").isEqualTo("/reporting_currency");
        }
    }

    @Nested
    class Delete {

        @Test
        void shouldHideTheSiteDisableItsKeysAndRecordADeletionRequest() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");

            // WHEN
            final HttpResponse<String> response = send("DELETE", "/api/v1/sites/" + site, owner, null);

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(202);
            final JsonNode request = json(response);
            assertThat(response.headers().firstValue("Location")).as("location")
                    .hasValue("/api/v1/deletion-requests/" + request.get("id").asString());
            assertThat(request.get("scope").asString()).as("scope").isEqualTo("site");
            assertThat(request.get("site_id").asString()).as("site").isEqualTo(site);
            assertThat(request.get("status").asString()).as("status").isEqualTo("requested");
            assertThat(request.get("completed_at").isNull()).as("not completed").isTrue();
            assertProblem(send("GET", "/api/v1/sites/" + site, owner, null), 404, "not_found");
            assertThat(json(send("GET", "/api/v1/organizations/" + organization + "/sites", owner, null)).get("data"))
                    .as("listed sites").isEmpty();
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM tracking_keys k JOIN environments e ON e.id = k.environment_id
                    WHERE e.site_id = ?::uuid AND (k.expires_at IS NULL OR k.expires_at > now())
                    """, Integer.class, site)).as("working tracking keys").isZero();
            assertThat(jdbc.queryForMap("""
                    SELECT a.actor_type, a.organization_id, a.details ->> 'scope' AS scope,
                           a.details ->> 'site_id' AS site_id,
                           (a.details ->> 'delete_by')::timestamptz = r.delete_by AS same_deadline,
                           a.occurred_at = r.requested_at AS same_time
                    FROM audit_log a JOIN deletion_requests r ON r.id = a.target_id
                    WHERE a.action = 'deletion_request.created' AND a.target_type = 'deletion_request'
                      AND a.target_id = ?::uuid
                    """, request.get("id").asString())).as("audit record")
                    .containsEntry("actor_type", "user")
                    .containsEntry("organization_id", organization)
                    .containsEntry("scope", "site")
                    .containsEntry("site_id", site)
                    .containsEntry("same_deadline", true)
                    .containsEntry("same_time", true);
            assertThat(createSite(owner, "New shop", "UTC", "shop.example.com").statusCode())
                    .as("the hostname is free again").isEqualTo(201);
            assertProblem(send("DELETE", "/api/v1/sites/" + site, owner, null), 404, "not_found");
            assertProblem(send("GET", "/api/v1/sites/" + site + "/stats/aggregate", owner, null), 404, "not_found");
            assertProblem(send("GET", "/api/v1/sites/" + site + "/installation", owner, null), 404, "not_found");
        }

        @Test
        void shouldLetMembersReadTheDeletionRequest() throws IOException, InterruptedException {
            // GIVEN
            final HttpResponse<String> deleted = send("DELETE", "/api/v1/sites/" + createdSite("Shop", "shop.example.com"), owner, null);
            final String location = deleted.headers().firstValue("Location").orElseThrow();
            final String viewer = member("viewer");

            // WHEN
            final HttpResponse<String> read = send("GET", location, viewer, null);

            // THEN
            assertThat(read.statusCode()).as("status code").isEqualTo(200);
            assertThat(json(read)).as("request").isEqualTo(json(deleted));
            assertProblem(send("GET", location, signedUp("Alan Turing"), null), 404, "not_found");
            assertProblem(send("GET", "/api/v1/deletion-requests/" + UUID.randomUUID(), owner, null), 404,
                    "not_found");
        }

        @Test
        void shouldHideADeletionRequest90DaysAfterItEnded() throws IOException, InterruptedException {
            // GIVEN
            final String location = send("DELETE", "/api/v1/sites/" + createdSite("Shop", "shop.example.com"), owner, null).headers()
                    .firstValue("Location").orElseThrow();
            final UUID request = UUID.fromString(location.substring(location.lastIndexOf('/') + 1));
            final String endedDaysAgo = """
                    UPDATE deletion_requests SET status = 'completed', completed_at = now() - make_interval(days => ?)
                    WHERE id = ?
                    """;

            // WHEN / THEN
            jdbc.update(endedDaysAgo, 89, request);
            assertThat(send("GET", location, owner, null).statusCode()).as("89 days after it ended").isEqualTo(200);
            jdbc.update(endedDaysAgo, 91, request);
            assertProblem(send("GET", location, owner, null), 404, "not_found");
        }

        @Test
        void shouldHideAccountDeletionRequests() throws IOException, InterruptedException {
            // GIVEN: an account request by the owner, which has no organization
            final UUID user = UUID.fromString(json(send("GET", "/api/v1/me", owner, null)).get("id").asString());
            final UUID request = jdbc.queryForObject("""
                    INSERT INTO deletion_requests (scope, requested_by) VALUES ('account', ?) RETURNING id
                    """, UUID.class, user);

            // WHEN / THEN
            assertProblem(send("GET", "/api/v1/deletion-requests/" + request, owner, null), 404, "not_found");
        }
    }

    @Nested
    class Roles {

        @Test
        void shouldLetAViewerOnlyRead() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");
            final String viewer = member("viewer");

            // WHEN / THEN
            assertThat(send("GET", "/api/v1/sites/" + site, viewer, null).statusCode()).as("get").isEqualTo(200);
            assertThat(send("GET", "/api/v1/organizations/" + organization + "/sites", viewer, null).statusCode())
                    .as("list").isEqualTo(200);
            assertProblem(createSite(viewer, "Blog", "UTC", "blog.example.com"), 403, "forbidden");
            assertProblem(send("PATCH", "/api/v1/sites/" + site, viewer, "{\"name\":\"Store\"}"), 403, "forbidden");
            assertProblem(send("POST", "/api/v1/sites/" + site + "/hostnames", viewer,
                    "{\"hostname\":\"www.shop.example.com\"}"), 403, "forbidden");
            assertProblem(send("DELETE", "/api/v1/sites/" + site, viewer, null), 403, "forbidden");
        }

        @Test
        void shouldLetAnAdminManageButNotDeleteSites() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");
            final String admin = member("admin");

            // WHEN / THEN
            assertThat(createSite(admin, "Blog", "UTC", "blog.example.com").statusCode()).as("create").isEqualTo(201);
            assertThat(send("PATCH", "/api/v1/sites/" + site, admin, "{\"name\":\"Store\"}").statusCode())
                    .as("update").isEqualTo(200);
            assertProblem(send("DELETE", "/api/v1/sites/" + site, admin, null), 403, "forbidden");
        }
    }

    @Nested
    class Hostnames {

        @Test
        void shouldPointToAnInvalidPathParameter() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");

            // WHEN
            final HttpResponse<String> response =
                    send("DELETE", "/api/v1/sites/" + site + "/hostnames/not_a_hostname", owner, null);

            // THEN
            assertProblem(response, 422, "validation_failed");
            assertThat(json(response).get("errors")).as("errors").containsExactly(JSON.readTree("""
                    {"pointer": "#/path/hostname", "code": "invalid_format", "detail": "hostname has an invalid format."}
                    """));
        }

        @Test
        void shouldAddListAndRemoveHostnames() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");
            final String updatedBefore = json(send("GET", "/api/v1/sites/" + site, owner, null)).get("updated_at").asString();

            // WHEN
            final HttpResponse<String> added = send("POST", "/api/v1/sites/" + site + "/hostnames", owner,
                    "{\"hostname\":\"WWW.shop.example.com\"}");
            final JsonNode listed = json(send("GET", "/api/v1/sites/" + site + "/hostnames", owner, null));
            final HttpResponse<String> removed = send("DELETE", "/api/v1/sites/" + site + "/hostnames/Shop.Example.com",
                    owner, null);

            // THEN
            assertThat(added.statusCode()).as("status code of adding").isEqualTo(201);
            assertThat(json(added).get("hostname").asString()).as("added hostname").isEqualTo("www.shop.example.com");
            assertThat(listed.get("data").valueStream().map(hostname -> hostname.get("hostname").asString()))
                    .as("listed hostnames").containsExactly("shop.example.com", "www.shop.example.com");
            assertThat(removed.statusCode()).as("status code of removing").isEqualTo(204);
            final JsonNode site2 = json(send("GET", "/api/v1/sites/" + site, owner, null));
            assertThat(site2.get("hostnames").valueStream().map(JsonNode::asString)).as("hostnames after removing")
                    .containsExactly("www.shop.example.com");
            assertThat(site2.get("updated_at").asString()).as("updated_at").isNotEqualTo(updatedBefore);
        }

        @Test
        void shouldRefuseAHostnameAlreadyInUse() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");
            createdSite("Blog", "blog.example.com");

            // WHEN / THEN
            assertProblem(send("POST", "/api/v1/sites/" + site + "/hostnames", owner, "{\"hostname\":\"shop.example.com\"}"),
                    409, "conflict");
            assertProblem(send("POST", "/api/v1/sites/" + site + "/hostnames", owner, "{\"hostname\":\"blog.example.com\"}"),
                    409, "conflict");
        }

        @Test
        void shouldRefuseMoreThanTwentyHostnames() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", IntStream.rangeClosed(1, SiteService.MAX_HOSTNAMES)
                    .mapToObj(i -> "h" + i + ".example.com").toArray(String[]::new));

            // WHEN
            final HttpResponse<String> response = send("POST", "/api/v1/sites/" + site + "/hostnames", owner,
                    "{\"hostname\":\"one-too-many.example.com\"}");

            // THEN
            assertProblem(response, 409, "conflict");
        }

        @Test
        void shouldKeepTheLastHostname() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");

            // WHEN / THEN
            assertProblem(send("DELETE", "/api/v1/sites/" + site + "/hostnames/shop.example.com", owner, null), 409, "conflict");
            assertProblem(send("DELETE", "/api/v1/sites/" + site + "/hostnames/other.example.com", owner, null), 404,
                    "not_found");
        }
    }

    @Nested
    class Privacy {

        private String privacy(final String site) {
            return "/api/v1/sites/" + site + "/privacy";
        }

        @Test
        void shouldExcludeNothingByDefaultAndStoreNormalizedExclusions() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");
            final JsonNode initial = json(send("GET", privacy(site), owner, null));
            assertThat(initial.get("excluded_paths").size()).as("paths by default").isZero();
            assertThat(initial.get("excluded_ip_ranges").size()).as("ranges by default").isZero();
            assertThat(initial.get("respect_dnt").asBoolean()).as("Do-Not-Track honoured by default").isFalse();

            // WHEN
            final HttpResponse<String> response = send("PATCH", privacy(site), owner, """
                    {"excluded_paths": ["/admin/**", "/preview/*", "/admin/**"],
                     "excluded_ip_ranges": ["203.0.113.9/24", "192.0.2.7", "2001:DB8:1234:0:0:0:0:1/48", "203.0.113.0/24"]}
                    """, "Idempotency-Key", UUID.randomUUID().toString());

            // THEN
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            assertThat(JSON.writeValueAsString(json(response))).as("stored exclusions").isEqualTo(
                    "{\"excluded_paths\":[\"/admin/**\",\"/preview/*\"],\"excluded_ip_ranges\":[\"203.0.113.0/24\","
                            + "\"192.0.2.7/32\",\"2001:db8:1234::/48\"],\"respect_dnt\":false,\"location_precision\":\"city\"}");
            assertThat(json(send("GET", privacy(site), owner, null))).as("read back").isEqualTo(json(response));
            final String key = json(send("GET", "/api/v1/sites/" + site + "/tracking-keys", owner, null)).get("data")
                    .get(0).get("key").asString();
            final Exclusions.Matcher exclusions = lookup.resolve(key).orElseThrow().exclusions();
            assertThat(exclusions.excludes("/admin", null)).as("resolved key excludes /admin").isTrue();
            assertThat(exclusions.excludes("/pricing", InetAddress.ofLiteral("203.0.113.200")))
                    .as("resolved key excludes the office network").isTrue();
            assertThat(exclusions.excludes("/pricing", InetAddress.ofLiteral("198.51.100.1")))
                    .as("resolved key keeps other visits").isFalse();
            assertThat(jdbc.queryForList("""
                    SELECT details::text FROM audit_log
                    WHERE target_type = 'site' AND target_id = ?::uuid AND action = 'site.exclusions_changed'
                    """, String.class, site)).as("audit records, without addresses")
                    .containsExactly("{\"paths\": \"2\", \"ip_ranges\": \"3\"}");
        }

        @Test
        void shouldChangeOnlyTheListsSent() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");
            send("PATCH", privacy(site), owner, "{\"excluded_paths\":[\"/admin\"],\"excluded_ip_ranges\":[\"10.0.0.0/8\"]}");

            // WHEN
            final JsonNode cleared = json(send("PATCH", privacy(site), owner, "{\"excluded_paths\":[]}"));
            final JsonNode unchanged = json(send("PATCH", privacy(site), owner, "{\"excluded_paths\":[]}"));

            // THEN
            assertThat(cleared.get("excluded_paths").size()).as("paths cleared").isZero();
            assertThat(cleared.get("excluded_ip_ranges").get(0).asString()).as("ranges kept").isEqualTo("10.0.0.0/8");
            assertThat(unchanged).as("a request without changes").isEqualTo(cleared);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM audit_log WHERE target_id = ?::uuid AND action = 'site.exclusions_changed'
                    """, Integer.class, site)).as("audit records, none for the request without changes").isEqualTo(2);
        }

        @Test
        void shouldHonourDoNotTrackOnRequestAndKeepTheExclusions() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");
            send("PATCH", privacy(site), owner, "{\"excluded_paths\":[\"/admin\"]}");

            // WHEN
            final JsonNode on = json(send("PATCH", privacy(site), owner, "{\"respect_dnt\":true}"));
            final JsonNode again = json(send("PATCH", privacy(site), owner, "{\"respect_dnt\":true,\"excluded_ip_ranges\":null}"));

            // THEN
            assertThat(on.get("respect_dnt").asBoolean()).as("Do-Not-Track honoured").isTrue();
            assertThat(on.get("excluded_paths").get(0).asString()).as("paths kept").isEqualTo("/admin");
            assertThat(again).as("a request without changes").isEqualTo(on);
            final String key = json(send("GET", "/api/v1/sites/" + site + "/tracking-keys", owner, null)).get("data")
                    .get(0).get("key").asString();
            assertThat(lookup.resolve(key).orElseThrow().respectDnt()).as("resolved key honours it").isTrue();
            assertThat(jdbc.queryForList("""
                    SELECT action || ' ' || details::text FROM audit_log
                    WHERE target_type = 'site' AND target_id = ?::uuid AND action LIKE 'site.%_changed' ORDER BY occurred_at
                    """, String.class, site)).as("audit records").containsExactly(
                            "site.exclusions_changed {\"paths\": \"1\", \"ip_ranges\": \"0\"}",
                            "site.respect_dnt_changed {\"respect_dnt\": \"true\"}");
            assertProblem(send("PATCH", privacy(site), owner, "{\"respect_dnt\":\"yes\"}"), 400, "bad_request");
        }

        @Test
        void shouldStoreTheLocationPrecisionAndGiveItToIngestAndStats() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");
            assertThat(json(send("GET", privacy(site), owner, null)).get("location_precision").asString())
                    .as("precision by default").isEqualTo("city");

            // WHEN
            final JsonNode country = json(send("PATCH", privacy(site), owner, "{\"location_precision\":\"country\"}"));

            // THEN
            assertThat(country.get("location_precision").asString()).as("stored precision").isEqualTo("country");
            assertThat(country.get("respect_dnt").asBoolean()).as("other settings kept").isFalse();
            final String key = json(send("GET", "/api/v1/sites/" + site + "/tracking-keys", owner, null)).get("data")
                    .get(0).get("key").asString();
            assertThat(lookup.resolve(key).orElseThrow().locationPrecision()).as("resolved key")
                    .isEqualTo(LocationPrecision.COUNTRY);
            assertThat(jdbc.queryForList("""
                    SELECT details::text FROM audit_log
                    WHERE target_id = ?::uuid AND action = 'site.location_precision_changed'
                    """, String.class, site)).as("audit records").containsExactly("{\"location_precision\": \"country\"}");
            assertProblem(send("PATCH", privacy(site), owner, "{\"location_precision\":\"street\"}"), 422,
                    "validation_failed");
        }

        @Test
        void shouldRefuseInvalidAndTooManyExclusions() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");
            final String fiftyOne = JSON.writeValueAsString(Map.of("excluded_ip_ranges",
                    IntStream.range(0, 51).mapToObj(i -> "10.0." + i + ".0/24").toList()));

            // WHEN
            final HttpResponse<String> invalid = send("PATCH", privacy(site), owner, """
                    {"excluded_paths": ["/ok", "/a***"], "excluded_ip_ranges": ["office", "10.0.0.0/33", "10.0.0"]}
                    """);

            // THEN
            assertProblem(invalid, 422, "validation_failed");
            assertThat(json(invalid).get("errors").valueStream().map(error -> error.get("pointer").asString()).toList())
                    .as("pointers").containsExactly("/excluded_paths/1", "/excluded_ip_ranges/0",
                            "/excluded_ip_ranges/1", "/excluded_ip_ranges/2");
            assertProblem(send("PATCH", privacy(site), owner, "{\"excluded_paths\":[\"admin\"]}"), 422,
                    "validation_failed");
            assertProblem(send("PATCH", privacy(site), owner, fiftyOne), 422, "validation_failed");
            assertProblem(send("PATCH", privacy(site), owner, "{}"), 422, "validation_failed");
            assertThat(json(send("GET", privacy(site), owner, null)).get("excluded_ip_ranges").size())
                    .as("nothing stored").isZero();
        }

        @Test
        void shouldLetViewersReadAndOnlyAdminsChange() throws IOException, InterruptedException {
            // GIVEN
            final String site = createdSite("Shop", "shop.example.com");
            final String viewer = member("viewer");
            final String stranger = signedUp("Mallory");
            final String body = "{\"excluded_paths\":[\"/admin\"]}";

            // THEN
            assertThat(send("GET", privacy(site), viewer, null).statusCode()).as("viewer reads").isEqualTo(200);
            assertProblem(send("PATCH", privacy(site), viewer, body), 403, "forbidden");
            assertProblem(send("GET", privacy(site), stranger, null), 404, "not_found");
            assertProblem(send("PATCH", privacy(site), stranger, body), 404, "not_found");
            assertThat(send("PATCH", privacy(site), member("admin"), body).statusCode()).as("admin changes")
                    .isEqualTo(200);
        }
    }
}
