package com.openmetrics.keys;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ValidationFailedAssertions;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.keys.ApiKeyRefusedException.Reason;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.TestPlans;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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
 * The API keys API end to end: creating, listing, rotating and revoking keys with the roles, and authenticating the
 * secrets they return. That other organizations cannot reach them is checked by
 * {@code TenantIsolationIntegrationTests}.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider and everything they created are
 * deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ApiKeysIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** The rate limit per key in these tests, low enough to reach. */
    private static final int RATE_LIMIT = 5;

    @DynamicPropertySource
    static void properties(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
        registry.add("openmetrics.keys.rate-limit-per-key", () -> RATE_LIMIT);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApiKeyAuthenticator authenticator;

    private String owner;

    private UUID organization;

    private String keys;

    @BeforeEach
    void signUpOwner() throws IOException, InterruptedException {
        owner = signedUp("Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        keys = "/api/v1/organizations/" + organization + "/api-keys";
    }

    @AfterEach
    void deleteUsersAndTheirData() {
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

    @Nested
    class Creating {

        @Test
        void shouldShowTheSecretOnceAndStoreOnlyItsHashAndPrefix() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> created = create("Checkout service", List.of("events:write"));

            // THEN
            assertThat(created.statusCode()).as("status code (%s)", created.body()).isEqualTo(201);
            assertThat(created.headers().firstValue("Cache-Control")).as("Cache-Control").hasValue("no-store");
            final JsonNode body = json(created);
            final String secret = body.get("secret").asString();
            assertThat(secret).as("secret").matches("om_sk_[A-Za-z0-9]{40}");
            final JsonNode key = body.get("api_key");
            assertThat(key.get("name").asString()).as("name").isEqualTo("Checkout service");
            assertThat(key.get("prefix").asString()).as("prefix").isEqualTo(secret.substring(0, 14));
            assertThat(key.get("scopes").toString()).as("scopes").isEqualTo("[\"events:write\"]");
            assertThat(key.get("last_used_at").isNull()).as("last_used_at is null").isTrue();
            assertThat(key.get("previous_key_expires_at").isNull()).as("previous_key_expires_at is null").isTrue();

            final Map<String, Object> row = jdbc.queryForMap("SELECT * FROM api_keys WHERE id = ?",
                    UUID.fromString(key.get("id").asString()));
            assertThat(HexFormat.of().formatHex((byte[]) row.get("key_hash"))).as("stored hash")
                    .isEqualTo(HexFormat.of().formatHex(ApiKeySecrets.hash(secret)));
            assertThat(row.values()).as("stored columns").noneMatch(value -> secret.equals(value));

            final HttpResponse<String> list = send("GET", keys, owner, null);
            assertThat(list.statusCode()).as("status code of the list").isEqualTo(200);
            assertThat(list.body()).as("list").contains(key.get("prefix").asString()).doesNotContain(secret);
            assertThat(json(list).get("data").get(0)).as("listed key").isEqualTo(key);
        }

        @Test
        void shouldRecordTheChangesInTheAuditLogWithoutTheSecret() throws IOException, InterruptedException {
            // GIVEN
            final JsonNode created = json(create("Reporting", List.of("stats:read", "events:write")));
            final String id = created.get("api_key").get("id").asString();

            // WHEN
            final JsonNode rotated = json(send("POST", keys + "/" + id + "/rotate", owner, "{\"previous_key_grace_hours\":0}"));
            send("DELETE", keys + "/" + id, owner, null);

            // THEN
            final List<Map<String, Object>> entries = jdbc.queryForList("""
                    SELECT action, details::text AS details FROM audit_log
                    WHERE target_type = 'api_key' AND target_id = ? ORDER BY occurred_at, id
                    """, UUID.fromString(id));
            assertThat(entries).extracting(entry -> entry.get("action")).as("actions")
                    .containsExactly("api_key.created", "api_key.rotated", "api_key.revoked");
            assertThat(entries.get(0).get("details").toString()).as("details of the creation")
                    .contains("\"scopes\": \"events:write stats:read\"");
            assertThat(entries.toString()).as("audit log")
                    .doesNotContain(created.get("secret").asString(), rotated.get("secret").asString());
        }

        @Test
        void shouldStripTheNameAndRefuseBlankNamesAndUnknownOrMissingScopes() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> stripped = create("  Nightly export  ", List.of("stats:read"));
            final HttpResponse<String> blank = create("   ", List.of("stats:read"));
            final HttpResponse<String> unknownScope = create("Export", List.of("stats:write"));
            final HttpResponse<String> noScope = create("Export", List.of());

            // THEN
            assertThat(json(stripped).get("api_key").get("name").asString()).as("stripped name")
                    .isEqualTo("Nightly export");
            assertThat(blank.statusCode()).as("status code of a blank name").isEqualTo(422);
            assertThat(ValidationFailedAssertions.assertValidationFailed(blank.body()).toString()).as("blank name")
                    .contains("/name");
            assertThat(unknownScope.statusCode()).as("status code of an unknown scope (%s)", unknownScope.body())
                    .isEqualTo(422);
            assertThat(ValidationFailedAssertions.assertValidationFailed(unknownScope.body()).toString())
                    .as("unknown scope").contains("/scopes");
            assertThat(noScope.statusCode()).as("status code without scopes (%s)", noScope.body()).isEqualTo(422);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM api_keys WHERE organization_id = ?", Integer.class,
                    organization)).as("keys stored").isEqualTo(1);
        }

        @Test
        void shouldRefuseTheKeyAfterTheLimit() throws IOException, InterruptedException {
            // GIVEN
            for (int i = 0; i < ApiKeyService.MAX_KEYS; i++) {
                jdbc.update("INSERT INTO api_keys (organization_id, name, scopes, prefix, key_hash) VALUES (?, ?, ?, ?, ?)",
                        organization, "Key " + i, new String[] {"stats:read"}, "om_sk_AAAAAAAA",
                        ApiKeySecrets.hash("key-" + i + "-" + organization));
            }

            // WHEN
            final HttpResponse<String> refused = create("One too many", List.of("stats:read"));
            jdbc.update("UPDATE api_keys SET revoked_at = now() WHERE organization_id = ? AND name = 'Key 0'",
                    organization);
            final HttpResponse<String> afterRevoking = create("One too many", List.of("stats:read"));

            // THEN
            assertThat(refused.statusCode()).as("status code of the 51st key (%s)", refused.body()).isEqualTo(409);
            assertThat(json(refused).get("code").asString()).as("code").isEqualTo("conflict");
            assertThat(afterRevoking.statusCode()).as("status code after revoking one").isEqualTo(201);
        }

        @Test
        void shouldRefuseTheKeyAfterThePlansLimit() throws IOException, InterruptedException {
            // GIVEN: a plan with two keys, both used, and a plan without keys
            new TestPlans(jdbc).onPlan(organization, Map.of(Feature.API_KEYS, 2L));
            final HttpResponse<String> first = create("First", List.of("stats:read"));
            final HttpResponse<String> second = create("Second", List.of("stats:read"));

            // WHEN
            final HttpResponse<String> refused = create("Third", List.of("stats:read"));
            new TestPlans(jdbc).onPlan(organization, Map.of());
            final HttpResponse<String> notIncluded = create("Fourth", List.of("stats:read"));

            // THEN
            assertThat(List.of(first.statusCode(), second.statusCode())).as("status codes within the plan")
                    .containsExactly(201, 201);
            assertThat(refused.statusCode()).as("status code of the third key (%s)", refused.body()).isEqualTo(409);
            assertThat(json(refused).get("detail").asString()).as("detail")
                    .isEqualTo("Your plan allows at most 2 API keys. Revoke one that is no longer used.");
            assertThat(notIncluded.statusCode()).as("status code without keys in the plan").isEqualTo(409);
            assertThat(json(notIncluded).get("detail").asString()).as("detail without keys in the plan")
                    .isEqualTo("Your plan does not include API keys.");
        }

        @Test
        void shouldIgnoreTheIdempotencyKeySoTheSecretIsNeverStored() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> first = send("POST", keys, owner, body("Checkout", List.of("events:write")),
                    "create-checkout-key");
            final HttpResponse<String> second = send("POST", keys, owner, body("Checkout", List.of("events:write")),
                    "create-checkout-key");

            // THEN
            assertThat(first.statusCode()).as("status code of the first request").isEqualTo(201);
            assertThat(second.statusCode()).as("status code of the second request").isEqualTo(201);
            assertThat(second.headers().firstValue("Idempotency-Replayed")).as("replayed").isEmpty();
            assertThat(json(second).get("secret").asString()).as("second secret")
                    .isNotEqualTo(json(first).get("secret").asString());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM idempotency_keys WHERE key = ?", Integer.class,
                    "create-checkout-key")).as("idempotency keys stored").isZero();
        }
    }

    @Nested
    class Roles {

        @Test
        void shouldLetViewersListButNotChangeKeys() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(create("Checkout", List.of("events:write"))).get("api_key").get("id").asString();
            final String viewer = member("viewer");

            // WHEN
            final HttpResponse<String> list = send("GET", keys, viewer, null);
            final HttpResponse<String> created = send("POST", keys, viewer, body("Mine", List.of("stats:read")));
            final HttpResponse<String> rotated = send("POST", keys + "/" + id + "/rotate", viewer, null);
            final HttpResponse<String> revoked = send("DELETE", keys + "/" + id, viewer, null);

            // THEN
            assertThat(list.statusCode()).as("status code of listing").isEqualTo(200);
            assertThat(json(list).get("data").size()).as("keys listed").isEqualTo(1);
            assertThat(created.statusCode()).as("status code of creating").isEqualTo(403);
            assertThat(rotated.statusCode()).as("status code of rotating").isEqualTo(403);
            assertThat(revoked.statusCode()).as("status code of revoking").isEqualTo(403);
        }

        @Test
        void shouldLetAdminsChangeKeys() throws IOException, InterruptedException {
            // GIVEN
            final String admin = member("admin");

            // WHEN
            final HttpResponse<String> created = send("POST", keys, admin, body("Admin's key", List.of("stats:read")));
            final String id = json(created).get("api_key").get("id").asString();
            final HttpResponse<String> rotated = send("POST", keys + "/" + id + "/rotate", admin, null);
            final HttpResponse<String> revoked = send("DELETE", keys + "/" + id, admin, null);

            // THEN
            assertThat(created.statusCode()).as("status code of creating").isEqualTo(201);
            assertThat(rotated.statusCode()).as("status code of rotating").isEqualTo(200);
            assertThat(revoked.statusCode()).as("status code of revoking").isEqualTo(204);
        }
    }

    @Nested
    class Authenticating {

        @Test
        void shouldAcceptAKeyWithTheScopeAndRecordWhenItWasUsed() throws IOException, InterruptedException {
            // GIVEN
            final JsonNode created = json(create("Checkout", List.of("events:write")));
            final String secret = created.get("secret").asString();

            // WHEN
            final AuthenticatedApiKey key = authenticator.authenticate(secret, ApiKeyScope.EVENTS_WRITE);

            // THEN
            assertThat(key.id()).as("key").hasToString(created.get("api_key").get("id").asString());
            assertThat(key.organizationId()).as("organization").isEqualTo(organization);
            assertThat(key.scopes()).as("scopes").containsExactly(ApiKeyScope.EVENTS_WRITE);
            assertThat(key.rateLimit()).as("rate limit").isEqualTo(new AuthenticatedApiKey.RateLimit(RATE_LIMIT,
                    RATE_LIMIT - 1, 60));
            final JsonNode listed = json(send("GET", keys, owner, null)).get("data").get(0);
            assertThat(listed.get("last_used_at").isNull()).as("last_used_at is null").isFalse();
            assertThat(listed.get("last_used_at").asString()).as("last_used_at, to the minute").endsWith(":00Z");
        }

        @Test
        void shouldRefuseMalformedUnknownAndTrackingKeys() {
            // WHEN / THEN
            for (final String secret : List.of("", "om_sk_short", "om_pk_" + "a".repeat(40),
                    "om_sk_" + "a".repeat(40), "om_sk_" + "a".repeat(39) + "!")) {
                assertThatThrownBy(() -> authenticator.authenticate(secret, ApiKeyScope.STATS_READ))
                        .as("refusal of %s", secret)
                        .isInstanceOfSatisfying(ApiKeyRefusedException.class, refused -> {
                            assertThat(refused.reason()).as("reason").isEqualTo(Reason.INVALID);
                            assertThat(refused.rateLimit()).as("rate limit").isNull();
                        });
            }
        }

        @Test
        void shouldRefuseAKeyWithoutTheScope() throws IOException, InterruptedException {
            // GIVEN
            final String secret = json(create("Reporting", List.of("stats:read"))).get("secret").asString();

            // WHEN / THEN
            assertThatThrownBy(() -> authenticator.authenticate(secret, ApiKeyScope.EVENTS_WRITE))
                    .isInstanceOfSatisfying(ApiKeyRefusedException.class, refused ->
                            assertThat(refused.reason()).as("reason").isEqualTo(Reason.INSUFFICIENT_SCOPE));
            assertThat(json(send("GET", keys, owner, null)).get("data").get(0).get("last_used_at").isNull())
                    .as("last_used_at is null after a refusal").isTrue();
        }

        @Test
        void shouldRefuseARevokedKeyAtOnce() throws IOException, InterruptedException {
            // GIVEN
            final JsonNode created = json(create("Checkout", List.of("events:write")));
            final String secret = created.get("secret").asString();
            final String id = created.get("api_key").get("id").asString();
            authenticator.authenticate(secret, ApiKeyScope.EVENTS_WRITE);

            // WHEN
            final HttpResponse<String> revoked = send("DELETE", keys + "/" + id, owner, null);

            // THEN
            assertThat(revoked.statusCode()).as("status code of revoking").isEqualTo(204);
            assertThatThrownBy(() -> authenticator.authenticate(secret, ApiKeyScope.EVENTS_WRITE))
                    .isInstanceOfSatisfying(ApiKeyRefusedException.class, refused ->
                            assertThat(refused.reason()).as("reason").isEqualTo(Reason.INVALID));
            assertThat(json(send("GET", keys, owner, null)).get("data").size()).as("keys listed").isZero();
            assertThat(send("DELETE", keys + "/" + id, owner, null).statusCode()).as("status code of revoking again")
                    .isEqualTo(404);
            assertThat(send("POST", keys + "/" + id + "/rotate", owner, null).statusCode())
                    .as("status code of rotating a revoked key").isEqualTo(404);
        }

        @Test
        void shouldKeepThePreviousSecretForTheGracePeriodOnly() throws IOException, InterruptedException {
            // GIVEN
            final JsonNode created = json(create("Checkout", List.of("events:write")));
            final String first = created.get("secret").asString();
            final String id = created.get("api_key").get("id").asString();

            // WHEN
            final HttpResponse<String> rotated = send("POST", keys + "/" + id + "/rotate", owner, null);
            final String second = json(rotated).get("secret").asString();

            // THEN
            assertThat(rotated.statusCode()).as("status code of rotating").isEqualTo(200);
            assertThat(rotated.headers().firstValue("Cache-Control")).as("Cache-Control").hasValue("no-store");
            final JsonNode key = json(rotated).get("api_key");
            assertThat(key.get("id").asString()).as("same key").isEqualTo(id);
            assertThat(key.get("prefix").asString()).as("new prefix").isEqualTo(second.substring(0, 14));
            assertThat(key.get("previous_key_expires_at").isNull()).as("previous_key_expires_at is set").isFalse();
            assertThat(authenticator.authenticate(first, ApiKeyScope.EVENTS_WRITE).id()).as("previous secret")
                    .hasToString(id);
            assertThat(authenticator.authenticate(second, ApiKeyScope.EVENTS_WRITE).id()).as("new secret")
                    .hasToString(id);

            // WHEN the grace period ends
            jdbc.update("UPDATE api_keys SET previous_key_expires_at = now() - interval '1 second' WHERE id = ?",
                    UUID.fromString(id));

            // THEN
            assertThatThrownBy(() -> authenticator.authenticate(first, ApiKeyScope.EVENTS_WRITE))
                    .as("previous secret after the grace period").isInstanceOf(ApiKeyRefusedException.class);
            assertThat(json(send("GET", keys, owner, null)).get("data").get(0).get("previous_key_expires_at")
                    .isNull()).as("previous_key_expires_at after the grace period").isTrue();
        }

        @Test
        void shouldRefuseThePreviousSecretAtOnceWithoutAGracePeriodOrOnTheNextRotation()
                throws IOException, InterruptedException {
            // GIVEN
            final JsonNode created = json(create("Checkout", List.of("events:write")));
            final String first = created.get("secret").asString();
            final String id = created.get("api_key").get("id").asString();
            final String second = json(send("POST", keys + "/" + id + "/rotate", owner, null)).get("secret").asString();

            // WHEN
            final HttpResponse<String> immediately = send("POST", keys + "/" + id + "/rotate", owner,
                    "{\"previous_key_grace_hours\":0}");

            // THEN
            assertThat(json(immediately).get("api_key").get("previous_key_expires_at").isNull())
                    .as("previous_key_expires_at").isTrue();
            for (final String secret : List.of(first, second)) {
                assertThatThrownBy(() -> authenticator.authenticate(secret, ApiKeyScope.EVENTS_WRITE))
                        .as("an earlier secret").isInstanceOf(ApiKeyRefusedException.class);
            }
            assertThat(authenticator.authenticate(json(immediately).get("secret").asString(),
                    ApiKeyScope.EVENTS_WRITE).id()).as("the newest secret").hasToString(id);
        }

        @Test
        void shouldIdentifyAKeyWithoutItsRateLimitAndRecordWhenItWasUsed() throws IOException, InterruptedException {
            // GIVEN
            final JsonNode created = json(create("Proxy", List.of("events:write", "stats:read")));
            final String secret = created.get("secret").asString();

            // WHEN: more often than the rate limit allows
            for (int i = 0; i < RATE_LIMIT; i++) {
                authenticator.identify(secret);
            }
            final Optional<IdentifiedApiKey> key = authenticator.identify(secret);

            // THEN
            assertThat(key).as("key").isPresent();
            assertThat(key.get().id()).as("id").hasToString(created.get("api_key").get("id").asString());
            assertThat(key.get().organizationId()).as("organization").isEqualTo(organization);
            assertThat(key.get().scopes()).as("scopes")
                    .containsExactlyInAnyOrder(ApiKeyScope.EVENTS_WRITE, ApiKeyScope.STATS_READ);
            assertThat(json(send("GET", keys, owner, null)).get("data").get(0).get("last_used_at").isNull())
                    .as("last_used_at is null").isFalse();
            assertThat(authenticator.authenticate(secret, ApiKeyScope.EVENTS_WRITE).rateLimit().remaining())
                    .as("remaining requests of the rate limit").isEqualTo(RATE_LIMIT - 1);
        }

        @Test
        void shouldNotIdentifyMalformedUnknownOrRevokedKeys() throws IOException, InterruptedException {
            // GIVEN
            final JsonNode created = json(create("Proxy", List.of("events:write")));
            final String secret = created.get("secret").asString();
            send("DELETE", keys + "/" + created.get("api_key").get("id").asString(), owner, null);

            // WHEN / THEN
            for (final String value : List.of("", "om_sk_short", "om_pk_" + "a".repeat(40), "om_sk_" + "a".repeat(40),
                    secret)) {
                assertThat(authenticator.identify(value)).as("key of %s", value).isEmpty();
            }
            assertThat(ApiKeyAuthenticator.isWellFormed(secret)).as("well-formed").isTrue();
            assertThat(ApiKeyAuthenticator.isWellFormed(secret + "a")).as("one character too many").isFalse();
        }

        @Test
        void shouldRefuseAKeyOverItsRateLimit() throws IOException, InterruptedException {
            // GIVEN
            final String secret = json(create("Checkout", List.of("events:write"))).get("secret").asString();
            final String other = json(create("Other", List.of("events:write"))).get("secret").asString();
            for (int i = 0; i < RATE_LIMIT; i++) {
                authenticator.authenticate(secret, ApiKeyScope.EVENTS_WRITE);
            }

            // WHEN / THEN
            assertThatThrownBy(() -> authenticator.authenticate(secret, ApiKeyScope.EVENTS_WRITE))
                    .isInstanceOfSatisfying(ApiKeyRefusedException.class, refused -> {
                        assertThat(refused.reason()).as("reason").isEqualTo(Reason.RATE_LIMITED);
                        assertThat(refused.rateLimit()).as("rate limit").isNotNull();
                        assertThat(refused.rateLimit().remaining()).as("remaining").isZero();
                    });
            assertThat(authenticator.authenticate(other, ApiKeyScope.EVENTS_WRITE).rateLimit().remaining())
                    .as("another key's remaining requests").isEqualTo(RATE_LIMIT - 1);
        }

        @Test
        void shouldValidateTheGracePeriod() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(create("Checkout", List.of("events:write"))).get("api_key").get("id").asString();

            // WHEN
            final HttpResponse<String> tooLong = send("POST", keys + "/" + id + "/rotate", owner,
                    "{\"previous_key_grace_hours\":169}");
            final HttpResponse<String> unknownKey = send("POST", keys + "/" + UUID.randomUUID() + "/rotate", owner,
                    null);

            // THEN
            assertThat(tooLong.statusCode()).as("status code of 169 hours").isEqualTo(422);
            assertThat(unknownKey.statusCode()).as("status code of an unknown key").isEqualTo(404);
        }
    }

    private HttpResponse<String> create(final String name, final List<String> scopes)
            throws IOException, InterruptedException {
        return send("POST", keys, owner, body(name, scopes));
    }

    private static String body(final String name, final List<String> scopes) {
        return JSON.writeValueAsString(Map.of("name", name, "scopes", scopes));
    }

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

    private HttpResponse<String> send(final String method, final String path, final @Nullable String token,
            final @Nullable String body) throws IOException, InterruptedException {
        return send(method, path, token, body, null);
    }

    private HttpResponse<String> send(final String method, final String path, final @Nullable String token,
            final @Nullable String body, final @Nullable String idempotencyKey)
            throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
