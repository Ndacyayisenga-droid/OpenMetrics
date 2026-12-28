package com.openmetrics.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.identity.IdentityProviderAdmin.InviteeAccount;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link ZitadelIdentityProviderAdmin} against a stub of Zitadel's v2 user API, which records the requests it gets.
 */
class ZitadelIdentityProviderAdminTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String TOKEN = "pat-for-tests";

    private HttpServer server;

    /** The responses by path, as status code and body. */
    private final Map<String, Response> responses = new ConcurrentHashMap<>();

    private final List<Request> requests = new ArrayList<>();

    private record Response(int status, String body) {
    }

    private record Request(String path, @Nullable String authorization, JsonNode body) {
    }

    @BeforeEach
    void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            final String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            final String path = exchange.getRequestURI().getPath();
            synchronized (requests) {
                requests.add(new Request(path, exchange.getRequestHeaders().getFirst("Authorization"),
                        JSON.readTree(body.isEmpty() ? "{}" : body)));
            }
            final Response response = responses.getOrDefault(path, new Response(404, "{\"code\":5}"));
            final byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(response.status(), bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stopStub() {
        server.stop(0);
    }

    @Test
    void shouldCallNothingWithoutCredentials() {
        // GIVEN
        final ZitadelIdentityProviderAdmin admin = admin(null, null);

        // WHEN
        final InviteeAccount account = admin.prepareInvitee("grace@example.com");

        // THEN
        assertThat(account).as("account").isEqualTo(InviteeAccount.SELF_SERVICE);
        assertThat(requests).as("requests").isEmpty();
    }

    @Test
    void shouldReportAnExistingAccount() {
        // GIVEN
        responses.put("/v2/users", new Response(200, "{\"result\":[{\"userId\":\"123\"}]}"));

        // WHEN
        final InviteeAccount account = admin("org-1", null).prepareInvitee("grace@example.com");

        // THEN
        assertThat(account).as("account").isEqualTo(InviteeAccount.EXISTS);
        assertThat(requests).as("requests").hasSize(1);
        final Request search = requests.getFirst();
        assertThat(search.authorization()).as("authorization").isEqualTo("Bearer " + TOKEN);
        assertThat(search.body()).as("search").isEqualTo(JSON.readTree("""
                {"query":{"limit":1},"queries":[{"emailQuery":{"emailAddress":"grace@example.com",
                "method":"TEXT_QUERY_METHOD_EQUALS_IGNORE_CASE"}}]}"""));
    }

    @Test
    void shouldCreateAnAccountAndSendAnInviteCode() {
        // GIVEN
        responses.put("/v2/users", new Response(200, "{\"details\":{}}"));
        responses.put("/v2/users/new", new Response(201, "{\"id\":\"u-42\"}"));
        responses.put("/v2/users/u-42/invite_code", new Response(200, "{\"details\":{}}"));

        // WHEN
        final InviteeAccount account = admin("org-1", "https://app.example.com/setup?user={{.UserID}}&code={{.Code}}")
                .prepareInvitee("Grace.Hopper@example.com");

        // THEN
        assertThat(account).as("account").isEqualTo(InviteeAccount.CREATED);
        assertThat(requests).extracting(Request::path).as("paths")
                .containsExactly("/v2/users", "/v2/users/new", "/v2/users/u-42/invite_code");
        assertThat(requests.get(1).body()).as("new user").isEqualTo(JSON.readTree("""
                {"organizationId":"org-1","username":"Grace.Hopper@example.com","human":{
                "profile":{"givenName":"grace.hopper","familyName":"grace.hopper"},
                "email":{"email":"Grace.Hopper@example.com","returnCode":{}}}}"""));
        assertThat(requests.get(2).body()).as("invite code").isEqualTo(JSON.readTree("""
                {"sendCode":{"urlTemplate":"https://app.example.com/setup?user={{.UserID}}&code={{.Code}}",
                "applicationName":"Open Metrics"}}"""));
    }

    @Test
    void shouldLetZitadelChooseTheLinkWithoutATemplate() {
        // GIVEN
        responses.put("/v2/users", new Response(200, "{\"result\":[]}"));
        responses.put("/v2/users/new", new Response(201, "{\"id\":\"u-7\"}"));
        responses.put("/v2/users/u-7/invite_code", new Response(200, "{}"));

        // WHEN
        final InviteeAccount account = admin("org-1", null).prepareInvitee("alan@example.com");

        // THEN
        assertThat(account).as("account").isEqualTo(InviteeAccount.CREATED);
        assertThat(requests.get(2).body()).as("invite code").isEqualTo(JSON.readTree("{}"));
    }

    @Test
    void shouldReportAnAccountCreatedInTheMeantime() {
        // GIVEN
        responses.put("/v2/users", new Response(200, "{}"));
        responses.put("/v2/users/new", new Response(409, "{\"code\":6,\"message\":\"exists\"}"));

        // WHEN
        final InviteeAccount account = admin("org-1", null).prepareInvitee("alan@example.com");

        // THEN
        assertThat(account).as("account").isEqualTo(InviteeAccount.EXISTS);
        assertThat(requests).as("requests").hasSize(2);
    }

    @Test
    void shouldReportTheProviderUnavailable() {
        // GIVEN
        responses.put("/v2/users", new Response(500, "{\"code\":13}"));

        // WHEN / THEN
        assertThatThrownBy(() -> admin("org-1", null).prepareInvitee("alan@example.com"))
                .as("failure").isInstanceOf(IdentityProviderUnavailableException.class);
    }

    @Test
    void shouldRefuseACreatedUserWithoutId() {
        // GIVEN
        responses.put("/v2/users", new Response(200, "{}"));
        responses.put("/v2/users/new", new Response(201, "{}"));

        // WHEN / THEN
        assertThatThrownBy(() -> admin("org-1", null).prepareInvitee("alan@example.com"))
                .as("failure").isInstanceOf(IdentityProviderUnavailableException.class);
    }

    @Test
    void shouldNameAccountsAfterTheLocalPart() {
        assertThat(ZitadelIdentityProviderAdmin.localPart("Grace@Example.com")).as("local part").isEqualTo("grace");
        assertThat(ZitadelIdentityProviderAdmin.localPart("x".repeat(250) + "@example.com")).as("long local part")
                .hasSize(200);
    }

    @Test
    void shouldNotShowTheTokenInItsSettings() {
        assertThat(settings("org-1", null).toString()).as("settings").doesNotContain(TOKEN).contains("token=***");
    }

    private ZitadelIdentityProviderAdmin admin(final @Nullable String organizationId,
            final @Nullable String inviteUrlTemplate) {
        final URI stub = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        final IdentityProperties identity = new IdentityProperties(URI.create("https://issuer.example.com"), null, null,
                URI.create("https://issuer.example.com/userinfo"), URI.create("https://issuer.example.com/account"),
                Duration.ofHours(1));
        final IdentityAdminProperties settings = organizationId == null
                ? new IdentityAdminProperties(stub, null, null, null, Duration.ofSeconds(5))
                : new IdentityAdminProperties(stub, TOKEN, organizationId, inviteUrlTemplate, Duration.ofSeconds(5));
        return new ZitadelIdentityProviderAdmin(settings, identity);
    }

    private static IdentityAdminProperties settings(final String organizationId,
            final @Nullable String inviteUrlTemplate) {
        return new IdentityAdminProperties(null, TOKEN, organizationId, inviteUrlTemplate, Duration.ofSeconds(5));
    }
}
